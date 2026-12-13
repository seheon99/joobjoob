package kr.seheon.joobjoob.feed;

import static kr.seheon.joobjoob.db.Tables.ARTICLE_OCCURRENCES;
import static kr.seheon.joobjoob.db.Tables.ARTICLES;
import static kr.seheon.joobjoob.db.Tables.RSS_FEEDS;
import static kr.seheon.joobjoob.db.Tables.RSS_SNAPSHOTS;
import static kr.seheon.joobjoob.db.Tables.USER_ARTICLE_STATES;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.notExists;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.val;

import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Stores articles from a source and puts them in a user's feed as Received. */
@Service
public class Articles {

	private final JdbcClient jdbc;

	private final DSLContext db;

	Articles(JdbcClient jdbc, DSLContext db) {
		this.jdbc = jdbc;
		this.db = db;
	}

	/** Keys from this feed that already have a state for the recipient, including discarded articles. */
	public Set<String> receivedRssKeys(UUID recipient, UUID feed) {
		return Set.copyOf(db.selectDistinct(ARTICLE_OCCURRENCES.ARTICLE_KEY)
			.from(ARTICLE_OCCURRENCES)
			.join(RSS_SNAPSHOTS).on(RSS_SNAPSHOTS.ID.eq(ARTICLE_OCCURRENCES.SNAPSHOT_ID))
			.join(USER_ARTICLE_STATES).on(USER_ARTICLE_STATES.ARTICLE_ID.eq(ARTICLE_OCCURRENCES.ARTICLE_ID))
			.where(RSS_SNAPSHOTS.FEED_ID.eq(feed))
			.and(USER_ARTICLE_STATES.USER_ID.eq(recipient))
			.fetch(ARTICLE_OCCURRENCES.ARTICLE_KEY));
	}

	/**
	 * Records every entry in the snapshot and reuses articles seen in earlier snapshots of the feed.
	 * The caller must hold a lock on the feed.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void ingestRssSnapshot(UUID snapshot, List<NewArticle> entries) {
		var snapshotFeed = RSS_SNAPSHOTS.as("snapshot_feed");
		for (NewArticle article : entries) {
			UUID id = db.select(ARTICLE_OCCURRENCES.ARTICLE_ID)
				.from(ARTICLE_OCCURRENCES)
				.join(RSS_SNAPSHOTS).on(RSS_SNAPSHOTS.ID.eq(ARTICLE_OCCURRENCES.SNAPSHOT_ID))
				.where(RSS_SNAPSHOTS.FEED_ID.eq(db.select(snapshotFeed.FEED_ID)
					.from(snapshotFeed).where(snapshotFeed.ID.eq(snapshot))))
				.and(ARTICLE_OCCURRENCES.ARTICLE_KEY.eq(article.key()))
				.limit(1)
				.fetchOptional(ARTICLE_OCCURRENCES.ARTICLE_ID)
				.orElseGet(() -> insertRssArticle(snapshot, article));
			db.insertInto(ARTICLE_OCCURRENCES, ARTICLE_OCCURRENCES.ARTICLE_ID, ARTICLE_OCCURRENCES.SNAPSHOT_ID,
					ARTICLE_OCCURRENCES.ARTICLE_KEY)
				.values(id, snapshot, article.key())
				.onConflictDoNothing()
				.execute();
		}
	}

	private UUID insertRssArticle(UUID snapshot, NewArticle article) {
		var publishedAt = article.publishedAt() == null ? null : article.publishedAt().atOffset(ZoneOffset.UTC);
		return db.insertInto(ARTICLES, ARTICLES.OWNER_ID, ARTICLES.TITLE, ARTICLES.SUMMARY, ARTICLES.URL,
				ARTICLES.URL_HASH, ARTICLES.PUBLISHED_AT)
			.select(db.select(RSS_FEEDS.OWNER_ID, val(article.title(), ARTICLES.TITLE),
					val(article.summary(), ARTICLES.SUMMARY), val(article.url(), ARTICLES.URL),
					val(sha256(article.url()), ARTICLES.URL_HASH), val(publishedAt, ARTICLES.PUBLISHED_AT))
				.from(RSS_SNAPSHOTS)
				.join(RSS_FEEDS).on(RSS_FEEDS.ID.eq(RSS_SNAPSHOTS.FEED_ID))
				.where(RSS_SNAPSHOTS.ID.eq(snapshot)))
			.returningResult(ARTICLES.ID)
			.fetchSingle(ARTICLES.ID);
	}

	/** Delivers selected entries while the caller holds the recipient's active subscription lock. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void deliverRssEntries(UUID recipient, UUID snapshot, List<String> keys) {
		if (keys.isEmpty()) {
			return;
		}
		deliver(recipient, snapshot, ARTICLE_OCCURRENCES.ARTICLE_KEY.in(keys));
	}

	/** Delivers entries first observed after a subscription started. The caller holds the subscription lock. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void deliverNewRssEntries(UUID recipient, UUID snapshot, Instant subscribedAt) {
		var earlier = ARTICLE_OCCURRENCES.as("earlier");
		deliver(recipient, snapshot, notExists(selectOne().from(earlier)
			.where(earlier.ARTICLE_ID.eq(ARTICLES.ID))
			.and(earlier.OBSERVED_AT.le(subscribedAt.atOffset(ZoneOffset.UTC)))));
	}

	private void deliver(UUID recipient, UUID snapshot, Condition eligible) {
		db.insertInto(USER_ARTICLE_STATES, USER_ARTICLE_STATES.USER_ID, USER_ARTICLE_STATES.ARTICLE_ID,
				USER_ARTICLE_STATES.URL_HASH, USER_ARTICLE_STATES.SORT_AT)
			.select(db.select(val(recipient, USER_ARTICLE_STATES.USER_ID), ARTICLES.ID, ARTICLES.URL_HASH,
					coalesce(ARTICLES.PUBLISHED_AT, RSS_SNAPSHOTS.CAPTURED_AT))
				.from(RSS_SNAPSHOTS)
				.join(ARTICLE_OCCURRENCES).on(ARTICLE_OCCURRENCES.SNAPSHOT_ID.eq(RSS_SNAPSHOTS.ID))
				.join(ARTICLES).on(ARTICLES.ID.eq(ARTICLE_OCCURRENCES.ARTICLE_ID))
				.where(RSS_SNAPSHOTS.ID.eq(snapshot))
				.and(eligible))
			.onConflictDoNothing()
			.execute();
	}

	/**
	 * Records a letter's pieces as {@code recipient}'s private articles and makes each one Received. Every piece is
	 * keyed by its index in the letter, so receiving the same mail again creates nothing new. All pieces share the
	 * letter's received time; ids grow in insertion order, which keeps the letter's own order in the feed. With
	 * {@code rewrite} (reprocessing), a piece seen before is rewritten from the new parse while it's still Received.
	 */
	// shortcut: pieces a new parse no longer finds are kept as they are; delete them by hand if a fix shrinks a letter.
	@Transactional(propagation = Propagation.MANDATORY)
	public void receiveFromLetter(UUID recipient, UUID mail, Instant receivedAt, String sourceTitle,
			String parserVersion, List<LetterArticle> articles, boolean rewrite) {
		Timestamp received = Timestamp.from(receivedAt);
		// One receiver per letter at a time, so a reprocess racing the listener sees the other's pieces, not a
		// unique violation; under read committed each statement after the lock sees the other's commit.
		jdbc.sql("select pg_advisory_xact_lock(hashtext(?))").param("letter:" + mail).query(Object.class).single();
		for (int index = 0; index < articles.size(); index++) {
			LetterArticle article = articles.get(index);
			String key = String.valueOf(index);
			boolean known = jdbc.sql("select count(*) from article_occurrences where mail_id = ? and article_key = ?")
				.params(mail, key)
				.query(Integer.class)
				.single() > 0;
			if (known) {
				if (rewrite) {
					rewrite(recipient, mail, key, article, sourceTitle, parserVersion);
				}
				continue;
			}
			UUID id = jdbc.sql("""
					insert into articles (owner_id, title, summary, url, url_hash, published_at, ad, parser_version,
					                      source_title)
					values (?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
					""")
				.params(recipient, article.title(), article.summary(), article.url(), sha256(article.url()), received,
						article.ad(), parserVersion, sourceTitle)
				.query(UUID.class)
				.single();
			jdbc.sql("insert into article_occurrences (article_id, mail_id, article_key) values (?, ?, ?)")
				.params(id, mail, key)
				.update();
			jdbc.sql("""
					insert into user_article_states (user_id, article_id, url_hash, sort_at)
					select ?, id, url_hash, ? from articles where id = ?
					""")
				.params(recipient, received, id)
				.update();
		}
	}

	private void rewrite(UUID recipient, UUID mail, String key, LetterArticle article, String sourceTitle,
			String parserVersion) {
		byte[] urlHash = sha256(article.url());
		jdbc.sql("""
				with rewritten as (
				    update articles a set title = :title, summary = :summary, url = :url, url_hash = :hash, ad = :ad,
				                          parser_version = :version, source_title = :source
				    from article_occurrences o, user_article_states s
				    where o.mail_id = :mail and o.article_key = :key and a.id = o.article_id
				      and s.article_id = a.id and s.user_id = :user and s.state = 'received'
				    returning a.id
				)
				update user_article_states set url_hash = :hash
				where user_id = :user and article_id in (select id from rewritten)
				""")
			.param("title", article.title())
			.param("summary", article.summary())
			.param("url", article.url())
			.param("hash", urlHash)
			.param("ad", article.ad())
			.param("version", parserVersion)
			.param("source", sourceTitle)
			.param("mail", mail)
			.param("key", key)
			.param("user", recipient)
			.update();
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}

package kr.seheon.joobjoob.feed;

import static kr.seheon.joobjoob.db.Tables.ARTICLE_OCCURRENCES;
import static kr.seheon.joobjoob.db.Tables.ARTICLES;
import static kr.seheon.joobjoob.db.Tables.MAILS;
import static kr.seheon.joobjoob.db.Tables.USER_ARTICLE_STATES;
import static kr.seheon.joobjoob.db.Tables.USERS;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Stores articles from a source and puts them in a user's feed as Received. */
@Service
public class Articles {

	private static final String INSERT_RECEIVED_RSS_ENTRIES = """
			insert into user_article_states (user_id, article_id, url_hash, sort_at)
			select :recipient, a.id, a.url_hash, coalesce(a.published_at, s.captured_at)
			from rss_snapshots s join article_occurrences o on o.snapshot_id = s.id
			join articles a on a.id = o.article_id
			""";

	private final JdbcClient jdbc;

	private final DSLContext db;

	Articles(JdbcClient jdbc, DSLContext db) {
		this.jdbc = jdbc;
		this.db = db;
	}

	/** Keys from this feed that already have a state for the recipient, including discarded articles. */
	public Set<String> receivedRssKeys(UUID recipient, UUID feed) {
		return Set.copyOf(jdbc.sql("""
				select distinct o.article_key from article_occurrences o
				join rss_snapshots s on s.id = o.snapshot_id
				join user_article_states a on a.article_id = o.article_id
				where s.feed_id = ? and a.user_id = ?
				""").params(feed, recipient).query(String.class).list());
	}

	/**
	 * Records every entry in the snapshot and reuses articles seen in earlier snapshots of the feed.
	 * The caller must hold a lock on the feed.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void ingestRssSnapshot(UUID snapshot, List<NewArticle> entries) {
		for (NewArticle article : entries) {
			UUID id = jdbc.sql("""
					select o.article_id from article_occurrences o
					join rss_snapshots s on s.id = o.snapshot_id
					where s.feed_id = (select feed_id from rss_snapshots where id = :snapshot) and o.article_key = :key
					limit 1
					""")
				.param("snapshot", snapshot)
				.param("key", article.key())
				.query(UUID.class)
				.optional()
				.orElseGet(() -> jdbc.sql("""
						insert into articles (owner_id, title, summary, url, url_hash, published_at)
						select f.owner_id, ?, ?, ?, ?, ?
						from rss_snapshots s join rss_feeds f on f.id = s.feed_id where s.id = ?
						returning id
						""")
					.params(article.title(), article.summary(), article.url(), sha256(article.url()),
							article.publishedAt() == null ? null : Timestamp.from(article.publishedAt()), snapshot)
					.query(UUID.class)
					.single());
			jdbc.sql("""
					insert into article_occurrences (article_id, snapshot_id, article_key) values (?, ?, ?)
					on conflict do nothing
					""")
				.params(id, snapshot, article.key())
				.update();
		}
	}

	/** Delivers selected entries while the caller holds the recipient's active subscription lock. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void deliverRssEntries(UUID recipient, UUID snapshot, List<String> keys) {
		if (keys.isEmpty()) {
			return;
		}
		jdbc.sql(INSERT_RECEIVED_RSS_ENTRIES + """
				where s.id = :snapshot and o.article_key in (:keys)
				on conflict do nothing
				""")
			.param("recipient", recipient)
			.param("snapshot", snapshot)
			.param("keys", keys)
			.update();
	}

	/** Delivers entries first observed after a subscription started. The caller holds the subscription lock. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void deliverNewRssEntries(UUID recipient, UUID snapshot, Instant subscribedAt) {
		jdbc.sql(INSERT_RECEIVED_RSS_ENTRIES + """
				where s.id = :snapshot and not exists (
				    select 1 from article_occurrences earlier
				    where earlier.article_id = a.id and earlier.observed_at <= :subscribedAt
				)
				on conflict do nothing
				""")
			.param("recipient", recipient)
			.param("snapshot", snapshot)
			.param("subscribedAt", Timestamp.from(subscribedAt))
			.update();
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
		var received = receivedAt.atOffset(ZoneOffset.UTC);
		// Withdrawal locks the user before cascading through mail. Take the owner lock in that order.
		db.select(USERS.ID).from(USERS).where(USERS.ID.eq(recipient)).forKeyShare().fetchSingle();
		// Reprocessing and first receipt serialize on the same mail before reading its occurrences.
		db.select(MAILS.ID).from(MAILS).where(MAILS.ID.eq(mail)).forNoKeyUpdate().fetchSingle();
		for (int index = 0; index < articles.size(); index++) {
			LetterArticle article = articles.get(index);
			String key = String.valueOf(index);
			UUID existing = db.select(ARTICLE_OCCURRENCES.ARTICLE_ID)
				.from(ARTICLE_OCCURRENCES)
				.where(ARTICLE_OCCURRENCES.MAIL_ID.eq(mail).and(ARTICLE_OCCURRENCES.ARTICLE_KEY.eq(key)))
				.fetchOne(ARTICLE_OCCURRENCES.ARTICLE_ID);
			if (existing != null) {
				if (rewrite) {
					rewrite(recipient, existing, article, sourceTitle, parserVersion);
				}
				continue;
			}
			byte[] urlHash = sha256(article.url());
			UUID id = db.insertInto(ARTICLES, ARTICLES.OWNER_ID, ARTICLES.TITLE, ARTICLES.SUMMARY, ARTICLES.URL,
					ARTICLES.URL_HASH, ARTICLES.PUBLISHED_AT, ARTICLES.AD, ARTICLES.PARSER_VERSION, ARTICLES.SOURCE_TITLE)
				.values(recipient, article.title(), article.summary(), article.url(), urlHash, received, article.ad(),
						parserVersion, sourceTitle)
				.returningResult(ARTICLES.ID)
				.fetchSingle(ARTICLES.ID);
			db.insertInto(ARTICLE_OCCURRENCES, ARTICLE_OCCURRENCES.ARTICLE_ID, ARTICLE_OCCURRENCES.MAIL_ID,
					ARTICLE_OCCURRENCES.ARTICLE_KEY)
				.values(id, mail, key)
				.execute();
			db.insertInto(USER_ARTICLE_STATES, USER_ARTICLE_STATES.USER_ID, USER_ARTICLE_STATES.ARTICLE_ID,
					USER_ARTICLE_STATES.URL_HASH, USER_ARTICLE_STATES.SORT_AT)
				.values(recipient, id, urlHash, received)
				.execute();
		}
	}

	private void rewrite(UUID recipient, UUID id, LetterArticle article, String sourceTitle, String parserVersion) {
		var forRecipient = USER_ARTICLE_STATES.USER_ID.eq(recipient).and(USER_ARTICLE_STATES.ARTICLE_ID.eq(id));
		// Pick and Discard take the same row lock. Read the state after acquiring it.
		String state = db.select(USER_ARTICLE_STATES.STATE).from(USER_ARTICLE_STATES)
			.where(forRecipient)
			.forUpdate()
			.fetchOne(USER_ARTICLE_STATES.STATE);
		if (!"received".equals(state)) {
			return;
		}
		byte[] urlHash = sha256(article.url());
		db.update(ARTICLES)
			.set(ARTICLES.TITLE, article.title())
			.set(ARTICLES.SUMMARY, article.summary())
			.set(ARTICLES.URL, article.url())
			.set(ARTICLES.URL_HASH, urlHash)
			.set(ARTICLES.AD, article.ad())
			.set(ARTICLES.PARSER_VERSION, parserVersion)
			.set(ARTICLES.SOURCE_TITLE, sourceTitle)
			.where(ARTICLES.ID.eq(id))
			.execute();
		db.update(USER_ARTICLE_STATES).set(USER_ARTICLE_STATES.URL_HASH, urlHash).where(forRecipient).execute();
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

package kr.seheon.joobjoob.feed;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Stores articles from a source and puts them in a user's feed as Received. */
@Service
public class Articles {

	private static final String INSERT_RECEIVED_RSS_ENTRIES = """
			insert into user_article_states (user_id, article_id, url_hash, sort_at)
			select active.user_id, a.id, a.url_hash, coalesce(a.published_at, active.captured_at)
			from active join article_occurrences o on o.snapshot_id = active.id
			join articles a on a.id = o.article_id
			""";

	private final JdbcClient jdbc;

	Articles(JdbcClient jdbc) {
		this.jdbc = jdbc;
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

	/** Delivers selected entries from this snapshot to an active subscriber and preserves existing article states. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void deliverRssEntries(UUID recipient, UUID snapshot, List<String> keys) {
		if (keys.isEmpty()) {
			return;
		}
		jdbc.sql("""
				with active as (
				    select sub.user_id, s.id, s.captured_at
				    from rss_snapshots s join rss_subscriptions sub on sub.feed_id = s.feed_id
				    where s.id = :snapshot and sub.user_id = :recipient and sub.unsubscribed_at is null
				    for update of sub
				)
				""" + INSERT_RECEIVED_RSS_ENTRIES + """
				where o.article_key in (:keys)
				on conflict do nothing
				""")
			.param("recipient", recipient)
			.param("snapshot", snapshot)
			.param("keys", keys)
			.update();
	}

	/**
	 * Delivers entries first observed after each active subscription started. A subscription and the entries it
	 * first observes during registration share a transaction timestamp and are handled by historical import.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void deliverNewRssEntries(UUID snapshot) {
		jdbc.sql("""
				with active as (
				    select sub.user_id, sub.subscribed_at, s.id, s.captured_at
				    from rss_snapshots s join rss_subscriptions sub on sub.feed_id = s.feed_id
				    where s.id = ? and sub.unsubscribed_at is null
				    order by sub.user_id
				    for update of sub
				)
				""" + INSERT_RECEIVED_RSS_ENTRIES + """
				where not exists (
				    select 1 from article_occurrences earlier
				    where earlier.article_id = a.id and earlier.observed_at <= active.subscribed_at
				)
				on conflict do nothing
				""").param(snapshot).update();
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

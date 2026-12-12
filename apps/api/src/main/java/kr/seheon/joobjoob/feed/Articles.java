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
	 * Records the articles seen in one RSS snapshot and makes each one Received for {@code recipient}, unless they
	 * already have it. An article already seen in an earlier snapshot of the same feed is reused, so fetching or
	 * subscribing again never duplicates it. The caller must hold a lock on the feed.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void receiveFromSnapshot(UUID owner, UUID snapshot, List<NewArticle> articles, UUID recipient,
			Instant fetchedAt) {
		for (NewArticle article : articles) {
			byte[] urlHash = sha256(article.url());
			Timestamp publishedAt = article.publishedAt() == null ? null : Timestamp.from(article.publishedAt());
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
						values (?, ?, ?, ?, ?, ?) returning id
						""")
					.params(owner, article.title(), article.summary(), article.url(), urlHash, publishedAt)
					.query(UUID.class)
					.single());
			jdbc.sql("""
					insert into article_occurrences (article_id, snapshot_id, article_key) values (?, ?, ?)
					on conflict do nothing
					""")
				.params(id, snapshot, article.key())
				.update();
			jdbc.sql("""
					insert into user_article_states (user_id, article_id, url_hash, sort_at)
					select ?, id, url_hash, coalesce(published_at, ?) from articles where id = ?
					on conflict do nothing
					""")
				.params(recipient, Timestamp.from(fetchedAt), id)
				.update();
		}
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

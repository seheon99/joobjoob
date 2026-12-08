package kr.seheon.joobjoob.feed;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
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
	 * letter's received time; ids grow in insertion order, which keeps the letter's own order in the feed.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void receiveFromLetter(UUID recipient, UUID mail, Instant receivedAt, String sourceTitle,
			String parserVersion, List<LetterArticle> articles) {
		Timestamp received = Timestamp.from(receivedAt);
		for (int index = 0; index < articles.size(); index++) {
			LetterArticle article = articles.get(index);
			String key = String.valueOf(index);
			boolean known = jdbc.sql("select count(*) from article_occurrences where mail_id = ? and article_key = ?")
				.params(mail, key)
				.query(Integer.class)
				.single() > 0;
			if (known) {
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

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}

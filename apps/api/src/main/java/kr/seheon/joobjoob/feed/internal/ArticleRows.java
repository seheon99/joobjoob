package kr.seheon.joobjoob.feed.internal;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * The article card shared by the Feed and the Library: one select over a user's article states and one mapping, so
 * the two can't drift. Callers append their own {@code where} and {@code order by} on {@code s} (the state row).
 */
final class ArticleRows {

	/** Where an article came from: kind is {@code rss} or {@code newsletter}. */
	record Source(String kind, String title, @JsonInclude(JsonInclude.Include.NON_NULL) UUID feedId) {
	}

	/** {@code ad} marks an Ad, shown with the 광고 label. */
	record FeedArticle(UUID id, String title, String summary, String url, String imageUrl, Instant publishedAt,
			boolean ad, Source source) {
	}

	static final String SELECT = """
			select a.id, a.title, a.summary, a.url, a.image_url, a.published_at, a.ad,
			       o.snapshot_id is not null as rss, coalesce(f.title, a.source_title) as source_title,
			       sn.feed_id, s.state, s.read_at, s.decided_at
			from user_article_states s
			join articles a on a.id = s.article_id
			left join lateral (
			    select snapshot_id from article_occurrences where article_id = a.id order by observed_at desc limit 1
			) o on true
			left join rss_snapshots sn on sn.id = o.snapshot_id
			left join rss_feeds f on f.id = sn.feed_id
			""";

	private ArticleRows() {
	}

	static FeedArticle article(ResultSet rs) throws SQLException {
		return new FeedArticle(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("summary"),
				rs.getString("url"), rs.getString("image_url"), instant(rs.getTimestamp("published_at")),
				rs.getBoolean("ad"), new Source(rs.getBoolean("rss") ? "rss" : "newsletter", rs.getString("source_title"),
						rs.getObject("feed_id", UUID.class)));
	}

	static Instant instant(Timestamp timestamp) {
		return timestamp == null ? null : timestamp.toInstant();
	}

}

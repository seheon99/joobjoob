package kr.seheon.joobjoob.feed.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class FeedController {

	/** Where an article came from: kind is {@code rss} or {@code newsletter}. */
	record Source(String kind, String title) {
	}

	/** {@code ad} marks an Ad, shown with the 광고 label. */
	record FeedArticle(UUID id, String title, String summary, String url, String imageUrl, Instant publishedAt,
			boolean ad, Source source) {
	}

	private final JdbcClient jdbc;

	FeedController(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** The caller's Received articles in their feed order, newest first unless they chose oldest first. */
	// shortcut: no pagination; add a cursor on (sort_at, article_id) once feeds get long.
	@GetMapping("/v1/feed")
	Map<String, List<FeedArticle>> feed(@AuthenticationPrincipal UUID user) {
		List<FeedArticle> articles = jdbc.sql("""
				select a.id, a.title, a.summary, a.url, a.image_url, a.published_at, a.ad,
				       o.snapshot_id is not null as rss, coalesce(f.title, a.source_title) as source_title
				from user_article_states s
				join articles a on a.id = s.article_id
				left join lateral (
				    select snapshot_id from article_occurrences where article_id = a.id order by observed_at desc limit 1
				) o on true
				left join rss_snapshots sn on sn.id = o.snapshot_id
				left join rss_feeds f on f.id = sn.feed_id
				where s.user_id = :user and s.state = 'received'
				order by case when (select feed_order from user_preferences where user_id = :user) = 'oldest_first'
				              then s.sort_at end asc,
				         s.sort_at desc, s.article_id
				""")
			.param("user", user)
			.query((rs, row) -> new FeedArticle(rs.getObject("id", UUID.class), rs.getString("title"),
					rs.getString("summary"), rs.getString("url"), rs.getString("image_url"),
					rs.getTimestamp("published_at") == null ? null : rs.getTimestamp("published_at").toInstant(),
					rs.getBoolean("ad"), new Source(rs.getBoolean("rss") ? "rss" : "newsletter", rs.getString("source_title"))))
			.list();
		return Map.of("articles", articles);
	}

}

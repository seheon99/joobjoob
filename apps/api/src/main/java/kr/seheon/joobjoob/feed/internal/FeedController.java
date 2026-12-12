package kr.seheon.joobjoob.feed.internal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.seheon.joobjoob.feed.internal.ArticleRows.FeedArticle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class FeedController {

	private final JdbcClient jdbc;

	FeedController(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** The caller's Received articles in their feed order, newest first unless they chose oldest first. */
	// shortcut: no pagination; add a cursor on (sort_at, article_id) once feeds get long.
	@GetMapping("/v1/feed")
	Map<String, List<FeedArticle>> feed(@AuthenticationPrincipal UUID user) {
		List<FeedArticle> articles = jdbc.sql(ArticleRows.SELECT + """
				where s.user_id = :user and s.state = 'received'
				  and (sn.feed_id is null or exists (
				      select 1 from rss_subscriptions sub
				      where sub.feed_id = sn.feed_id and sub.user_id = s.user_id and sub.unsubscribed_at is null
				  ))
				order by case when (select feed_order from user_preferences where user_id = :user) = 'oldest_first'
				              then s.sort_at end asc,
				         s.sort_at desc, s.article_id
				""")
			.param("user", user)
			.query((rs, row) -> ArticleRows.article(rs))
			.list();
		return Map.of("articles", articles);
	}

}

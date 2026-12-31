package kr.seheon.joobjoob.feed.internal;

import static kr.seheon.joobjoob.db.Tables.RSS_SNAPSHOTS;
import static kr.seheon.joobjoob.db.Tables.RSS_SUBSCRIPTIONS;
import static kr.seheon.joobjoob.db.Tables.USER_ARTICLE_STATES;
import static kr.seheon.joobjoob.db.Tables.USER_PREFERENCES;
import static kr.seheon.joobjoob.feed.internal.ArticleStates.State.RECEIVED;
import static org.jooq.impl.DSL.exists;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.when;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import kr.seheon.joobjoob.feed.NewsletterImages;
import kr.seheon.joobjoob.feed.internal.ArticleRows.FeedArticle;
import org.jooq.DSLContext;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class FeedController {

	private final DSLContext db;

	private final NewsletterImages newsletters;

	FeedController(DSLContext db, NewsletterImages newsletters) {
		this.db = db;
		this.newsletters = newsletters;
	}

	/** The caller's Received articles in their feed order, newest first unless they chose oldest first. */
	// shortcut: no pagination; add a cursor on (sort_at, article_id) once feeds get long.
	@GetMapping("/v1/feed")
	Feed feed(@AuthenticationPrincipal Long user) {
		var oldestFirst = field(select(USER_PREFERENCES.FEED_ORDER).from(USER_PREFERENCES)
			.where(USER_PREFERENCES.USER_ID.eq(user))).eq("oldest_first");
		var subscribed = exists(selectOne().from(RSS_SUBSCRIPTIONS)
			.where(RSS_SUBSCRIPTIONS.FEED_ID.eq(RSS_SNAPSHOTS.FEED_ID),
				RSS_SUBSCRIPTIONS.USER_ID.eq(USER_ARTICLE_STATES.USER_ID),
				RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT.isNull()));
		List<FeedArticle> articles = ArticleRows.selectArticles(db, newsletters)
			.where(USER_ARTICLE_STATES.USER_ID.eq(user), USER_ARTICLE_STATES.STATE.eq(RECEIVED.column()),
				RSS_SNAPSHOTS.FEED_ID.isNull().or(subscribed))
			.orderBy(when(oldestFirst, USER_ARTICLE_STATES.SORT_AT).asc(), USER_ARTICLE_STATES.SORT_AT.desc(),
				USER_ARTICLE_STATES.ARTICLE_ID.asc())
			.fetch(row -> row.value1());
		return new Feed(articles);
	}

	@Schema(requiredProperties = { "articles" })
	record Feed(List<FeedArticle> articles) {
	}
}

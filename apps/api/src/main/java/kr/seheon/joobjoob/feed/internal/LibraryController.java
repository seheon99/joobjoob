package kr.seheon.joobjoob.feed.internal;

import static kr.seheon.joobjoob.db.Tables.USER_ARTICLE_STATES;
import static kr.seheon.joobjoob.feed.internal.ArticleStates.State.DISCARDED;
import static kr.seheon.joobjoob.feed.internal.ArticleStates.State.RECEIVED;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kr.seheon.joobjoob.feed.NewsletterImages;
import kr.seheon.joobjoob.feed.internal.ArticleRows.FeedArticle;
import org.jooq.DSLContext;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LibraryController {

	/** A Feed article card plus when the user decided it. */
	@Schema(requiredProperties = { "id", "title", "url", "ad", "source", "decidedAt" })
	record LibraryArticle(@JsonUnwrapped FeedArticle article, Instant decidedAt) {
	}

	/** 챙긴 소식 (Picked, not Read), 읽은 소식 (Picked and Read) and 버린 소식 (Discarded). */
	@Schema(requiredProperties = { "picked", "read", "discarded" })
	record Library(List<LibraryArticle> picked, List<LibraryArticle> read, List<LibraryArticle> discarded) {
	}

	private final DSLContext db;

	private final NewsletterImages newsletters;

	LibraryController(DSLContext db, NewsletterImages newsletters) {
		this.db = db;
		this.newsletters = newsletters;
	}

	/** The caller's decided articles in three lists, each newest decision first; the feed order doesn't apply. */
	// shortcut: no pagination; add a cursor on (decided_at, article_id) once libraries get long.
	@GetMapping("/v1/library")
	Library library(@AuthenticationPrincipal Long user) {
		Library library = new Library(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
		ArticleRows.selectArticles(db, newsletters)
			.where(USER_ARTICLE_STATES.USER_ID.eq(user), USER_ARTICLE_STATES.STATE.ne(RECEIVED.column()))
			.orderBy(USER_ARTICLE_STATES.DECIDED_AT.desc(), USER_ARTICLE_STATES.ARTICLE_ID.asc())
			.fetch()
			.forEach(row -> {
				LibraryArticle article = new LibraryArticle(row.value1(),
						ArticleRows.instant(row.get(USER_ARTICLE_STATES.DECIDED_AT)));
				if (DISCARDED.column().equals(row.get(USER_ARTICLE_STATES.STATE))) {
					library.discarded().add(article);
				}
				else if (row.get(USER_ARTICLE_STATES.READ_AT) == null) {
					library.picked().add(article);
				}
				else {
					library.read().add(article);
				}
			});
		return library;
	}

}

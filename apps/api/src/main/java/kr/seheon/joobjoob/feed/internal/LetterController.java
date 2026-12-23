package kr.seheon.joobjoob.feed.internal;

import static kr.seheon.joobjoob.db.Tables.ARTICLE_OCCURRENCES;
import static kr.seheon.joobjoob.db.Tables.USER_ARTICLE_STATES;

import java.util.UUID;
import kr.seheon.joobjoob.ErrorResponses;
import kr.seheon.joobjoob.mail.Mails;
import org.jooq.DSLContext;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class LetterController {

	/** The letter an article was extracted from. */
	record Letter(String html, String text) {
	}

	private final DSLContext db;

	private final Mails mails;

	LetterController(DSLContext db, Mails mails) {
		this.db = db;
		this.mails = mails;
	}

	/**
	 * The letter behind one of the caller's articles. 404 for an RSS article, which has none, and for an article that
	 * isn't the caller's, so its existence never leaks.
	 */
	@ErrorResponses({ HttpStatus.NOT_FOUND })
	@GetMapping("/v1/articles/{id}/letter")
	Letter read(@AuthenticationPrincipal UUID user, @PathVariable UUID id) {
		return db.select(ARTICLE_OCCURRENCES.MAIL_ID)
			.from(USER_ARTICLE_STATES)
			.join(ARTICLE_OCCURRENCES).on(ARTICLE_OCCURRENCES.ARTICLE_ID.eq(USER_ARTICLE_STATES.ARTICLE_ID))
			.where(USER_ARTICLE_STATES.USER_ID.eq(user)
				.and(USER_ARTICLE_STATES.ARTICLE_ID.eq(id))
				.and(ARTICLE_OCCURRENCES.MAIL_ID.isNotNull()))
			.limit(1)
			.fetchOptional(ARTICLE_OCCURRENCES.MAIL_ID)
			.flatMap(mails::body)
			.map(body -> new Letter(body.html(), body.text()))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

}

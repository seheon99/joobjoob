package kr.seheon.joobjoob.mail.internal;

import static kr.seheon.joobjoob.db.Tables.MAILS;
import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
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
class MailListController {

	@Schema(requiredProperties = { "id", "from", "receivedAt" })
	record ListedMail(UUID id, String from, String subject, Instant receivedAt) {
	}

	/** A mail with its bodies as Stalwart decoded them; the web shows the HTML only in a sandbox. */
	@Schema(requiredProperties = { "id", "from", "receivedAt" })
	record ReadMail(UUID id, String from, String subject, Instant receivedAt, String html, String text) {
	}

	private record Located(String account, String email, ListedMail mail) {
	}

	private final DSLContext db;

	private final Stalwart stalwart;

	MailListController(DSLContext db, Stalwart stalwart) {
		this.db = db;
		this.stalwart = stalwart;
	}

	/** Mail sent to the caller's address that didn't become articles, newest first. */
	// shortcut: no pagination; add a cursor on (received_at, id) once mail lists get long.
	@GetMapping("/v1/mail")
	MailList mail(@AuthenticationPrincipal UUID user) {
		return new MailList(db.select(MAILS.ID, MAILS.FROM_ADDRESS, MAILS.SUBJECT, MAILS.RECEIVED_AT)
			.from(MAILS)
			.join(PERSONAL_ADDRESSES).on(PERSONAL_ADDRESSES.ID.eq(MAILS.PERSONAL_ADDRESS_ID))
			.where(PERSONAL_ADDRESSES.USER_ID.eq(user).and(MAILS.IN_MAIL_LIST.isTrue()))
			.orderBy(MAILS.RECEIVED_AT.desc(), MAILS.ID.desc())
			.fetch(r -> new ListedMail(r.value1(), r.value2(), r.value3(), r.value4().toInstant())));
	}

	/** One of the caller's mails with its body; 404 for anyone else's mail, so its existence never leaks. */
	@ErrorResponses({ HttpStatus.NOT_FOUND })
	@GetMapping("/v1/mail/{id}")
	ReadMail read(@AuthenticationPrincipal UUID user, @PathVariable UUID id) {
		Located located = db.select(PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID, MAILS.JMAP_EMAIL_ID,
				MAILS.ID, MAILS.FROM_ADDRESS, MAILS.SUBJECT, MAILS.RECEIVED_AT)
			.from(MAILS)
			.join(PERSONAL_ADDRESSES).on(PERSONAL_ADDRESSES.ID.eq(MAILS.PERSONAL_ADDRESS_ID))
			.where(MAILS.ID.eq(id).and(PERSONAL_ADDRESSES.USER_ID.eq(user)))
			.fetchOptional(r -> new Located(r.value1(), r.value2(),
					new ListedMail(r.value3(), r.value4(), r.value5(), r.value6().toInstant())))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		Mails.Body body = stalwart.body(located.account(), located.email())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		ListedMail mail = located.mail();
		return new ReadMail(mail.id(), mail.from(), mail.subject(), mail.receivedAt(), body.html(), body.text());
	}

	@Schema(requiredProperties = { "mails" })
	record MailList(List<ListedMail> mails) {
	}
}

package kr.seheon.joobjoob.mail.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class MailListController {

	record ListedMail(UUID id, String from, String subject, Instant receivedAt) {
	}

	/** A mail with its bodies as Stalwart decoded them; the web shows the HTML only in a sandbox. */
	record ReadMail(UUID id, String from, String subject, Instant receivedAt, String html, String text) {
	}

	private record Located(String account, String email, ListedMail mail) {
	}

	private final JdbcClient jdbc;

	private final Stalwart stalwart;

	MailListController(JdbcClient jdbc, Stalwart stalwart) {
		this.jdbc = jdbc;
		this.stalwart = stalwart;
	}

	/** Mail sent to the caller's address that didn't become articles, newest first. */
	// shortcut: no pagination; add a cursor on (received_at, id) once mail lists get long.
	@GetMapping("/v1/mail")
	Map<String, List<ListedMail>> mail(@AuthenticationPrincipal UUID user) {
		return Map.of("mails", jdbc.sql("""
				select m.id, m.from_address, m.subject, m.received_at
				from mails m join personal_addresses a on a.id = m.personal_address_id
				where a.user_id = ? and m.in_mail_list
				order by m.received_at desc, m.id desc
				""")
			.param(user)
			.query((rs, i) -> new ListedMail(rs.getObject("id", UUID.class), rs.getString("from_address"),
					rs.getString("subject"), rs.getTimestamp("received_at").toInstant()))
			.list());
	}

	/** One of the caller's mails with its body; 404 for anyone else's mail, so its existence never leaks. */
	@GetMapping("/v1/mail/{id}")
	ReadMail read(@AuthenticationPrincipal UUID user, @PathVariable UUID id) {
		Located located = jdbc.sql("""
				select a.stalwart_account_id, m.jmap_email_id, m.id, m.from_address, m.subject, m.received_at
				from mails m join personal_addresses a on a.id = m.personal_address_id
				where m.id = ? and a.user_id = ?
				""")
			.params(id, user)
			.query((rs, i) -> new Located(rs.getString(1), rs.getString(2),
					new ListedMail(rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5),
							rs.getTimestamp(6).toInstant())))
			.optional()
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		Stalwart.Body body = stalwart.body(located.account(), located.email())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		ListedMail mail = located.mail();
		return new ReadMail(mail.id(), mail.from(), mail.subject(), mail.receivedAt(), body.html(), body.text());
	}

}

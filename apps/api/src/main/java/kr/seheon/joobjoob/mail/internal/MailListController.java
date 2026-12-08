package kr.seheon.joobjoob.mail.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MailListController {

	record ListedMail(UUID id, String from, String subject, Instant receivedAt) {
	}

	private final JdbcClient jdbc;

	MailListController(JdbcClient jdbc) {
		this.jdbc = jdbc;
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

}

package kr.seheon.joobjoob.mail;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** What other modules may do with recorded mail. */
@Component
public class Mails {

	private final JdbcClient jdbc;

	Mails(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Shows a mail that didn't become articles in its user's mail list. */
	public void showInMailList(UUID mail) {
		jdbc.sql("update mails set in_mail_list = true where id = ?").param(mail).update();
	}

}

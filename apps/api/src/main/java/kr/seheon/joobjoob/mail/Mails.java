package kr.seheon.joobjoob.mail;

import java.util.Optional;
import java.util.UUID;
import kr.seheon.joobjoob.mail.internal.Stalwart;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** What other modules may do with recorded mail. */
@Component
public class Mails {

	private final JdbcClient jdbc;

	private final Stalwart stalwart;

	Mails(JdbcClient jdbc, Stalwart stalwart) {
		this.jdbc = jdbc;
		this.stalwart = stalwart;
	}

	/** Shows a mail that didn't become articles in its user's mail list. */
	public void showInMailList(UUID mail) {
		jdbc.sql("update mails set in_mail_list = true where id = ?").param(mail).update();
	}

	/** A recorded mail as it was received, for reprocessing; empty when it's gone, e.g. its user withdrew. */
	public Optional<MailReceived> received(UUID mail) {
		return jdbc.sql("""
				select m.id, p.user_id, m.message_id, m.from_address, m.list_id, m.subject, m.received_at,
				       p.stalwart_account_id, m.jmap_email_id, m.blob_id
				from mails m join personal_addresses p on p.id = m.personal_address_id where m.id = ?
				""")
			.param(mail)
			.query((rs, i) -> new MailReceived(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
					rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
					rs.getTimestamp(7).toInstant(), rs.getString(8), rs.getString(9), rs.getString(10)))
			.optional();
	}

	/** The mail's raw RFC 5322 bytes, kept in Stalwart. */
	public byte[] raw(UUID mail) {
		Located located = locate(mail);
		return stalwart.download(located.account(), located.blob());
	}

	/** Records that {@code newsletter}'s letter became articles, takes it off the mail list and moves it to the Processed mailbox. */
	public void markParsed(UUID mail, String newsletter) {
		mark(mail, newsletter, "parsed", "Processed");
	}

	/**
	 * Records that {@code newsletter}'s mail that isn't a letter (a followed confirmation) needs nothing more, takes it
	 * off the mail list and moves it to the Processed mailbox. Its status is stored as parsed: done with.
	 */
	public void markHandled(UUID mail, String newsletter) {
		mark(mail, newsletter, "parsed", "Processed");
	}

	/** Records that {@code newsletter}'s parser found nothing in the letter and moves it to the Failed mailbox. */
	public void markFailed(UUID mail, String newsletter) {
		mark(mail, newsletter, "failed", "Failed");
	}

	private void mark(UUID mail, String newsletter, String status, String mailbox) {
		jdbc.sql("update mails set newsletter_id = ?, processing_status = ?, in_mail_list = false where id = ?")
			.params(newsletter, status, mail)
			.update();
		Located located = locate(mail);
		stalwart.moveTo(located.account(), located.email(), mailbox);
	}

	private Located locate(UUID mail) {
		return jdbc.sql("""
				select p.stalwart_account_id, m.jmap_email_id, m.blob_id
				from mails m join personal_addresses p on p.id = m.personal_address_id where m.id = ?
				""")
			.param(mail)
			.query((rs, i) -> new Located(rs.getString(1), rs.getString(2), rs.getString(3)))
			.single();
	}

	private record Located(String account, String email, String blob) {
	}

}

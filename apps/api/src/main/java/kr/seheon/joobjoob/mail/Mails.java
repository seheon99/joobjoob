package kr.seheon.joobjoob.mail;

import static kr.seheon.joobjoob.db.Tables.MAILS;
import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;

import java.util.Optional;
import java.util.UUID;
import kr.seheon.joobjoob.mail.internal.Stalwart;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;

/** What other modules may do with recorded mail. */
@Component
public class Mails {

	private final DSLContext db;

	private final Stalwart stalwart;

	Mails(DSLContext db, Stalwart stalwart) {
		this.db = db;
		this.stalwart = stalwart;
	}

	/** Shows a mail that didn't become articles in its user's mail list. */
	public void showInMailList(UUID mail) {
		db.update(MAILS).set(MAILS.IN_MAIL_LIST, true).where(MAILS.ID.eq(mail)).execute();
	}

	/** A recorded mail as it was received, for reprocessing; empty when it's gone, e.g. its user withdrew. */
	public Optional<MailReceived> received(UUID mail) {
		return db.select(MAILS.ID, PERSONAL_ADDRESSES.USER_ID, MAILS.MESSAGE_ID, MAILS.FROM_ADDRESS,
				MAILS.LIST_ID, MAILS.SUBJECT, MAILS.RECEIVED_AT, PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID,
				MAILS.JMAP_EMAIL_ID, MAILS.BLOB_ID)
			.from(MAILS)
			.join(PERSONAL_ADDRESSES).on(PERSONAL_ADDRESSES.ID.eq(MAILS.PERSONAL_ADDRESS_ID))
			.where(MAILS.ID.eq(mail))
			.fetchOptional(r -> new MailReceived(r.get(MAILS.ID), r.get(PERSONAL_ADDRESSES.USER_ID),
					r.get(MAILS.MESSAGE_ID), r.get(MAILS.FROM_ADDRESS), r.get(MAILS.LIST_ID), r.get(MAILS.SUBJECT),
					r.get(MAILS.RECEIVED_AT).toInstant(), r.get(PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID),
					r.get(MAILS.JMAP_EMAIL_ID), r.get(MAILS.BLOB_ID)));
	}

	/** A mail's bodies as Stalwart decoded them; either is null when the mail has no part of that type. */
	public record Body(String html, String text) {
	}

	/** The mail's decoded bodies; empty when Stalwart no longer has the mail. */
	public Optional<Body> body(UUID mail) {
		Located located = locate(mail);
		return stalwart.body(located.account(), located.email()).map(body -> new Body(body.html(), body.text()));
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
		db.update(MAILS)
			.set(MAILS.NEWSLETTER_ID, newsletter)
			.set(MAILS.PROCESSING_STATUS, status)
			.set(MAILS.IN_MAIL_LIST, false)
			.where(MAILS.ID.eq(mail))
			.execute();
		Located located = locate(mail);
		stalwart.moveTo(located.account(), located.email(), mailbox);
	}

	private Located locate(UUID mail) {
		return db.select(PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID, MAILS.JMAP_EMAIL_ID, MAILS.BLOB_ID)
			.from(MAILS)
			.join(PERSONAL_ADDRESSES).on(PERSONAL_ADDRESSES.ID.eq(MAILS.PERSONAL_ADDRESS_ID))
			.where(MAILS.ID.eq(mail))
			.fetchSingle(r -> new Located(r.value1(), r.value2(), r.value3()));
	}

	private record Located(String account, String email, String blob) {
	}

}

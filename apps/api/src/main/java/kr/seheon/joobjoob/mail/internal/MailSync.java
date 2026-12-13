package kr.seheon.joobjoob.mail.internal;

import static kr.seheon.joobjoob.db.Tables.MAILS;
import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kr.seheon.joobjoob.mail.MailReceived;
import org.jooq.DSLContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records the mail that arrived in an account's Inbox or Junk since its stored JMAP state, and publishes
 * {@link MailReceived} for each mail recorded for the first time.
 */
@Component
class MailSync {

	private final DSLContext db;

	private final Stalwart stalwart;

	private final ApplicationEventPublisher events;

	MailSync(DSLContext db, Stalwart stalwart, ApplicationEventPublisher events) {
		this.db = db;
		this.stalwart = stalwart;
		this.events = events;
	}

	/** Account ids of every active user's address; a withdrawn user's address row is gone. */
	List<String> accounts() {
		return db.select(PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID).from(PERSONAL_ADDRESSES)
			.fetch(PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID);
	}

	boolean isActive(String accountId) {
		return db.fetchExists(PERSONAL_ADDRESSES, PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID.eq(accountId));
	}

	/**
	 * Mail and the new state are committed together, so the state never advances past unrecorded mail. The advisory
	 * lock lets only one sync per account run at a time.
	 */
	@Transactional
	void sync(String accountId) {
		db.fetch("select pg_advisory_xact_lock(hashtext(?))", accountId);
		Optional<Address> found = db.select(PERSONAL_ADDRESSES.ID, PERSONAL_ADDRESSES.USER_ID,
				PERSONAL_ADDRESSES.JMAP_EMAIL_STATE)
			.from(PERSONAL_ADDRESSES)
			.where(PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID.eq(accountId))
			.fetchOptional(r -> new Address(r.value1(), r.value2(), r.value3()));
		if (found.isEmpty()) {
			return;
		}
		Address address = found.get();
		Set<String> inboxAndJunk = stalwart.inboxAndJunk(accountId);
		String state = address.state();
		while (true) {
			Optional<Stalwart.Changes> changes = state == null ? Optional.empty() : stalwart.changes(accountId, state);
			Stalwart.Changes batch = changes.orElseGet(() -> stalwart.everything(accountId, inboxAndJunk));
			batch.emails()
				.stream()
				.filter(email -> email.mailboxIds().stream().anyMatch(inboxAndJunk::contains))
				.forEach(email -> record(address, accountId, email));
			state = batch.newState();
			if (!batch.hasMore()) {
				break;
			}
		}
		db.update(PERSONAL_ADDRESSES)
			.set(PERSONAL_ADDRESSES.JMAP_EMAIL_STATE, state)
			.where(PERSONAL_ADDRESSES.ID.eq(address.id()))
			.execute();
	}

	private void record(Address address, String accountId, Stalwart.Email email) {
		// A mail without a Message-ID still gets a stable key, so one malformed mail never blocks the account.
		String messageId = email.messageId() == null ? "jmap:" + email.id() : email.messageId();
		db.insertInto(MAILS, MAILS.PERSONAL_ADDRESS_ID, MAILS.MESSAGE_ID, MAILS.FROM_ADDRESS, MAILS.SUBJECT,
				MAILS.RECEIVED_AT, MAILS.JMAP_EMAIL_ID, MAILS.BLOB_ID, MAILS.LIST_ID)
			.values(address.id(), messageId, email.from(), email.subject(), email.receivedAt().atOffset(ZoneOffset.UTC),
					email.id(), email.blobId(), email.listId())
			.onConflict(MAILS.PERSONAL_ADDRESS_ID, MAILS.MESSAGE_ID)
			.doNothing()
			.returningResult(MAILS.ID)
			.fetchOptional(MAILS.ID)
			.ifPresentOrElse(mail -> events.publishEvent(new MailReceived(mail, address.user(), messageId, email.from(),
					email.listId(), email.subject(), email.receivedAt(), accountId, email.id(), email.blobId())),
					() -> fileRedelivered(address, accountId, email, messageId));
	}

	/**
	 * A second copy of a recorded mail follows the first one's outcome; it is never processed again on its own.
	 */
	// shortcut: a copy arriving while the first is still pending stays in Inbox; the operator can reprocess it.
	private void fileRedelivered(Address address, String accountId, Stalwart.Email email, String messageId) {
		String status = db.select(MAILS.PROCESSING_STATUS)
			.from(MAILS)
			.where(MAILS.PERSONAL_ADDRESS_ID.eq(address.id()).and(MAILS.MESSAGE_ID.eq(messageId)))
			.fetchSingle(MAILS.PROCESSING_STATUS);
		switch (status) {
			case "parsed" -> stalwart.moveTo(accountId, email.id(), "Processed");
			case "failed" -> stalwart.moveTo(accountId, email.id(), "Failed");
			default -> {
			}
		}
	}

	private record Address(UUID id, UUID user, String state) {
	}

}

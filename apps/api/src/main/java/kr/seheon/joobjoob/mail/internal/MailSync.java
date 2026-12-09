package kr.seheon.joobjoob.mail.internal;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kr.seheon.joobjoob.mail.MailReceived;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records the mail that arrived in an account's Inbox or Junk since its stored JMAP state, and publishes
 * {@link MailReceived} for each mail recorded for the first time.
 */
@Component
class MailSync {

	private final JdbcClient jdbc;

	private final Stalwart stalwart;

	private final ApplicationEventPublisher events;

	MailSync(JdbcClient jdbc, Stalwart stalwart, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.stalwart = stalwart;
		this.events = events;
	}

	/** Account ids of every active user's address; a withdrawn user's address row is gone. */
	List<String> accounts() {
		return jdbc.sql("select stalwart_account_id from personal_addresses").query(String.class).list();
	}

	boolean isActive(String accountId) {
		return jdbc.sql("select count(*) from personal_addresses where stalwart_account_id = ?")
			.param(accountId)
			.query(Integer.class)
			.single() > 0;
	}

	/**
	 * Mail and the new state are committed together, so the state never advances past unrecorded mail. The advisory
	 * lock lets only one sync per account run at a time.
	 */
	@Transactional
	void sync(String accountId) {
		jdbc.sql("select pg_advisory_xact_lock(hashtext(?))").param(accountId).query(Object.class).single();
		Optional<Address> found = jdbc
			.sql("select id, user_id, jmap_email_state from personal_addresses where stalwart_account_id = ?")
			.param(accountId)
			.query((rs, i) -> new Address(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
					rs.getString("jmap_email_state")))
			.optional();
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
		jdbc.sql("update personal_addresses set jmap_email_state = ? where id = ?").params(state, address.id()).update();
	}

	private void record(Address address, String accountId, Stalwart.Email email) {
		// A mail without a Message-ID still gets a stable key, so one malformed mail never blocks the account.
		String messageId = email.messageId() == null ? "jmap:" + email.id() : email.messageId();
		jdbc.sql("""
				insert into mails (personal_address_id, message_id, from_address, subject, received_at,
				                   jmap_email_id, blob_id, list_id)
				values (?, ?, ?, ?, ?, ?, ?, ?)
				on conflict (personal_address_id, message_id) do nothing
				returning id
				""")
			.params(address.id(), messageId, email.from(), email.subject(), Timestamp.from(email.receivedAt()),
					email.id(), email.blobId(), email.listId())
			.query(UUID.class)
			.optional()
			.ifPresentOrElse(mail -> events.publishEvent(new MailReceived(mail, address.user(), messageId, email.from(),
					email.listId(), email.subject(), email.receivedAt(), accountId, email.id(), email.blobId())),
					() -> fileRedelivered(address, accountId, email, messageId));
	}

	/**
	 * A second copy of a recorded mail follows the first one's outcome; it is never processed again on its own.
	 */
	// shortcut: a copy arriving while the first is still pending stays in Inbox; the operator can reprocess it.
	private void fileRedelivered(Address address, String accountId, Stalwart.Email email, String messageId) {
		String status = jdbc
			.sql("select processing_status from mails where personal_address_id = ? and message_id = ?")
			.params(address.id(), messageId)
			.query(String.class)
			.single();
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

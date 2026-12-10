package kr.seheon.joobjoob.identity.internal;

import java.util.UUID;
import kr.seheon.joobjoob.identity.UserWithdrawing;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Withdrawal of an Account User and deletion of a Guest User's data: the same irreversible deletion. Every table that
 * holds a user's data cascades from {@code users}; what may outlive the user is kept by {@link UserWithdrawing}
 * listeners. Withdrawing a user who is already gone does nothing.
 */
@Component
class Withdrawals {

	private final JdbcClient jdbc;

	private final ApplicationEventPublisher events;

	private final WithdrawalLedger ledger;

	Withdrawals(JdbcClient jdbc, ApplicationEventPublisher events, WithdrawalLedger ledger) {
		this.jdbc = jdbc;
		this.events = events;
		this.ledger = ledger;
	}

	/** Records the withdrawal in the ledger, then deletes the user. */
	@Transactional
	void withdraw(UUID user) {
		if (lock(user)) {
			// Written before the commit: if the deletion then fails, the next start's replay finishes it.
			ledger.record(user);
			delete(user);
		}
	}

	/** Deletes a user the ledger already holds, as a replay after a backup restore does. */
	@Transactional
	void erase(UUID user) {
		if (lock(user)) {
			delete(user);
		}
	}

	// Locks the user, so a concurrent request can't add rows the cascade would miss.
	private boolean lock(UUID user) {
		return jdbc.sql("select id from users where id = ? for update").param(user).query(UUID.class).optional()
			.isPresent();
	}

	private void delete(UUID user) {
		events.publishEvent(new UserWithdrawing(user));
		// Completed publications are kept. MailReceived, the only persisted event, carries the user id and mail
		// metadata; a new persisted event must carry the user id too, or be purged here some other way.
		jdbc.sql("delete from event_publication where serialized_event like ?").param("%" + user + "%").update();
		jdbc.sql("delete from users where id = ?").param(user).update();
	}

}

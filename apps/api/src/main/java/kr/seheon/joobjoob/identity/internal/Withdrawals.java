package kr.seheon.joobjoob.identity.internal;

import static kr.seheon.joobjoob.db.Tables.EVENT_PUBLICATION;
import static kr.seheon.joobjoob.db.Tables.USERS;

import kr.seheon.joobjoob.identity.UserWithdrawing;
import org.jooq.DSLContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Withdrawal of an Account User and deletion of a Guest User's data: the same irreversible deletion. Every table that
 * holds a user's data cascades from {@code users}; what may outlive the user is kept by {@link UserWithdrawing}
 * listeners. Withdrawing a user who is already gone does nothing.
 */
@Component
class Withdrawals {

	private final DSLContext sql;

	private final ApplicationEventPublisher events;

	private final WithdrawalLedger ledger;

	Withdrawals(DSLContext sql, ApplicationEventPublisher events, WithdrawalLedger ledger) {
		this.sql = sql;
		this.events = events;
		this.ledger = ledger;
	}

	/** Records the withdrawal in the ledger, then deletes the user. */
	@Transactional
	void withdraw(Long user) {
		if (lock(user)) {
			// Written before the commit: if the deletion then fails, the next start's replay finishes it.
			ledger.record(user);
			delete(user);
		}
	}

	/** Deletes a user the ledger already holds, as a replay after a backup restore does. */
	@Transactional
	void erase(Long user) {
		if (lock(user)) {
			delete(user);
		}
	}

	// Locks the user, so a concurrent request can't add rows the cascade would miss.
	private boolean lock(Long user) {
		return sql.select(USERS.ID)
			.from(USERS)
			.where(USERS.ID.eq(user))
			.forUpdate()
			.fetchOptional()
			.isPresent();
	}

	private void delete(Long user) {
		events.publishEvent(new UserWithdrawing(user));
		// Completed publications are kept. MailReceived, the only persisted event, carries the user id and mail
		// metadata; a new persisted event must carry the user id too, or be purged here some other way.
		sql.deleteFrom(EVENT_PUBLICATION)
			.where(org.jooq.impl.DSL.condition("serialized_event::jsonb @> jsonb_build_object('user', {0})", user))
			.execute();
		sql.deleteFrom(USERS).where(USERS.ID.eq(user)).execute();
	}

}

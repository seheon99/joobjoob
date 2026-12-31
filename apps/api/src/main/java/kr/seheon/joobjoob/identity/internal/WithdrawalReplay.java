package kr.seheon.joobjoob.identity.internal;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * On every start, withdraws again any user in the ledger who is present, which only happens after a database backup
 * taken before their withdrawal was restored.
 */
@Component
class WithdrawalReplay {

	private final WithdrawalLedger ledger;

	private final Withdrawals withdrawals;

	WithdrawalReplay(WithdrawalLedger ledger, Withdrawals withdrawals) {
		this.ledger = ledger;
		this.withdrawals = withdrawals;
	}

	@EventListener(ApplicationReadyEvent.class)
	void replay() {
		ledger.users().forEach(withdrawals::erase);
		// Older deployments wrote UUIDs. They cannot refer to numeric IDs after #217's reset;
		// rewriting the ledger leaves only valid numeric entries and starts the new format cleanly.
		ledger.prune();
	}

}

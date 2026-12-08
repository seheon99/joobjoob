package kr.seheon.joobjoob.mail.internal;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs account syncs in the background. Triggers for an account that already has a sync waiting are merged into it,
 * so a burst of triggers during a running sync leads to exactly one follow-up sync.
 */
class MailSyncTrigger {

	private static final Logger log = LoggerFactory.getLogger(MailSyncTrigger.class);

	private final Set<String> waiting = ConcurrentHashMap.newKeySet();

	private final Consumer<String> sync;

	private final Executor executor;

	MailSyncTrigger(Consumer<String> sync, Executor executor) {
		this.sync = sync;
		this.executor = executor;
	}

	void trigger(String accountId) {
		if (waiting.add(accountId)) {
			executor.execute(() -> {
				// Leaving the waiting set before syncing lets a trigger that arrives mid-sync queue one follow-up.
				waiting.remove(accountId);
				try {
					sync.accept(accountId);
				}
				catch (RuntimeException e) {
					// The state token didn't advance, so the next trigger or reconciliation retries this mail.
					log.warn("event=mail_sync_failed account={}", accountId, e);
				}
			});
		}
	}

}

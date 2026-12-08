package kr.seheon.joobjoob.mail.internal;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs account syncs in the background, at most one per account at a time. Triggers that arrive while an account's
 * sync is waiting or running are merged into exactly one follow-up sync, run by the same worker.
 */
class MailSyncTrigger {

	private static final Logger log = LoggerFactory.getLogger(MailSyncTrigger.class);

	/** Accounts with a sync waiting or running, each mapped to whether a trigger arrived since that sync started. */
	private final Map<String, Boolean> dirty = new ConcurrentHashMap<>();

	private final Consumer<String> sync;

	private final Executor executor;

	MailSyncTrigger(Consumer<String> sync, Executor executor) {
		this.sync = sync;
		this.executor = executor;
	}

	void trigger(String accountId) {
		if (dirty.merge(accountId, false, (running, ignored) -> true)) {
			return;
		}
		executor.execute(() -> {
			do {
				dirty.put(accountId, false);
				try {
					sync.accept(accountId);
				}
				catch (RuntimeException e) {
					// The state token didn't advance, so the next trigger or reconciliation retries this mail.
					log.warn("event=mail_sync_failed account={}", accountId, e);
				}
			}
			// Leaves only when no trigger arrived during the sync; otherwise syncs once more.
			while (!dirty.remove(accountId, false));
		});
	}

}

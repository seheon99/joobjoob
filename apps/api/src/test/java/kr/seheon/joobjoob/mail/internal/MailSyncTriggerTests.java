package kr.seheon.joobjoob.mail.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class MailSyncTriggerTests {

	@Test
	void triggersDuringARunningSyncMergeIntoOneFollowUp() throws Exception {
		List<String> runs = new CopyOnWriteArrayList<>();
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		// One thread stands in for the per-account advisory lock that serializes syncs of one account.
		ExecutorService executor = Executors.newSingleThreadExecutor();
		var trigger = new MailSyncTrigger(account -> {
			runs.add(account);
			started.countDown();
			try {
				release.await();
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}, executor);

		trigger.trigger("b");
		started.await();
		for (int i = 0; i < 5; i++) {
			trigger.trigger("b");
		}
		trigger.trigger("c");
		release.countDown();
		executor.shutdown();
		executor.awaitTermination(5, TimeUnit.SECONDS);

		assertThat(runs).containsExactly("b", "b", "c");
	}

}

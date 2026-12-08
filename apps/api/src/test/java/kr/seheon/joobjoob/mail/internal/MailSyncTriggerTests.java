package kr.seheon.joobjoob.mail.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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

	@Test
	void anAccountNeverHoldsMoreThanOneWorkerWhileTriggersKeepComing() throws Exception {
		List<String> runs = new CopyOnWriteArrayList<>();
		AtomicInteger running = new AtomicInteger();
		AtomicInteger mostAtOnce = new AtomicInteger();
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(4);
		var trigger = new MailSyncTrigger(account -> {
			if (account.equals("b")) {
				mostAtOnce.accumulateAndGet(running.incrementAndGet(), Math::max);
			}
			runs.add(account);
			started.countDown();
			try {
				release.await();
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			if (account.equals("b")) {
				running.decrementAndGet();
			}
		}, executor);

		trigger.trigger("b");
		started.await();
		for (int i = 0; i < 5; i++) {
			trigger.trigger("b");
			Thread.sleep(20);
		}
		trigger.trigger("c");
		Thread.sleep(100);
		release.countDown();
		Thread.sleep(200);
		executor.shutdown();
		executor.awaitTermination(5, TimeUnit.SECONDS);

		assertThat(mostAtOnce).hasValue(1);
		assertThat(runs).filteredOn("b"::equals).hasSize(2);
		assertThat(runs).contains("c");
	}

}

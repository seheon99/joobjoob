package kr.seheon.joobjoob.mail.internal;

import java.util.concurrent.Executors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableAsync
@EnableScheduling
class MailSyncConfiguration {

	/** A small pool, so a reconciliation sweep can't take every database connection. */
	@Bean
	MailSyncTrigger mailSyncTrigger(MailSync sync) {
		return new MailSyncTrigger(sync::sync, Executors.newFixedThreadPool(4, Thread.ofPlatform().daemon().factory()));
	}

	@Bean
	Reconciliation mailReconciliation(MailSync sync, MailSyncTrigger trigger) {
		return new Reconciliation(sync, trigger);
	}

	/** Syncs every account periodically, so mail whose webhook was dropped is only delayed, never lost. */
	record Reconciliation(MailSync sync, MailSyncTrigger trigger) {

		@Scheduled(fixedDelayString = "${joobjoob.mail.reconcile-interval:PT15M}",
				initialDelayString = "${joobjoob.mail.reconcile-interval:PT15M}")
		void run() {
			sync.accounts().forEach(trigger::trigger);
		}

	}

}

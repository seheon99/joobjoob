package kr.seheon.joobjoob.newsletter.internal;

import java.time.Instant;
import java.util.UUID;
import kr.seheon.joobjoob.newsletter.NewsletterSource;
import kr.seheon.joobjoob.newsletter.Newsletters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Marks subscriptions stale when no letter arrived within twice their newsletter's interval, logging one line per
 * subscription that goes stale. Nothing is retried: the user retries a stale subscription by hand.
 */
@Component
public class StaleCheck {

	private static final Logger log = LoggerFactory.getLogger(StaleCheck.class);

	private final Newsletters newsletters;

	private final Subscriptions subscriptions;

	StaleCheck(Newsletters newsletters, Subscriptions subscriptions) {
		this.newsletters = newsletters;
		this.subscriptions = subscriptions;
	}

	@Scheduled(fixedDelayString = "${joobjoob.newsletter.stale-check-interval:PT1H}",
			initialDelayString = "${joobjoob.newsletter.stale-check-interval:PT1H}")
	public void run() {
		Instant now = Instant.now();
		for (NewsletterSource source : newsletters.all()) {
			Instant before = now.minus(source.interval().longestGap().multipliedBy(2));
			for (UUID user : subscriptions.markStale(source.id(), before)) {
				// No user id: logs outlive a withdrawal (docs/adr/0003-withdrawal.md).
				log.warn("event=newsletter_subscription_stale newsletter={} interval={}", source.id(),
						source.interval());
			}
		}
	}

}

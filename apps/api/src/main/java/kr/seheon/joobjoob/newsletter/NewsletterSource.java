package kr.seheon.joobjoob.newsletter;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import kr.seheon.joobjoob.feed.LetterArticle;

/**
 * One catalog newsletter (ADR 0001): everything joobjoob knows about it lives in the one Spring bean implementing
 * this. Adding a newsletter means adding a bean and redeploying.
 */
public interface NewsletterSource {

	/** Stable id stored as {@code newsletter_id}; never change it once letters have arrived. */
	String id();

	String name();

	String description();

	URI signupUrl();

	/** The {@code List-Id} id (between the angle brackets, lowercase) its letters carry, or null; matched first. */
	String listId();

	/** Lowercase sender addresses, matched when no bean claims the mail's {@code List-Id}. */
	Set<String> senders();

	/** Stamped on every article this bean parses; bump it whenever {@link #parse} changes. */
	String parserVersion();

	/** How often letters arrive; twice this is the stale threshold. */
	Interval interval();

	/** Submits the signup form for {@code address}, or returns {@link Signup#MANUAL} when a person must (captcha). */
	Signup subscribe(String address, String displayName);

	/** Whether {@code mail} is a double opt-in confirmation. */
	boolean isConfirmation(MailContent mail);

	/**
	 * Follows the confirmation link in {@code mail}, only to hosts on this bean's own allow-list that also pass the
	 * public-address check. Returns whether the subscription was confirmed.
	 */
	boolean confirm(MailContent mail);

	/** Whether {@code mail} is service mail (confirmation, welcome, notice) rather than a letter. */
	boolean isNotALetter(MailContent mail);

	/** The letter's pieces in letter order, sponsor blocks marked as ads. Empty means the parser failed. */
	List<LetterArticle> parse(MailContent letter);

	enum Interval {

		// TUE_FRI's longest gap is Friday to Tuesday.
		DAILY(Duration.ofDays(1)), TUE_FRI(Duration.ofDays(4)), WEEKLY(Duration.ofDays(7)),
		BIWEEKLY(Duration.ofDays(14)), MONTHLY(Duration.ofDays(31));

		private final Duration longestGap;

		Interval(Duration longestGap) {
			this.longestGap = longestGap;
		}

		/** The longest expected wait between two letters. */
		public Duration longestGap() {
			return longestGap;
		}

	}

	enum Signup {

		SUBMITTED, MANUAL

	}

}

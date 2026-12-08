package kr.seheon.joobjoob.newsletter.internal;

import kr.seheon.joobjoob.mail.MailReceived;
import kr.seheon.joobjoob.mail.Mails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Decides what each received mail becomes. With no catalog newsletters yet, every sender is unknown and its mail goes
 * to the mail list; matching a {@code NewsletterSource} by {@code List-Id}, then {@code From}, belongs here.
 */
@Component
class IncomingMail {

	private static final Logger log = LoggerFactory.getLogger(IncomingMail.class);

	private final Mails mails;

	IncomingMail(Mails mails) {
		this.mails = mails;
	}

	@ApplicationModuleListener
	void on(MailReceived mail) {
		log.info("event=newsletter_unknown_sender sender={} list_id={} account={} message_id={}", mail.from(),
				mail.listId(), mail.jmapAccountId(), mail.messageId());
		mails.showInMailList(mail.mail());
	}

}

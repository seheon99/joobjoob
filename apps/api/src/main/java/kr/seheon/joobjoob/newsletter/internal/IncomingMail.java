package kr.seheon.joobjoob.newsletter.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.seheon.joobjoob.feed.Articles;
import kr.seheon.joobjoob.feed.LetterArticle;
import kr.seheon.joobjoob.mail.MailReceived;
import kr.seheon.joobjoob.mail.Mails;
import kr.seheon.joobjoob.newsletter.MailContent;
import kr.seheon.joobjoob.newsletter.NewsletterSource;
import kr.seheon.joobjoob.newsletter.Newsletters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides what each received mail becomes: a catalog newsletter's letter becomes articles and moves to Processed (or
 * to Failed when its parser finds nothing); anything else goes to the mail list.
 */
@Component
class IncomingMail {

	private static final Logger log = LoggerFactory.getLogger(IncomingMail.class);

	private final Mails mails;

	private final Newsletters newsletters;

	private final Articles articles;

	IncomingMail(Mails mails, Newsletters newsletters, Articles articles) {
		this.mails = mails;
		this.newsletters = newsletters;
		this.articles = articles;
	}

	@ApplicationModuleListener
	void on(MailReceived mail) {
		process(mail, false);
	}

	/**
	 * Runs a recorded mail through the catalog again, by the operator's hand only. Unlike first receipt, it rewrites
	 * the letter's articles that are still Received. Returns false when the mail is gone, e.g. its user withdrew.
	 */
	@Transactional
	boolean reprocess(UUID mail) {
		Optional<MailReceived> received = mails.received(mail);
		received.ifPresent(found -> process(found, true));
		return received.isPresent();
	}

	private void process(MailReceived mail, boolean rewrite) {
		NewsletterSource source = newsletters.sender(mail.listId(), mail.from()).orElse(null);
		if (source == null) {
			log.info("event=newsletter_unknown_sender sender={} list_id={} account={} message_id={}", mail.from(),
					mail.listId(), mail.jmapAccountId(), mail.messageId());
			mails.showInMailList(mail.mail());
			return;
		}
		MailContent content = MailContent.parse(mails.raw(mail.mail()));
		// shortcut: confirmations wait in the mail list until #71 confirms them.
		if (source.isConfirmation(content) || source.isNotALetter(content)) {
			mails.showInMailList(mail.mail());
			return;
		}
		List<LetterArticle> pieces = parse(source, content, mail);
		if (pieces.isEmpty()) {
			log.warn("event=newsletter_parse_failed newsletter={} sender={} message_id={} account={} parser_version={}",
					source.id(), mail.from(), mail.messageId(), mail.jmapAccountId(), source.parserVersion());
			mails.markFailed(mail.mail(), source.id());
			return;
		}
		articles.receiveFromLetter(mail.user(), mail.mail(), mail.receivedAt(), source.name(), source.parserVersion(),
				pieces, rewrite);
		mails.markParsed(mail.mail(), source.id());
	}

	/** A parser that throws is as broken as one that finds nothing: the letter goes to Failed either way. */
	private static List<LetterArticle> parse(NewsletterSource source, MailContent content, MailReceived mail) {
		try {
			return source.parse(content);
		}
		catch (RuntimeException e) {
			log.warn("Parser {} threw on {}", source.parserVersion(), mail.messageId(), e);
			return List.of();
		}
	}

}

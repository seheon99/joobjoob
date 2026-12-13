package kr.seheon.joobjoob.mail;

import java.time.Instant;
import java.util.UUID;

/**
 * Published once per mail newly recorded from a user's Inbox or Junk. Whoever handles it decides what the mail
 * becomes; unless it calls {@link Mails#showInMailList}, the mail stays out of the user's mail list.
 *
 * @param mail the {@code mails} row
 * @param listId the {@code List-Id} header's id (between the angle brackets), or null
 * @param from the sender address, or an empty string when the mail had none
 * @param jmapAccountId the Stalwart account, for moving the mail or downloading it by {@code blobId}
 */
public record MailReceived(UUID mail, UUID user, String messageId, String from, String listId, String subject,
		Instant receivedAt, String jmapAccountId, String jmapEmailId, String blobId) {
}

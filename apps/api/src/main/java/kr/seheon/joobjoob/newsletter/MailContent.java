package kr.seheon.joobjoob.newsletter;

import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A mail decoded from its raw RFC 5322 bytes, as a {@link NewsletterSource} reads it.
 *
 * @param from the sender address, lowercased, or an empty string
 * @param listId the {@code List-Id} header's id (between the angle brackets), lowercased, or null
 * @param html the first {@code text/html} part, or null
 * @param text the first {@code text/plain} part, or null
 * @param unsubscribeUrl the first http(s) link in the {@code List-Unsubscribe} header, or null; never another scheme
 */
public record MailContent(String from, String listId, String subject, String html, String text,
		String unsubscribeUrl) {

	private static final Pattern LIST_ID = Pattern.compile("<([^>]+)>");

	private static final Pattern UNSUBSCRIBE_URL = Pattern.compile("<\\s*(https?://[^>\\s]+)\\s*>",
			Pattern.CASE_INSENSITIVE);

	public static MailContent parse(byte[] raw) {
		try {
			var message = new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(raw));
			Address[] from = message.getFrom();
			String sender = from != null && from.length > 0 && from[0] instanceof InternetAddress address
					? address.getAddress().toLowerCase(Locale.ROOT) : "";
			String listIdHeader = message.getHeader("List-Id", null);
			Matcher listId = LIST_ID.matcher(listIdHeader == null ? "" : listIdHeader);
			String unsubscribeHeader = message.getHeader("List-Unsubscribe", ",");
			Matcher unsubscribe = UNSUBSCRIBE_URL
				.matcher(unsubscribeHeader == null ? "" : MimeUtility.unfold(unsubscribeHeader));
			return new MailContent(sender, listId.find() ? listId.group(1).strip().toLowerCase(Locale.ROOT) : null,
					message.getSubject(), part(message, "text/html"), part(message, "text/plain"),
					unsubscribe.find() ? unsubscribe.group(1) : null);
		}
		catch (MessagingException | IOException e) {
			throw new IllegalArgumentException("Not a readable mail", e);
		}
	}

	private static String part(Part part, String type) throws MessagingException, IOException {
		if (part.isMimeType(type) && !Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition())) {
			return part.getContent().toString();
		}
		if (part.isMimeType("multipart/*") && part.getContent() instanceof Multipart multipart) {
			for (int i = 0; i < multipart.getCount(); i++) {
				String found = part(multipart.getBodyPart(i), type);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

}

package kr.seheon.joobjoob.identity.internal;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Writes the sign-in mail and hands it to the configured SMTP server. Never logs an address, link or code. */
@Component
class SignInMailer {

	private static final Logger log = LoggerFactory.getLogger(SignInMailer.class);

	private final EmailSignInProperties properties;

	SignInMailer(EmailSignInProperties properties) {
		this.properties = properties;
		if (hasText(properties.webOrigin())) {
			URI origin = URI.create(properties.webOrigin());
			boolean local = "localhost".equals(origin.getHost()) || "127.0.0.1".equals(origin.getHost());
			// The link signs its holder in, so it may travel unencrypted only during local development.
			if (!"https".equals(origin.getScheme()) && !("http".equals(origin.getScheme()) && local)) {
				throw new IllegalStateException("The web origin for sign-in links must be https");
			}
		}
	}

	boolean configured() {
		return hasText(properties.smtp().host()) && hasText(properties.from()) && hasText(properties.webOrigin());
	}

	/** Sends the link and the code; false if the server didn't take the mail. */
	boolean send(String address, String linkToken, String code, SignInPurpose purpose) {
		// The token travels in the fragment, which browsers send to no server and no log.
		String link = properties.webOrigin().replaceFirst("/$", "") + "/sign-in/email#token=" + linkToken;
		boolean linking = purpose == SignInPurpose.LINK;
		String action = linking ? "이메일 연결" : "로그인";
		String body = """
				아래 링크를 열면 %s됩니다.
				%s

				다른 기기에서 쓰고 있다면 그 화면에 아래 6자리 코드를 입력해 주세요.

				%s

				링크와 코드는 15분 동안 한 번만 쓸 수 있어요.
				직접 요청하지 않았다면 이 메일은 무시해 주세요.%s
				""".formatted(linking ? "이 주소가 내 줍줍 계정에 연결" : "로그인", link, code,
				linking ? " 링크나 코드를 다른 사람에게 알려주지 마세요." : "");
		try {
			Session session = session();
			MimeMessage message = new MimeMessage(session);
			message.setFrom(new InternetAddress(properties.from(), "줍줍", "UTF-8"));
			message.setRecipient(Message.RecipientType.TO, new InternetAddress(address, true));
			message.setSubject("줍줍 " + action + " 링크", "UTF-8");
			message.setText(body, "UTF-8");
			Transport.send(message);
			return true;
		}
		catch (MessagingException | UnsupportedEncodingException e) {
			// The exception message can quote the recipient, so only its type is logged.
			log.warn("event=sign_in_mail_failed error={}", e.getClass().getSimpleName());
			return false;
		}
	}

	private Session session() {
		EmailSignInProperties.Smtp smtp = properties.smtp();
		boolean tls = smtp.security() == EmailSignInProperties.Security.TLS;
		boolean startTls = smtp.security() == EmailSignInProperties.Security.STARTTLS;
		Properties settings = new Properties();
		String protocol = tls ? "smtps" : "smtp";
		settings.put("mail.transport.protocol", protocol);
		String prefix = "mail." + protocol + ".";
		settings.put(prefix + "host", smtp.host());
		settings.put(prefix + "port", smtp.port());
		settings.put(prefix + "connectiontimeout", 10_000);
		settings.put(prefix + "timeout", 10_000);
		settings.put(prefix + "writetimeout", 10_000);
		settings.put(prefix + "ssl.checkserveridentity", true);
		settings.put(prefix + "starttls.enable", startTls);
		settings.put(prefix + "starttls.required", startTls);
		boolean authenticated = hasText(smtp.username());
		settings.put(prefix + "auth", authenticated);
		if (!authenticated) {
			return Session.getInstance(settings);
		}
		return Session.getInstance(settings, new Authenticator() {
			@Override
			protected PasswordAuthentication getPasswordAuthentication() {
				return new PasswordAuthentication(smtp.username(), smtp.password());
			}
		});
	}

	private static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}

}

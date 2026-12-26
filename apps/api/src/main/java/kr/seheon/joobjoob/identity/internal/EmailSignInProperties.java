package kr.seheon.joobjoob.identity.internal;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * What sign-in mail needs. Everything is optional: without a host, sender and web origin the API runs as usual and
 * only email sign-in is refused.
 *
 * @param from the sender address
 * @param webOrigin the web's origin, where the mailed link points; https, so the iOS app can claim it as a Universal
 * Link
 * @param blockedDomains our own domains; each refuses its subdomains too
 * @param hourlyLimit the most mails sent in an hour to all addresses together
 */
@ConfigurationProperties("joobjoob.identity.email")
record EmailSignInProperties(Smtp smtp, String from, String webOrigin, List<String> blockedDomains, int hourlyLimit) {

	/** @param security {@code starttls} (required, not opportunistic), {@code tls} from the first byte, or {@code none} */
	record Smtp(String host, int port, String username, String password, Security security) {

		// An empty setting must not fall through to an unencrypted connection.
		Smtp {
			security = security == null ? Security.STARTTLS : security;
		}

	}

	enum Security {
		STARTTLS, TLS, NONE
	}

}

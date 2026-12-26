package kr.seheon.joobjoob.identity.internal;

import java.net.IDN;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * The one form an address is stored and compared in, lower case, and which addresses may receive a sign-in link. Only
 * a bare address is accepted, so what a user types can't add recipients or headers to the mail.
 */
@Component
class EmailAddresses {

	// Dots separate, so they can't lead, trail or double.
	private static final Pattern LOCAL = Pattern
		.compile("[a-z0-9!#$%&'*+/=?^_`{|}~-]+(\\.[a-z0-9!#$%&'*+/=?^_`{|}~-]+)*");

	private static final Pattern DOMAIN = Pattern
		.compile("([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");

	private final List<String> blockedDomains;

	EmailAddresses(EmailSignInProperties properties) {
		this.blockedDomains = properties.blockedDomains()
			.stream()
			.map(String::strip)
			.filter(domain -> !domain.isEmpty())
			.map(domain -> domain(domain).orElseThrow(
					() -> new IllegalArgumentException("Not a domain in the blocked list: " + domain)))
			.toList();
	}

	/** The normalized address; empty if {@code typed} isn't one address. */
	Optional<String> normalize(String typed) {
		if (typed == null) {
			return Optional.empty();
		}
		String address = typed.strip().toLowerCase(Locale.ROOT);
		int at = address.lastIndexOf('@');
		if (at < 0 || address.length() > 254 || at > 64 || !LOCAL.matcher(address.substring(0, at)).matches()) {
			return Optional.empty();
		}
		String local = address.substring(0, at);
		return domain(address.substring(at + 1)).map(domain -> local + "@" + domain);
	}

	/** The normalized address a sign-in link may be sent to, or 400. */
	String requireDeliverable(String typed) {
		String address = normalize(typed)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "이메일 주소를 확인해 주세요."));
		String domain = address.substring(address.lastIndexOf('@') + 1);
		if (blockedDomains.stream().anyMatch(blocked -> domain.equals(blocked) || domain.endsWith("." + blocked))) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이 주소로는 로그인 메일을 보낼 수 없어요.");
		}
		return address;
	}

	// ASCII (punycode) form without the root dot, so one domain can't be spelled two ways.
	private static Optional<String> domain(String typed) {
		try {
			String domain = IDN.toASCII(typed).toLowerCase(Locale.ROOT);
			if (domain.endsWith(".")) {
				domain = domain.substring(0, domain.length() - 1);
			}
			return DOMAIN.matcher(domain).matches() ? Optional.of(domain) : Optional.empty();
		}
		catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

}

package kr.seheon.joobjoob.identity.internal;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Turns what a client presents into a live sign-in mail, or refuses it. Doesn't spend it. */
@Component
class EmailProofs {

	private final SignInEmails emails;

	private final EmailAddresses addresses;

	EmailProofs(SignInEmails emails, EmailAddresses addresses) {
		this.emails = emails;
		this.addresses = addresses;
	}

	/** The mail behind a link {@code user} may use, or 410. */
	SignInEmails.Proof link(String linkToken, UUID user) {
		if (linkToken == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "linkToken is required");
		}
		return emails.byLink(linkToken, user).orElseThrow(EmailProofs::deadLink);
	}

	/** The mail behind a link or code, if it was sent for {@code purpose}. A code that doesn't fit is 400. */
	SignInEmails.Proof require(EmailProofRequest request, SignInPurpose purpose, UUID user) {
		if (request.linkToken() != null) {
			SignInEmails.Proof proof = link(request.linkToken(), user);
			if (proof.purpose() != purpose) {
				throw deadLink();
			}
			return proof;
		}
		if (request.email() == null || request.code() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "linkToken, or email and code, is required");
		}
		return addresses.normalize(request.email())
			.flatMap(email -> emails.byCode(email, request.code().strip(), purpose, user))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "코드가 맞지 않거나 만료됐어요."));
	}

	private static ResponseStatusException deadLink() {
		return new ResponseStatusException(HttpStatus.GONE, "로그인 링크가 만료됐거나 이미 사용됐어요. 다시 받아 주세요.");
	}

}

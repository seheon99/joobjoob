package kr.seheon.joobjoob.identity.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import kr.seheon.joobjoob.ErrorResponses;
import kr.seheon.joobjoob.identity.Users;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Sign-in links and their codes, for the web and native apps alike. */
@RestController
class EmailSignInController {

	private final SignInEmails emails;

	private final EmailAddresses addresses;

	private final SignInMailer mailer;

	private final EmailProofs proofs;

	private final Sessions sessions;

	private final Users users;

	EmailSignInController(SignInEmails emails, EmailAddresses addresses, SignInMailer mailer, EmailProofs proofs,
			Sessions sessions, Users users) {
		this.emails = emails;
		this.addresses = addresses;
		this.mailer = mailer;
		this.proofs = proofs;
		this.sessions = sessions;
		this.users = users;
	}

	/**
	 * Mails a sign-in link and code to an address. For a Guest User they sign in; for an Account User they add the
	 * address to that account and work for no one else. The answer is the same whether or not the address has an
	 * account. Another mail to the same address waits 60 seconds; a 429 says how long in {@code Retry-After}.
	 */
	@ErrorResponses({ HttpStatus.TOO_MANY_REQUESTS, HttpStatus.SERVICE_UNAVAILABLE })
	@PostMapping("/v1/sign-in-emails")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void send(@AuthenticationPrincipal UUID user, @RequestBody SignInEmailRequest request) {
		if (!mailer.configured()) {
			throw unavailable();
		}
		String address = addresses.requireDeliverable(request.email());
		SignInPurpose purpose = users.isAccountUser(user) ? SignInPurpose.LINK : SignInPurpose.SIGN_IN;
		SignInEmails.Issued issued = emails.issue(address, purpose, user);
		if (!mailer.send(address, issued.linkToken(), issued.code(), purpose)) {
			emails.forget(issued.id());
			throw unavailable();
		}
	}

	/** Whose link this is and what it will do, without using it, so a client can ask before going ahead. */
	@ErrorResponses({ HttpStatus.GONE })
	@PostMapping("/v1/sign-in-emails/preview")
	SignInLink preview(@AuthenticationPrincipal UUID user, @RequestBody SignInLinkRequest request) {
		SignInEmails.Proof proof = proofs.link(request.linkToken(), user);
		return new SignInLink(proof.email(), proof.purpose());
	}

	/**
	 * Signs in with a mailed link ({@code linkToken}) or its code ({@code email} and {@code code}), from the bearer's
	 * device. Like the other providers, a new address makes a Guest User an Account User with their data, and a known
	 * one switches to its account.
	 */
	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.CONFLICT, HttpStatus.GONE })
	@PostMapping("/v1/sessions/email")
	SessionController.Token signIn(@AuthenticationPrincipal UUID user,
			@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization, @RequestBody EmailProofRequest request) {
		SignInEmails.Proof proof = proofs.require(request, SignInPurpose.SIGN_IN, user);
		// BearerTokenFilter has already authenticated this header, so the prefix is present.
		String token = authorization.substring("Bearer ".length());
		return new SessionController.Token(sessions.signInByEmail(user, token, proof));
	}

	private static ResponseStatusException unavailable() {
		return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
				"지금은 로그인 메일을 보낼 수 없어요. 잠시 후 다시 시도해 주세요.");
	}

	record SignInEmailRequest(String email) {
	}

	record SignInLinkRequest(String linkToken) {
	}

	@Schema(requiredProperties = { "email", "purpose" })
	record SignInLink(String email, SignInPurpose purpose) {
	}

}

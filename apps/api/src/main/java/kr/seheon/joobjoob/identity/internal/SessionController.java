package kr.seheon.joobjoob.identity.internal;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class SessionController {

	private final Sessions sessions;

	private final IdTokenVerifier verifier;

	private final SignInNonces nonces;

	private final Withdrawals withdrawals;

	SessionController(Sessions sessions, IdTokenVerifier verifier, SignInNonces nonces, Withdrawals withdrawals) {
		this.sessions = sessions;
		this.verifier = verifier;
		this.nonces = nonces;
		this.withdrawals = withdrawals;
	}

	@PostMapping("/v1/guest-tokens")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, String> issueGuestToken() {
		return Map.of("token", sessions.openGuest());
	}

	/** The caller, and for an Account User the provider they signed in with and its profile name (Apple gives none). */
	@GetMapping("/v1/me")
	Map<String, Object> me(@AuthenticationPrincipal UUID user) {
		Optional<Sessions.Identity> identity = sessions.identity(user);
		Map<String, Object> me = new LinkedHashMap<>();
		me.put("id", user);
		me.put("linked", sessions.linked(user));
		me.put("provider", identity.map(Sessions.Identity::provider).orElse(null));
		me.put("name", identity.map(Sessions.Identity::name).orElse(null));
		return me;
	}

	/** Withdraws an Account User, or deletes a Guest User's data: the user and everything they own are deleted. */
	@DeleteMapping("/v1/me")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void withdraw(@AuthenticationPrincipal UUID user) {
		withdrawals.withdraw(user);
	}

	/** A nonce to pass to Google or Apple, which copy it into the ID token that {@code /v1/sessions} then accepts. */
	@PostMapping("/v1/sign-in-nonces")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, String> issueSignInNonce(@AuthenticationPrincipal UUID user) {
		return Map.of("nonce", nonces.issue(user));
	}

	@PostMapping("/v1/sessions/{provider}")
	Map<String, String> signIn(@AuthenticationPrincipal UUID user,
			@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization, @PathVariable String provider,
			@RequestBody SignInRequest request) {
		if (request.idToken() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "idToken is required");
		}
		Jwt idToken;
		try {
			idToken = verifier.verify(provider, request.idToken())
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		}
		catch (JwtException e) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid ID token", e);
		}
		if (!nonces.consume(user, idToken.getClaimAsString("nonce"))) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "ID token nonce was not issued to this user");
		}
		return Map.of("token", sessions.signIn(user, bearer(authorization), provider, idToken));
	}

	@PostMapping("/v1/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void logout(@AuthenticationPrincipal UUID user, @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
		sessions.logout(user, bearer(authorization));
	}

	// BearerTokenFilter has already authenticated this header, so the prefix is present.
	private static String bearer(String authorization) {
		return authorization.substring("Bearer ".length());
	}

	record SignInRequest(String idToken) {
	}

}

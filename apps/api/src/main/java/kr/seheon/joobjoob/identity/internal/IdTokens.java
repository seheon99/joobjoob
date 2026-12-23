package kr.seheon.joobjoob.identity.internal;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** A Google or Apple ID token that is genuine and was made for this user's request. */
@Component
class IdTokens {

	private final IdTokenVerifier verifier;

	private final SignInNonces nonces;

	IdTokens(IdTokenVerifier verifier, SignInNonces nonces) {
		this.verifier = verifier;
		this.nonces = nonces;
	}

	/** The verified token, spending its nonce: 400 without one, 404 for an unknown provider, 401 if it doesn't hold. */
	Jwt require(UUID user, String provider, String value) {
		if (value == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "idToken is required");
		}
		Jwt idToken;
		try {
			idToken = verifier.verify(provider, value)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		}
		catch (JwtException e) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid ID token", e);
		}
		if (!nonces.consume(user, idToken.getClaimAsString("nonce"))) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "ID token nonce was not issued to this user");
		}
		return idToken;
	}

}

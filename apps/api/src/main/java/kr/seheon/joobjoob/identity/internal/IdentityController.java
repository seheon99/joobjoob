package kr.seheon.joobjoob.identity.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import kr.seheon.joobjoob.ErrorResponses;
import kr.seheon.joobjoob.identity.Users;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** An Account User's sign-in methods, as 내 정보 shows and changes them. */
@RestController
class IdentityController {

	private static final String GUEST = "로그인한 뒤에 연결할 수 있어요.";

	private final Identities identities;

	private final Users users;

	private final IdTokens idTokens;

	private final EmailProofs proofs;

	IdentityController(Identities identities, Users users, IdTokens idTokens, EmailProofs proofs) {
		this.identities = identities;
		this.users = users;
		this.idTokens = idTokens;
		this.proofs = proofs;
	}

	/** The caller's sign-in methods, oldest first; none for a Guest User. */
	@GetMapping("/v1/identities")
	IdentityList list(@AuthenticationPrincipal UUID user) {
		return new IdentityList(identities.of(user));
	}

	/** Adds a Google or Apple account, proved as in sign-in, to the caller's account. */
	@ErrorResponses({ HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND, HttpStatus.CONFLICT })
	@PostMapping("/v1/identities/social/{provider}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void add(@AuthenticationPrincipal UUID user, @PathVariable String provider,
			@RequestBody SessionController.SignInRequest request) {
		users.requireAccountUser(user, GUEST);
		var idToken = idTokens.require(user, provider, request.idToken());
		identities.add(user, provider, idToken.getSubject(), idToken.getClaimAsString("name"));
	}

	/** Adds the address of a sign-in mail the caller asked for, by its link or code. */
	@ErrorResponses({ HttpStatus.FORBIDDEN, HttpStatus.CONFLICT, HttpStatus.GONE })
	@PostMapping("/v1/identities/email")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void addEmail(@AuthenticationPrincipal UUID user, @RequestBody EmailProofRequest request) {
		users.requireAccountUser(user, GUEST);
		identities.addEmail(user, proofs.require(request, SignInPurpose.LINK, user));
	}

	/** Removes a sign-in method. The last one stays, so the account can still be reached. */
	@ErrorResponses({ HttpStatus.NOT_FOUND, HttpStatus.CONFLICT })
	@DeleteMapping("/v1/identities/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void remove(@AuthenticationPrincipal UUID user, @PathVariable UUID id) {
		identities.remove(user, id);
	}

	@Schema(requiredProperties = { "identities" })
	record IdentityList(List<Identities.Identity> identities) {
	}

}

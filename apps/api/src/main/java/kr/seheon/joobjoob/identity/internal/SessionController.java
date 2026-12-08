package kr.seheon.joobjoob.identity.internal;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SessionController {

	private final Sessions sessions;

	SessionController(Sessions sessions) {
		this.sessions = sessions;
	}

	@PostMapping("/v1/guest-tokens")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, String> issueGuestToken() {
		return Map.of("token", sessions.openGuest());
	}

	@GetMapping("/v1/me")
	Map<String, UUID> me(@AuthenticationPrincipal UUID user) {
		return Map.of("id", user);
	}

}

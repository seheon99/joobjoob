package kr.seheon.joobjoob.feed.internal;

import java.time.Instant;
import java.util.UUID;
import kr.seheon.joobjoob.ErrorResponses;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ArticleStateController {

	/** An absolute target state; Undo is a write back to {@code RECEIVED}. */
	record StateWrite(ArticleStates.State state) {
	}

	private final ArticleStates states;

	ArticleStateController(ArticleStates states) {
		this.states = states;
	}

	/**
	 * Sets the caller's article to the given state. The server stamps the arrival time, so the latest arrival wins.
	 * An article that isn't the caller's is 404, the same as one that doesn't exist.
	 */
	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.NOT_FOUND })
	@PutMapping("/v1/articles/{id}/state")
	ArticleStates.Stored write(@AuthenticationPrincipal UUID user, @PathVariable UUID id,
			@RequestBody StateWrite request) {
		Instant arrivedAt = Instant.now();
		if (request.state() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "state is required");
		}
		return states.write(user, id, request.state(), arrivedAt)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

}

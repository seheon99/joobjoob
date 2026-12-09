package kr.seheon.joobjoob.newsletter.internal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The operator's only way to reprocess letters, reachable inside the Docker network alone: they pick the mail ids with
 * SQL (e.g. every failed letter of one newsletter) and post them here.
 */
@RestController
class ReprocessController {

	private final IncomingMail incoming;

	ReprocessController(IncomingMail incoming) {
		this.incoming = incoming;
	}

	/** Each mail is reprocessed in its own transaction; the response lists the ids that no longer exist. */
	@PostMapping("/internal/reprocess")
	ResponseEntity<Map<String, List<UUID>>> reprocess(
			@RequestHeader(name = "X-Forwarded-For", required = false) String forwardedFor,
			@RequestBody Request request) {
		// Traefik adds X-Forwarded-For to every request it routes, so a request carrying it came from outside.
		if (forwardedFor != null) {
			return ResponseEntity.notFound().build();
		}
		List<UUID> missing = request.mails().stream().filter(mail -> !incoming.reprocess(mail)).toList();
		return ResponseEntity.ok(Map.of("missing", missing));
	}

	record Request(List<UUID> mails) {
	}

}

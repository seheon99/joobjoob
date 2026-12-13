package kr.seheon.joobjoob.mail.internal;

import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Stalwart calls this by Docker service name when mail is ingested into an Inbox or Junk. */
@RestController
class StalwartWebhookController {

	private static final Set<String> INGEST = Set.of("message-ingest.ham", "message-ingest.spam");

	private static final String JMAP_ID_ALPHABET = "abcdefghijklmnopqrstuvwxyz792013";

	private final MailSync sync;

	private final MailSyncTrigger trigger;

	StalwartWebhookController(MailSync sync, MailSyncTrigger trigger) {
		this.sync = sync;
		this.trigger = trigger;
	}

	/**
	 * Only triggers a sync of each account named in the events; the sync itself decides what is new. Traefik adds
	 * {@code X-Forwarded-For} to every request it routes, so a request carrying it came through the public route.
	 */
	@PostMapping("/internal/stalwart/events")
	ResponseEntity<Void> events(@RequestHeader(name = "X-Forwarded-For", required = false) String forwardedFor,
			@RequestBody JsonNode body) {
		if (forwardedFor != null) {
			return ResponseEntity.notFound().build();
		}
		for (JsonNode event : body.path("events")) {
			JsonNode accountId = event.at("/data/accountId");
			if (INGEST.contains(event.path("type").asString("")) && accountId.canConvertToLong()) {
				String jmapId = jmapId(accountId.asLong());
				if (sync.isActive(jmapId)) {
					trigger.trigger(jmapId);
				}
			}
		}
		return ResponseEntity.noContent().build();
	}

	/** Webhook events carry the numeric account id; JMAP names it in Stalwart's base32 form. */
	static String jmapId(long n) {
		if (n == 0) {
			return "a";
		}
		StringBuilder id = new StringBuilder();
		for (; n != 0; n >>>= 5) {
			id.append(JMAP_ID_ALPHABET.charAt((int) (n & 31)));
		}
		return id.reverse().toString();
	}

}

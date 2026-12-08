package kr.seheon.joobjoob.mail.internal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * The Stalwart mail server, reached over JMAP as the admin that its {@code STALWART_RECOVERY_ADMIN} pins. Properties
 * are optional so the app starts without Stalwart; mail calls then fail.
 */
@Component
@EnableConfigurationProperties(Stalwart.Properties.class)
public class Stalwart {

	private static final Logger log = LoggerFactory.getLogger(Stalwart.class);

	private static final List<String> USING = List.of("urn:ietf:params:jmap:core", "urn:ietf:params:jmap:mail",
			"urn:stalwart:jmap");

	private static final int PAGE = 256;

	private static final Pattern LIST_ID = Pattern.compile("<([^>]+)>");

	private final Properties properties;

	private final RestClient client;

	Stalwart(Properties properties) {
		this.properties = properties;
		this.client = RestClient.builder().baseUrl(properties.url() == null ? "http://stalwart.invalid" : properties.url())
			.defaultHeaders(headers -> {
				if (properties.admin() != null && properties.admin().contains(":")) {
					String[] admin = properties.admin().split(":", 2);
					headers.setBasicAuth(admin[0], admin[1]);
				}
			})
			.build();
	}

	public String domain() {
		return properties.domain();
	}

	/** Once the app is up, creates the mail domain and the ingest webhook in Stalwart when they're missing. */
	@EventListener(ApplicationReadyEvent.class)
	void setUp() {
		if (properties.url() == null || properties.url().isBlank()) {
			return;
		}
		try {
			ensureDomain();
			if (properties.webhookUrl() != null && !properties.webhookUrl().isBlank()) {
				ensureWebhook(properties.webhookUrl());
			}
		}
		catch (RuntimeException e) {
			// The periodic reconcile still syncs mail; the next start retries the setup.
			log.error("event=stalwart_setup_failed", e);
		}
	}

	void ensureDomain() {
		JsonNode ids = call(List.of(List.of("x:Domain/query", Map.of("filter", Map.of("name", properties.domain())), "0")))
			.at("/0/1/ids");
		if (!ids.isEmpty()) {
			return;
		}
		JsonNode result = call(List.of(List.of("x:Domain/set",
				Map.of("create", Map.of("d", Map.of("name", properties.domain()))), "0")))
			.path(0)
			.path(1);
		if (result.at("/created/d/id").isMissingNode()) {
			throw new IllegalStateException("Stalwart did not create the domain: " + result);
		}
		log.info("event=stalwart_domain_created domain={}", properties.domain());
	}

	/** Makes Stalwart post every mail ingested into an Inbox or Junk to {@code url}, unless it already does. */
	public void ensureWebhook(String url) {
		JsonNode hooks = call(List.of(List.of("x:WebHook/query", Map.of(), "0"),
				List.of("x:WebHook/get",
						Map.of("#ids", Map.of("resultOf", "0", "name", "x:WebHook/query", "path", "/ids"), "properties",
								List.of("url")),
						"1")))
			.at("/1/1/list");
		for (JsonNode hook : hooks) {
			if (url.equals(hook.path("url").asString())) {
				return;
			}
		}
		JsonNode result = call(List.of(
				List.of("x:WebHook/set", Map.of("create", Map.of("w", Map.of("url", url, "events",
						Map.of("message-ingest.ham", true, "message-ingest.spam", true), "eventsPolicy", "include",
						"httpAuth", Map.of("@type", "Unauthenticated"), "httpHeaders", Map.of(), "signatureKey",
						Map.of("@type", "None")))), "0"),
				// A new webhook never fires until the settings are reloaded.
				List.of("x:Action/set", Map.of("create", Map.of("a", Map.of("@type", "ReloadSettings"))), "1")))
			.path(0)
			.path(1);
		if (result.at("/created/w/id").isMissingNode()) {
			throw new IllegalStateException("Stalwart did not create the webhook: " + result);
		}
		log.info("event=stalwart_webhook_created url={}", url);
	}

	/**
	 * Creates the account for {@code handle} and returns its JMAP accountId, or empty when Stalwart already holds that
	 * name. An existing account is never adopted: it may belong to a withdrawn user whose mail it still keeps.
	 */
	Optional<String> createAccount(String handle) {
		// Stalwart rejects a back-reference for domainId, so the domain is looked up in its own request.
		JsonNode domainId = call(
				List.of(List.of("x:Domain/query", Map.of("filter", Map.of("name", properties.domain())), "0")))
			.at("/0/1/ids/0");
		if (domainId.isMissingNode()) {
			throw new IllegalStateException("Stalwart has no domain " + properties.domain());
		}
		JsonNode result = call(List.of(List.of("x:Account/set",
				Map.of("create", Map.of("u", Map.of("@type", "User", "name", handle, "domainId", domainId.asString()))),
				"0")))
			.path(0)
			.path(1);
		JsonNode id = result.at("/created/u/id");
		if (!id.isMissingNode()) {
			return Optional.of(id.asString());
		}
		if ("primaryKeyViolation".equals(result.at("/notCreated/u/type").asString())) {
			return Optional.empty();
		}
		throw new IllegalStateException("Stalwart did not create the account: " + result);
	}

	/** Which of {@code handles} Stalwart already holds an account for. */
	Set<String> taken(List<String> handles) {
		List<Object> calls = new ArrayList<>();
		for (int i = 0; i < handles.size(); i++) {
			calls.add(List.of("x:Account/query", Map.of("filter", Map.of("name", handles.get(i))), String.valueOf(i)));
		}
		JsonNode responses = call(calls);
		Set<String> taken = new HashSet<>();
		for (int i = 0; i < handles.size(); i++) {
			JsonNode response = responses.path(i);
			if (!"x:Account/query".equals(response.path(0).asString())) {
				throw new IllegalStateException("Stalwart could not look up accounts: " + response);
			}
			if (!response.at("/1/ids").isEmpty()) {
				taken.add(handles.get(i));
			}
		}
		return taken;
	}

	/** The ids of the account's Inbox and Junk mailboxes, found by role. */
	Set<String> inboxAndJunk(String accountId) {
		JsonNode response = call(List.of(List.of("Mailbox/get",
				Map.of("accountId", accountId, "properties", List.of("id", "role")), "0")))
			.path(0);
		requireResponse(response, "Mailbox/get");
		Set<String> ids = new HashSet<>();
		for (JsonNode mailbox : response.path(1).path("list")) {
			String role = mailbox.path("role").asString("");
			if (role.equals("inbox") || role.equals("junk")) {
				ids.add(mailbox.path("id").asString());
			}
		}
		return ids;
	}

	/**
	 * Mail created or changed since {@code sinceState}, or empty when Stalwart answers cannotCalculateChanges (an
	 * expired or unknown state), in which case the caller resyncs fully. Any other error throws.
	 */
	Optional<Changes> changes(String accountId, String sinceState) {
		JsonNode responses = call(List.of(
				List.of("Email/changes", Map.of("accountId", accountId, "sinceState", sinceState, "maxChanges", PAGE),
						"0"),
				List.of("Email/get", emailGet(accountId, "0", "Email/changes", "/created"), "1"),
				List.of("Email/get", emailGet(accountId, "0", "Email/changes", "/updated"), "2")));
		JsonNode result = responses.path(0);
		if ("error".equals(result.path(0).asString())
				&& "cannotCalculateChanges".equals(result.path(1).path("type").asString(""))) {
			return Optional.empty();
		}
		// Any other error fails the sync, so the state stays put and the next trigger or reconciliation retries.
		requireResponse(result, "Email/changes");
		requireResponse(responses.path(1), "Email/get");
		requireResponse(responses.path(2), "Email/get");
		List<Email> emails = new ArrayList<>(emails(responses.path(1)));
		emails.addAll(emails(responses.path(2)));
		return Optional.of(new Changes(result.path(1).path("newState").asString(), emails,
				result.path(1).path("hasMoreChanges").asBoolean()));
	}

	/** Every mail now in {@code mailboxIds}, and the state to continue from with {@link #changes}. */
	Changes everything(String accountId, Set<String> mailboxIds) {
		// The state is read first, so mail arriving during the resync shows up again in the next changes.
		JsonNode state = call(List.of(List.of("Email/get", Map.of("accountId", accountId, "ids", List.of()), "0")))
			.path(0);
		requireResponse(state, "Email/get");
		Map<String, Object> filter = Map.of("operator", "OR", "conditions",
				mailboxIds.stream().map(id -> Map.of("inMailbox", id)).toList());
		// Paging by position skips mail when the result changes between pages, so a changed queryState restarts it.
		for (int attempt = 0; attempt < 3; attempt++) {
			List<Email> emails = new ArrayList<>();
			String queryState = null;
			for (int position = 0;; position += PAGE) {
				JsonNode responses = call(List.of(
						List.of("Email/query",
								Map.of("accountId", accountId, "filter", filter, "position", position, "limit", PAGE),
								"0"),
						List.of("Email/get", emailGet(accountId, "0", "Email/query", "/ids"), "1")));
				requireResponse(responses.path(0), "Email/query");
				requireResponse(responses.path(1), "Email/get");
				String pageState = responses.at("/0/1/queryState").asString();
				if (queryState != null && !queryState.equals(pageState)) {
					emails = null;
					break;
				}
				queryState = pageState;
				emails.addAll(emails(responses.path(1)));
				if (responses.at("/0/1/ids").size() < PAGE) {
					break;
				}
			}
			if (emails != null) {
				return new Changes(state.path(1).path("state").asString(), emails, false);
			}
		}
		throw new IllegalStateException("Stalwart's mail of " + accountId + " kept changing during a full resync");
	}

	/** The mail's first HTML and plain-text bodies, each null when absent; empty when Stalwart no longer has it. */
	Optional<Body> body(String accountId, String emailId) {
		JsonNode response = call(List.of(List.of("Email/get",
				Map.of("accountId", accountId, "ids", List.of(emailId), "properties",
						List.of("htmlBody", "textBody", "bodyValues"), "fetchHTMLBodyValues", true,
						"fetchTextBodyValues", true),
				"0")))
			.path(0);
		requireResponse(response, "Email/get");
		JsonNode email = response.at("/1/list/0");
		if (email.isMissingNode()) {
			return Optional.empty();
		}
		return Optional.of(new Body(bodyValue(email, "htmlBody", "text/html"), bodyValue(email, "textBody", "text/plain")));
	}

	/** The value of the first part of {@code type} in the body list {@code property}; JMAP lists fallbacks there too. */
	private static String bodyValue(JsonNode email, String property, String type) {
		for (JsonNode part : email.path(property)) {
			if (type.equals(part.path("type").asString(""))) {
				return email.path("bodyValues").path(part.path("partId").asString()).path("value").asString(null);
			}
		}
		return null;
	}

	record Body(String html, String text) {
	}

	/** The mail's raw RFC 5322 bytes. */
	public byte[] download(String accountId, String blobId) {
		return client.get().uri("/jmap/download/{account}/{blob}/m.eml", accountId, blobId).retrieve().body(byte[].class);
	}

	/** Moves the mail out of Inbox or Junk into the top-level mailbox {@code name}, creating it if needed. */
	public void moveTo(String accountId, String emailId, String name) {
		JsonNode created = call(List.of(List.of("Mailbox/set",
				Map.of("accountId", accountId, "create", Map.of("m", Map.of("name", name))), "0")))
			.path(0);
		requireResponse(created, "Mailbox/set");
		JsonNode mailbox = created.at("/1/created/m/id");
		if (mailbox.isMissingNode()) {
			mailbox = created.at("/1/notCreated/m/existingId");
		}
		if (mailbox.isMissingNode()) {
			throw new IllegalStateException("Stalwart has no mailbox " + name + ": " + created);
		}
		JsonNode moved = call(List.of(List.of("Email/set", Map.of("accountId", accountId, "update",
				Map.of(emailId, Map.of("mailboxIds", Map.of(mailbox.asString(), true)))), "0")))
			.path(0);
		requireResponse(moved, "Email/set");
		if (moved.at("/1/updated").path(emailId).isMissingNode()) {
			throw new IllegalStateException("Stalwart did not move " + emailId + ": " + moved);
		}
	}

	private static Map<String, Object> emailGet(String accountId, String resultOf, String name, String path) {
		return Map.of("accountId", accountId, "#ids", Map.of("resultOf", resultOf, "name", name, "path", path),
				"properties", List.of("id", "blobId", "mailboxIds", "messageId", "from", "subject", "receivedAt",
						"header:List-Id:asText"));
	}

	private static List<Email> emails(JsonNode response) {
		List<Email> emails = new ArrayList<>();
		for (JsonNode email : response.path(1).path("list")) {
			Matcher listId = LIST_ID.matcher(email.path("header:List-Id:asText").asString(""));
			emails.add(new Email(email.path("id").asString(), email.path("blobId").asString(),
					email.path("mailboxIds").propertyNames(),
					email.at("/messageId/0").isString() ? email.at("/messageId/0").asString() : null,
					email.at("/from/0/email").asString(""), email.path("subject").asString(null),
					Instant.parse(email.path("receivedAt").asString()),
					listId.find() ? listId.group(1).strip().toLowerCase(Locale.ROOT) : null));
		}
		return emails;
	}

	private static void requireResponse(JsonNode response, String method) {
		if (!method.equals(response.path(0).asString())) {
			throw new IllegalStateException("Stalwart " + method + " failed: " + response);
		}
	}

	record Email(String id, String blobId, Collection<String> mailboxIds, String messageId, String from,
			String subject, Instant receivedAt, String listId) {
	}

	record Changes(String newState, List<Email> emails, boolean hasMore) {
	}

	private JsonNode call(List<?> methodCalls) {
		return client.post()
			.uri("/jmap/")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("using", USING, "methodCalls", methodCalls))
			.retrieve()
			.body(JsonNode.class)
			.path("methodResponses");
	}

	@ConfigurationProperties("joobjoob.mail.stalwart")
	record Properties(String url, String admin, String domain, String webhookUrl) {
	}

}

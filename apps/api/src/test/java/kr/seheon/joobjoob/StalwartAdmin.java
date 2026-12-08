package kr.seheon.joobjoob;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;

/** Talks to the test Stalwart as its recovery admin, the way an operator would. */
public class StalwartAdmin {

	static final int SMTP_PORT = 25;

	static final int HTTP_PORT = 8080;

	static final String RECOVERY_ADMIN = "admin:test-admin-password";

	private final GenericContainer<?> container;

	private final String domain;

	private final RestClient client;

	private String apiKey;

	StalwartAdmin(GenericContainer<?> container, String domain) {
		this.container = container;
		this.domain = domain;
		String[] admin = RECOVERY_ADMIN.split(":");
		this.client = RestClient.builder()
			.baseUrl(baseUrl())
			.defaultHeaders(headers -> headers.setBasicAuth(admin[0], admin[1]))
			.build();
	}

	public String baseUrl() {
		return "http://" + container.getHost() + ":" + container.getMappedPort(HTTP_PORT);
	}

	public String smtpHost() {
		return container.getHost();
	}

	public int smtpPort() {
		return container.getMappedPort(SMTP_PORT);
	}

	/**
	 * Sends JMAP method calls (a JSON array of invocations) with the core, mail and Stalwart management capabilities
	 * and returns the {@code methodResponses} array.
	 */
	public JsonNode jmap(String methodCalls) {
		String body = """
				{"using":["urn:ietf:params:jmap:core","urn:ietf:params:jmap:mail","urn:stalwart:jmap"],
				 "methodCalls":%s}""".formatted(methodCalls);
		JsonNode response = client.post()
			.uri("/jmap/")
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.retrieve()
			.body(JsonNode.class);
		return response.get("methodResponses");
	}

	/** The account Stalwart holds under {@code name}, or a missing node. */
	public JsonNode account(String name) {
		JsonNode ids = jmap("[[\"x:Account/query\",{\"filter\":{\"name\":\"%s\"}},\"0\"]]".formatted(name))
			.at("/0/1/ids");
		if (ids.isEmpty()) {
			return ids.path(0);
		}
		return jmap("[[\"x:Account/get\",{\"ids\":[\"%s\"]},\"0\"]]".formatted(ids.get(0).asString()))
			.at("/0/1/list/0");
	}

	/** Creates the domain, a service account with the Admin role and its API key once, and returns the key. */
	public synchronized String apiKey() {
		if (apiKey == null) {
			String domainId = created(jmap("[[\"x:Domain/set\",{\"create\":{\"d\":{\"name\":\"%s\"}}},\"0\"]]"
				.formatted(domain)), "d");
			String serviceId = created(jmap("""
					[["x:Account/set",{"create":{"s":{"@type":"User","name":"joobjoob-api","domainId":"%s",
					  "roles":{"@type":"Admin"}}}},"0"]]""".formatted(domainId)), "s");
			// The recovery admin can't own an API key, so it creates one for the service account it impersonates.
			apiKey = jmap("""
					[["x:ApiKey/set",{"accountId":"%s","create":{"k":{"description":"joobjoob api",
					  "permissions":{"@type":"Inherit"},"allowedIps":{}}}},"0"]]""".formatted(serviceId))
				.at("/0/1/created/k/secret")
				.asString();
		}
		return apiKey;
	}

	private static String created(JsonNode responses, String key) {
		JsonNode id = responses.at("/0/1/created/" + key + "/id");
		if (id.isMissingNode()) {
			throw new IllegalStateException("Stalwart did not create " + key + ": " + responses);
		}
		return id.asString();
	}

}

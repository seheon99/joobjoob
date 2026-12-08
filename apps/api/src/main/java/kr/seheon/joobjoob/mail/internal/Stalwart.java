package kr.seheon.joobjoob.mail.internal;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * The Stalwart mail server, reached over JMAP with the service account's API key. Properties are optional so the app
 * starts without Stalwart; mail calls then fail.
 */
@Component
@EnableConfigurationProperties(Stalwart.Properties.class)
class Stalwart {

	private static final List<String> USING = List.of("urn:ietf:params:jmap:core", "urn:ietf:params:jmap:mail",
			"urn:stalwart:jmap");

	private final Properties properties;

	private final RestClient client;

	Stalwart(Properties properties) {
		this.properties = properties;
		this.client = RestClient.builder().baseUrl(properties.url() == null ? "http://stalwart.invalid" : properties.url())
			.defaultHeaders(headers -> headers.setBearerAuth(properties.apiKey() == null ? "" : properties.apiKey()))
			.build();
	}

	String domain() {
		return properties.domain();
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
	record Properties(String url, String apiKey, String domain) {
	}

}

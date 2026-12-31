package kr.seheon.joobjoob;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * The committed {@code openapi.yaml} is the contract native clients generate from, so it must match the controllers.
 * Run with {@code -Popenapi.update} to rewrite it after changing the API.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OpenApiContractTests {

	static final Set<String> HTTP_METHODS = Set.of("get", "put", "post", "delete", "patch", "head", "options", "trace");

	static final Path CONTRACT = Path.of(System.getProperty("joobjoob.openapi.contract", "openapi.yaml"));

	@LocalServerPort
	int port;

	@Test
	void theCommittedContractMatchesTheControllers() throws Exception {
		String served = RestClient.create("http://localhost:" + port).get().uri("/v3/api-docs.yaml")
			.retrieve().body(String.class);
		if (Boolean.getBoolean("openapi.update")) {
			Files.writeString(CONTRACT, served);
		}

		assertThat(CONTRACT).as("openapi.yaml is out of date: rerun this test with -Popenapi.update")
			.exists()
			.hasContent(served);
	}

	@Test
	void theApiServesTheV1SpecificationAsJsonWithoutAToken() {
		ResponseEntity<String> json = RestClient.create("http://localhost:" + port).get().uri("/v1/openapi.json")
			.retrieve().toEntity(String.class);

		assertThat(json.getStatusCode().value()).isEqualTo(200);
		assertThat(json.getHeaders().getContentType()).isNotNull()
			.satisfies(type -> assertThat(type.isCompatibleWith(MediaType.APPLICATION_JSON)).isTrue());
		assertThat(new JsonMapper().readTree(json.getBody()))
			.as("the JSON endpoint serves the same v1 specification as the committed contract")
			.isEqualTo(new YAMLMapper().readTree(CONTRACT.toFile()));
	}

	@Test
	void theYamlEndpointStaysPublic() {
		assertThat(status("/v3/api-docs.yaml")).isEqualTo(200);
	}

	@Test
	void theOldJsonPathIsGone() {
		assertThat(status("/v3/api-docs")).isEqualTo(404);
	}

	@Test
	void thereIsNoSwaggerUi() {
		assertThat(status("/swagger-ui/index.html")).isEqualTo(404);
		assertThat(status("/swagger-ui.html")).isEqualTo(404);
	}

	@Test
	void everyOperationHasItsOwnId() throws Exception {
		List<String> ids = Files.readAllLines(CONTRACT).stream()
			.map(String::strip)
			.filter(line -> line.startsWith("operationId: "))
			.toList();

		assertThat(ids).isNotEmpty().doesNotHaveDuplicates();
	}

	@Test
	void bearerTokensComeFromTheSecuritySchemeNotAHeaderParameter() throws Exception {
		assertThat(Files.readString(CONTRACT)).doesNotContainIgnoringCase("name: authorization");
	}

	@Test
	void everyResponseNamesItsFields() {
		JsonNode contract = contract();
		List<String> untyped = new ArrayList<>();
		contract.path("paths").properties().forEach(path -> path.getValue().properties().forEach(operation ->
				operation.getValue().path("responses").properties().forEach(response ->
						response.getValue().path("content").forEach(media -> {
							if (isUntypedMap(contract, media.path("schema"))) {
								untyped.add(operation.getKey().toUpperCase() + " " + path.getKey() + " " + response.getKey());
							}
						}))));

		assertThat(untyped).as("responses published as free-form maps").isEmpty();
	}

	@Test
	void everyBearerOperationDocumentsUnauthorized() {
		List<String> missing = new ArrayList<>();
		contract().path("paths").properties().forEach(path -> path.getValue().properties().stream()
			.filter(operation -> HTTP_METHODS.contains(operation.getKey()))
			.forEach(operation -> {
				JsonNode security = operation.getValue().path("security");
				boolean isPublic = security.isArray() && security.isEmpty();
				if (!isPublic && !operation.getValue().path("responses").has("401")) {
					missing.add(operation.getKey().toUpperCase() + " " + path.getKey());
				}
			}));

		assertThat(missing).isEmpty();
	}

	@Test
	void handlersDocumentTheirOwnErrorsAsProblemDetails() {
		JsonNode paths = contract().path("paths");
		JsonNode signIn = paths.path("/v1/sessions/{provider}").path("post").path("responses");

		assertThat(signIn.propertyNames()).contains("400", "401", "404", "409");
		assertThat(signIn.path("404").path("content").has("application/problem+json")).isTrue();
		assertThat(signIn.path("401").has("content"))
			.as("the security filter's 401 has no body, so no 401 may promise one")
			.isFalse();
		assertThat(paths.path("/v1/mail/{id}").path("get").path("responses").propertyNames()).contains("404");
		assertThat(paths.path("/v1/rss-subscriptions").path("post").path("responses").propertyNames())
			.contains("400", "409", "502");
	}

	@Test
	void theRssSubscribeRequestNamesItsFields() {
		JsonNode contract = contract();
		JsonNode body = contract.path("paths").path("/v1/rss-subscriptions").path("post").path("requestBody")
			.path("content").path("application/json").path("schema");

		assertThat(isUntypedMap(contract, body)).isFalse();
		assertThat(resolve(contract, body).path("properties").propertyNames()).contains("url", "importCount");
	}

	@Test
	void theSubscriptionListNamesEachItemByKind() {
		JsonNode items = contract().path("components").path("schemas").path("SubscriptionList").path("properties")
			.path("subscriptions").path("items");

		assertThat(items.path("discriminator").path("propertyName").asString("")).isEqualTo("kind");
		assertThat(items.path("discriminator").path("mapping").path("NEWSLETTER").asString(""))
			.isEqualTo("#/components/schemas/NewsletterSubscriptionEntry");
		assertThat(items.path("discriminator").path("mapping").path("REQUEST").asString(""))
			.isEqualTo("#/components/schemas/NewsletterRequestEntry");
	}

	@Test
	void responsesRequireTheFieldsTheyAlwaysCarry() {
		assertThat(required("FeedArticle")).contains("id", "title", "url", "ad", "source")
			.doesNotContain("summary", "imageUrl", "publishedAt");
		assertThat(required("LibraryArticle")).contains("id", "title", "url", "ad", "source", "decidedAt");
		assertThat(required("Me")).contains("id", "linked").doesNotContain("provider", "name");
		assertThat(contract().at("/components/schemas/Me/properties/id/type").asText()).isEqualTo("integer");
		assertThat(contract().at("/components/schemas/Me/properties/id/format").asText()).isEqualTo("int64");
		assertThat(required("Entry")).contains("id", "name", "description", "signupUrl").doesNotContain("state");
		assertThat(required("SubscribedFeed")).contains("id", "url", "title");
		assertThat(required("NewsletterSubscriptionEntry")).contains("newsletterId", "name", "state", "actions");
		assertThat(required("NewsletterRequestEntry")).contains("id", "nameOrUrl", "status");
		assertThat(required("Address")).contains("address", "handle").doesNotContain("displayName");
		assertThat(required("Suggestion")).contains("displayName", "address");
		assertThat(contract().at("/components/schemas/Address/properties/addressNumber").isMissingNode()).isTrue();
	}

	@Test
	void theContractCoversOnlyThePublicApi() throws Exception {
		String contract = Files.readString(CONTRACT);

		assertThat(contract).contains("/v1/feed", "/v1/library", "/v1/sessions/{provider}", "bearer");
		assertThat(contract).doesNotContain("/internal/", "/v1/notifications/apple", "/actuator");
	}

	private int status(String path) {
		return RestClient.create("http://localhost:" + port).get().uri(path)
			.exchange((request, response) -> response.getStatusCode().value());
	}

	private static JsonNode contract() {
		return new YAMLMapper().readTree(CONTRACT.toFile());
	}

	/** Every property a schema requires, including those of the schemas it composes. */
	private static List<String> required(String name) {
		JsonNode schema = contract().path("components").path("schemas").path(name);
		List<String> required = new ArrayList<>();
		schema.path("required").forEach(property -> required.add(property.asString()));
		schema.path("allOf").forEach(part -> part.path("required")
			.forEach(property -> required.add(property.asString())));
		return required;
	}

	private static JsonNode resolve(JsonNode contract, JsonNode schema) {
		String ref = schema.path("$ref").asString("");
		return ref.isEmpty() ? schema
				: contract.path("components").path("schemas").path(ref.substring(ref.lastIndexOf('/') + 1));
	}

	/** An object with no named properties, which generated clients can only decode as a dictionary. */
	private static boolean isUntypedMap(JsonNode contract, JsonNode schema) {
		JsonNode resolved = resolve(contract, schema);
		return resolved.has("additionalProperties") && !resolved.has("properties");
	}

}

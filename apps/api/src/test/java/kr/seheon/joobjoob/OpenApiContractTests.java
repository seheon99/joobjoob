package kr.seheon.joobjoob;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;

/**
 * The committed {@code openapi.yaml} is the contract native clients generate from, so it must match the controllers.
 * Run with {@code -Popenapi.update} to rewrite it after changing the API.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OpenApiContractTests {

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
	void anyoneCanFetchTheSpecificationWithoutAToken() {
		RestClient api = RestClient.create("http://localhost:" + port);

		assertThat(api.get().uri("/v3/api-docs").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(200);
		assertThat(api.get().uri("/v3/api-docs.yaml").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(200);
	}

	@Test
	void thereIsNoSwaggerUi() {
		int status = RestClient.create("http://localhost:" + port).get().uri("/swagger-ui/index.html")
			.exchange((request, response) -> response.getStatusCode().value());

		assertThat(status).isEqualTo(404);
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
	void theContractCoversOnlyThePublicApi() throws Exception {
		String contract = Files.readString(CONTRACT);

		assertThat(contract).contains("/v1/feed", "/v1/library", "/v1/sessions/{provider}", "bearer");
		assertThat(contract).doesNotContain("/internal/", "/v1/notifications/apple", "/actuator");
	}

}

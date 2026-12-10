package kr.seheon.joobjoob.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** The web is served from another origin than the API, so browsers need CORS to call {@code /v1}. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "joobjoob.cors.allowed-origins=https://web.example")
class CorsTests {

	static final HttpClient HTTP = HttpClient.newHttpClient();

	@LocalServerPort
	int port;

	@Test
	void theWebOriginMayCallTheApiWithABearerToken() throws Exception {
		HttpResponse<String> preflight = preflight("https://web.example", "PUT", "authorization,content-type");

		assertThat(preflight.statusCode()).isEqualTo(200);
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).hasValue("https://web.example");
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Methods").orElse("")).contains("PUT");
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Headers").orElse("").toLowerCase())
			.contains("authorization")
			.contains("content-type");
		// Bearer tokens only: the API never asks browsers to send cookies across origins.
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
	}

	@Test
	void responsesToTheWebOriginCarryTheAllowOriginHeader() throws Exception {
		HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(uri("/v1/guest-tokens"))
			.header("Origin", "https://web.example")
			.POST(HttpRequest.BodyPublishers.noBody())
			.build(), HttpResponse.BodyHandlers.ofString());

		assertThat(response.statusCode()).isEqualTo(201);
		assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue("https://web.example");
	}

	@Test
	void otherOriginsAreRefused() throws Exception {
		HttpResponse<String> preflight = preflight("https://attacker.example", "POST", "authorization");

		assertThat(preflight.statusCode()).isEqualTo(403);
		assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
	}

	private HttpResponse<String> preflight(String origin, String method, String headers) throws Exception {
		return HTTP.send(HttpRequest.newBuilder(uri("/v1/me"))
			.header("Origin", origin)
			.header("Access-Control-Request-Method", method)
			.header("Access-Control-Request-Headers", headers)
			.method("OPTIONS", HttpRequest.BodyPublishers.noBody())
			.build(), HttpResponse.BodyHandlers.ofString());
	}

	private URI uri(String path) {
		return URI.create("http://localhost:" + port + path);
	}

}

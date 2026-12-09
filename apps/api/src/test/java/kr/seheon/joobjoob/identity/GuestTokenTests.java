package kr.seheon.joobjoob.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GuestTokenTests {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void guestTokenIdentifiesItsGuestOnEveryRequest() {
		String first = issueToken();
		String second = issueToken();

		Map<String, Object> me = me("Bearer " + first).getBody();
		assertThat(me).containsKey("id");
		assertThat(me("Bearer " + first).getBody()).isEqualTo(me);
		assertThat(me("Bearer " + second).getBody()).isNotEqualTo(me);
	}

	@Test
	void guestTokenIsRandomEnoughAndOnlyItsHashIsStored() throws Exception {
		String token = issueToken();

		assertThat(Base64.getUrlDecoder().decode(token)).hasSizeGreaterThanOrEqualTo(16);
		byte[] hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes());
		assertThat(jdbc.queryForObject("select count(*) from sessions where token_hash = ?", Integer.class, hash))
			.isEqualTo(1);
		assertThat(jdbc.queryForObject(
				"select count(*) from sessions s where s::text like '%' || ? || '%'", Integer.class, token))
			.isZero();
	}

	@Test
	void v1RejectsMissingUnknownOrQueryStringTokens() {
		String token = issueToken();

		assertThat(status(client().get().uri("/v1/me"))).isEqualTo(401);
		assertThat(status(client().get().uri("/v1/me").header("Authorization", "Bearer unknown"))).isEqualTo(401);
		assertThat(status(client().get().uri("/v1/me").header("Authorization", token))).isEqualTo(401);
		assertThat(status(client().get().uri("/v1/me?access_token=" + token))).isEqualTo(401);
	}

	private String issueToken() {
		ResponseEntity<Map<String, String>> response = client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.toEntity(new ParameterizedTypeReference<>() {});
		assertThat(response.getStatusCode().value()).isEqualTo(201);
		return response.getBody().get("token");
	}

	private ResponseEntity<Map<String, Object>> me(String authorization) {
		return client().get()
			.uri("/v1/me")
			.header("Authorization", authorization)
			.retrieve()
			.toEntity(new ParameterizedTypeReference<>() {});
	}

	private int status(RestClient.RequestHeadersSpec<?> request) {
		return request.exchange((req, res) -> res.getStatusCode().value());
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

package kr.seheon.joobjoob.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import kr.seheon.joobjoob.StalwartAdmin;
import kr.seheon.joobjoob.StalwartTestConfiguration;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

@Import({ TestcontainersConfiguration.class, StalwartTestConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PersonalAddressNumberTests {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StalwartAdmin stalwart;

	@Test
	void issuanceAddsAGlobalNumberToTheChosenHandleAndProvisionsThatLocalPart() {
		String first = accountUser();
		String second = accountUser();

		var firstAddress = issue(first, "alice");
		var secondAddress = issue(second, "alice");

		Number firstNumber = (Number) firstAddress.get("addressNumber");
		Number secondNumber = (Number) secondAddress.get("addressNumber");
		assertThat(firstAddress.get("handle")).isEqualTo("alice");
		assertThat(firstNumber.longValue()).isPositive();
		assertThat(firstAddress.get("address")).isEqualTo(firstNumber + "-alice@mail.example.test");
		assertThat(secondAddress.get("handle")).isEqualTo("alice");
		assertThat(secondNumber.longValue()).isGreaterThan(firstNumber.longValue());
		assertThat(secondAddress.get("address")).isEqualTo(secondNumber + "-alice@mail.example.test");
		assertThat(stalwart.account(firstNumber + "-alice").path("emailAddress").asString())
			.isEqualTo(firstAddress.get("address"));
		assertThat(stalwart.account(secondNumber + "-alice").path("emailAddress").asString())
			.isEqualTo(secondAddress.get("address"));
	}

	private String accountUser() {
		String token = client().post().uri("/v1/guest-tokens").retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {}).get("token");
		Object id = client().get().uri("/v1/me").header("Authorization", "Bearer " + token).retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {}).get("id");
		jdbc.update("update users set linked_at = now() where id = ?::uuid", id);
		jdbc.update("insert into user_identities (user_id, provider, subject) values (?::uuid, 'google', ?)", id,
				"g-" + id);
		return token;
	}

	private Map<String, Object> issue(String token, String handle) {
		return client().post().uri("/v1/address").header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON).body(Map.of("handle", handle, "displayName", "Alice"))
			.retrieve().body(new ParameterizedTypeReference<>() {});
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

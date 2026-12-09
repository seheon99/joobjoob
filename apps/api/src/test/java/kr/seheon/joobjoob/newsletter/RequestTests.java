package kr.seheon.joobjoob.newsletter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** Newsletter requests: users ask for newsletters outside the catalog, the operator answers with SQL. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RequestTests {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void aRequestIsStoredAndListedAsRequested() {
		String user = accountUser();

		Map<String, Object> created = request(user, "https://news.example.org/weekly");

		assertThat(created).containsEntry("kind", "REQUEST")
			.containsEntry("nameOrUrl", "https://news.example.org/weekly")
			.containsEntry("status", "REQUESTED")
			.containsEntry("newsletterId", null)
			.containsEntry("reason", null);
		assertThat(requests(user)).containsExactly(created);
	}

	@Test
	void theOperatorAddsOrDeclinesRequestsWithSql() {
		String user = accountUser();
		request(user, "GeekNews Weekly");
		request(user, "Some Paid Letter");
		request(user, "Another Letter");

		jdbc.update("""
				update newsletter_requests set status = 'added', newsletter_id = 'geeknews-weekly', decided_at = now()
				where name_or_url = 'GeekNews Weekly'""");
		jdbc.update("""
				update newsletter_requests set status = 'declined', reason = 'Paid only', decided_at = now()
				where name_or_url = 'Some Paid Letter'""");
		jdbc.update("""
				update newsletter_requests set status = 'declined', decided_at = now()
				where name_or_url = 'Another Letter'""");

		assertThat(request(requests(user), "GeekNews Weekly")).containsEntry("status", "ADDED")
			.containsEntry("newsletterId", "geeknews-weekly")
			.containsEntry("name", "GeekNews Weekly");
		assertThat(request(requests(user), "Some Paid Letter")).containsEntry("status", "DECLINED")
			.containsEntry("reason", "Paid only");
		assertThat(request(requests(user), "Another Letter")).containsEntry("status", "DECLINED")
			.containsEntry("reason", null);
	}

	@Test
	void usersSeeOnlyTheirOwnRequests() {
		String mine = accountUser();
		String theirs = accountUser();
		request(theirs, "Their Letter");

		request(mine, "My Letter");

		assertThat(requests(mine)).extracting(r -> r.get("nameOrUrl")).containsExactly("My Letter");
	}

	@Test
	void aRequestNeedsALinkedAccountAndText() {
		assertThatThrownBy(() -> request(token(), "Some Letter"))
			.isInstanceOfSatisfying(HttpClientErrorException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(403));
		String user = accountUser();
		assertThatThrownBy(() -> request(user, "   "))
			.isInstanceOfSatisfying(HttpClientErrorException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
		assertThatThrownBy(() -> request(user, "x".repeat(501)))
			.isInstanceOfSatisfying(HttpClientErrorException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
	}

	private static Map<String, Object> request(List<Map<String, Object>> requests, String nameOrUrl) {
		return requests.stream().filter(r -> nameOrUrl.equals(r.get("nameOrUrl"))).findFirst().orElseThrow();
	}

	private Map<String, Object> request(String token, String nameOrUrl) {
		return client().post()
			.uri("/v1/newsletter-requests")
			.header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("nameOrUrl", nameOrUrl))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private List<Map<String, Object>> requests(String token) {
		return client().get()
			.uri("/v1/subscriptions")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, List<Map<String, Object>>>>() {})
			.get("subscriptions")
			.stream()
			.filter(s -> "REQUEST".equals(s.get("kind")))
			.toList();
	}

	private String token() {
		return client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
	}

	private String accountUser() {
		String token = token();
		Object id = client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {})
			.get("id");
		jdbc.update("update users set linked_at = now() where id = ?::uuid", id);
		return token;
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

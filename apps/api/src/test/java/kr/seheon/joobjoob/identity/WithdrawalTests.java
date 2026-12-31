package kr.seheon.joobjoob.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jwt.JWTClaimsSet;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import kr.seheon.joobjoob.feed.Consumption;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

/** Withdrawal (an Account User leaving) and guest data deletion, both {@code DELETE /v1/me}. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WithdrawalTests {

	@DynamicPropertySource
	static void providers(DynamicPropertyRegistry registry) {
		StubIdentityProvider.register(registry);
	}

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Consumption consumption;

	@Test
	void deletingAGuestsDataRemovesEveryRowThatPointsAtThem() {
		String guest = guestToken();
		Long id = id(guest);
		receiveAndPick(guest, id);
		signInNonce(guest);

		assertThat(withdraw(guest)).isEqualTo(204);

		assertThat(meStatus(guest)).isEqualTo(401);
		assertThat(rowsPointingAt(id)).as("rows in any table referring to the user").isEmpty();
	}

	@Test
	void aWithdrawnAccountIsGoneAndSigningInAgainStartsAFreshOne() {
		String account = googleAccount("g-withdraw");
		Long id = id(account);
		requestNewsletter(account, "https://weekly.example");
		receiveAndPick(account, id);

		assertThat(withdraw(account)).isEqualTo(204);

		assertThat(meStatus(account)).isEqualTo(401);
		assertThat(rowsPointingAt(id)).isEmpty();
		String again = googleAccount("g-withdraw");
		assertThat(id(again)).isNotEqualTo(id);
		assertThat(client().get()
			.uri("/v1/library")
			.header("Authorization", "Bearer " + again)
			.retrieve()
			.body(String.class)).doesNotContain("Mine");
	}

	@Test
	void consumptionOutlivesTheUserOnlyAsAWeeklyTotal() {
		String guest = guestToken();
		Long id = id(guest);
		receiveAndPick(guest, id);
		LocalDate week = LocalDate.now(ZoneId.of("Asia/Seoul")).with(DayOfWeek.MONDAY);
		long before = consumption.weekTotal(week);

		withdraw(guest);

		assertThat(consumption.weekTotal(week)).isEqualTo(before);
		assertThat(consumption.count(id, Instant.EPOCH, Instant.now().plusSeconds(60))).isZero();
	}

	@Test
	void withdrawalMatchesTheExactNumericUserFieldInStoredEvents() {
		String guest = guestToken();
		Long id = id(guest);
		UUID targetEvent = UUID.randomUUID();
		UUID embeddedNumberEvent = UUID.randomUUID();
		UUID unrelatedNumberEvent = UUID.randomUUID();
		insertEvent(targetEvent, "{\"user\":" + id + ",\"mail\":\"target\"}");
		insertEvent(embeddedNumberEvent, "{\"user\":" + (id + 100) + ",\"mail\":\"other\"}");
		insertEvent(unrelatedNumberEvent, "{\"user\":" + (id + 1) + ",\"note\":\"mentions " + id + "\"}");

		withdraw(guest);

		assertThat(jdbc.queryForObject("select count(*) from event_publication where id = ?", Integer.class, targetEvent))
			.isZero();
		assertThat(jdbc.queryForObject("select count(*) from event_publication where id in (?, ?)", Integer.class,
				embeddedNumberEvent, unrelatedNumberEvent)).isEqualTo(2);
	}

	private void insertEvent(UUID id, String event) {
		jdbc.update("insert into event_publication (id, listener_id, event_type, serialized_event, publication_date) "
				+ "values (?, 'withdraw-test', 'event', ?, now())", id, event);
	}

	/**
	 * Every user_id or owner_id column in the schema, so a table added later is covered without touching this test.
	 * Also scans the event publication log, whose serialized events may carry the user id.
	 */
	private List<String> rowsPointingAt(Long id) {
		List<Map<String, Object>> columns = jdbc.queryForList("""
				select table_name, column_name from information_schema.columns
				where table_schema = 'public' and column_name in ('id', 'user_id', 'owner_id') and data_type = 'bigint'
				  and (column_name <> 'id' or table_name = 'users')
				""");
		List<String> found = new java.util.ArrayList<>(columns.stream()
			.filter(column -> jdbc.queryForObject("select count(*) from %s where %s = ?"
				.formatted(column.get("table_name"), column.get("column_name")), Integer.class, id) > 0)
			.map(column -> column.get("table_name") + "." + column.get("column_name"))
			.toList());
		if (jdbc.queryForObject("select count(*) from event_publication where serialized_event like ?", Integer.class,
				"%\"user\": " + id + "%") > 0) {
			found.add("event_publication.serialized_event");
		}
		return found;
	}

	private String signInNonce(String bearer) {
		return client().post()
			.uri("/v1/sign-in-nonces")
			.header("Authorization", "Bearer " + bearer)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("nonce");
	}

	/** Signs a new guest in with Google as {@code subject}, through the stub provider. */
	private String googleAccount(String subject) {
		String guest = guestToken();
		String idToken = StubIdentityProvider.sign(StubIdentityProvider.KEY, new JWTClaimsSet.Builder()
			.issuer("https://accounts.google.com")
			.audience("google-client")
			.subject(subject)
			.expirationTime(Date.from(Instant.now().plusSeconds(300)))
			.claim("nonce", signInNonce(guest))
			.build());
		return client().post()
			.uri("/v1/sessions/google")
			.header("Authorization", "Bearer " + guest)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("idToken", idToken))
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
	}

	private void requestNewsletter(String bearer, String nameOrUrl) {
		client().post()
			.uri("/v1/newsletter-requests")
			.header("Authorization", "Bearer " + bearer)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("nameOrUrl", nameOrUrl))
			.retrieve()
			.toBodilessEntity();
	}

	/** A private article in the user's feed, then a Pick through the API, so a state change is recorded too. */
	private void receiveAndPick(String bearer, Long user) {
		byte[] hash = new byte[32];
		new java.util.Random().nextBytes(hash);
		UUID article = jdbc.queryForObject("""
				insert into articles (owner_id, title, url, url_hash) values (?, 'Mine', ?, ?) returning id
				""", UUID.class, user, "https://example.org/" + UUID.randomUUID(), hash);
		jdbc.update("insert into user_article_states (user_id, article_id, url_hash, sort_at) values (?, ?, ?, now())",
				user, article, hash);
		client().put()
			.uri("/v1/articles/{id}/state", article)
			.header("Authorization", "Bearer " + bearer)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("state", "PICKED"))
			.retrieve()
			.toBodilessEntity();
	}

	private int withdraw(String bearer) {
		return client().delete()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + bearer)
			.exchange((req, res) -> res.getStatusCode().value());
	}

	private String guestToken() {
		return client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
	}

	private Long id(String bearer) {
		Map<String, Object> me = client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + bearer)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return Long.valueOf(me.get("id").toString());
	}

	private int meStatus(String bearer) {
		return client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + bearer)
			.exchange((req, res) -> res.getStatusCode().value());
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

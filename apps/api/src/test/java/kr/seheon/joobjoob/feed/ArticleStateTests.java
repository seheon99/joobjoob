package kr.seheon.joobjoob.feed;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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

/** Seam 1: absolute article state writes over HTTP, with consumption counted by the server. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ArticleStateTests {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Consumption consumption;

	@Test
	void aHistoryInsertFailureRollsBackTheDecision() {
		Guest guest = guest();
		UUID article = receive(guest, "Still received", false);
		Instant since = Instant.now().minusSeconds(60);
		jdbc.execute("alter table article_state_changes add constraint reject_test_history check (article_id <> '"
				+ article + "'::uuid)");
		try {
			assertThat(status(guest, article, "PICKED")).isEqualTo(500);
			assertThat(feedTitles(guest)).containsExactly("Still received");
			assertThat(consumed(guest, since)).isZero();
		}
		finally {
			jdbc.execute("alter table article_state_changes drop constraint reject_test_history");
		}
		write(guest, article, "PICKED");
		assertThat(feedTitles(guest)).isEmpty();
		assertThat(consumed(guest, since)).isEqualTo(1);
	}

	@Test
	void aWriteSetsTheStateAndTheLatestArrivalWins() {
		Guest guest = guest();
		UUID first = receive(guest, "First", false);
		UUID second = receive(guest, "Second", false);

		Map<String, Object> picked = write(guest, first, "PICKED");
		assertThat(picked).containsEntry("articleId", first.toString()).containsEntry("state", "PICKED");
		assertThat(Instant.parse((String) picked.get("changedAt"))).isNotNull();
		assertThat(feedTitles(guest)).containsExactly("Second");

		Map<String, Object> discarded = write(guest, first, "DISCARDED");
		assertThat(discarded).containsEntry("state", "DISCARDED");
		assertThat(Instant.parse((String) discarded.get("changedAt")))
			.isAfterOrEqualTo(Instant.parse((String) picked.get("changedAt")));
		assertThat(feedTitles(guest)).containsExactly("Second");

		write(guest, first, "RECEIVED");
		write(guest, second, "DISCARDED");
		assertThat(feedTitles(guest)).containsExactly("First");
	}

	@Test
	void consumptionCountsOnlyDecisionsFromReceivedAndUndoTakesThemBack() {
		Guest guest = guest();
		UUID article = receive(guest, "Article", false);
		UUID ad = receive(guest, "Ad", true);
		Instant since = Instant.now().minusSeconds(60);

		write(guest, article, "PICKED");
		assertThat(consumed(guest, since)).isEqualTo(1);

		write(guest, article, "PICKED");
		assertThat(consumed(guest, since)).isEqualTo(1);

		write(guest, article, "DISCARDED");
		assertThat(consumed(guest, since)).isEqualTo(1);

		write(guest, ad, "DISCARDED");
		assertThat(consumed(guest, since)).isEqualTo(2);

		write(guest, article, "RECEIVED");
		assertThat(consumed(guest, since)).isEqualTo(1);

		write(guest, article, "RECEIVED");
		assertThat(consumed(guest, since)).isEqualTo(1);
	}

	@Test
	void writingAnotherUsersArticleIsRejected() {
		Guest owner = guest();
		Guest other = guest();
		UUID article = receive(owner, "Private", false);

		assertThat(status(other, article, "PICKED")).isEqualTo(404);
		assertThat(status(other, UUID.randomUUID(), "PICKED")).isEqualTo(404);
		assertThat(feedTitles(owner)).containsExactly("Private");
		assertThat(consumed(other, Instant.now().minusSeconds(60))).isZero();
	}

	@Test
	void writesNeedTheGuestTokenInTheAuthorizationHeader() {
		Guest guest = guest();
		UUID article = receive(guest, "Article", false);

		int withoutToken = client().put()
			.uri("/v1/articles/{id}/state", article)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("state", "PICKED"))
			.exchange((req, res) -> res.getStatusCode().value());
		int tokenInQuery = client().put()
			.uri("/v1/articles/{id}/state?access_token={token}", article, guest.token())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("state", "PICKED"))
			.exchange((req, res) -> res.getStatusCode().value());
		assertThat(withoutToken).isEqualTo(401);
		assertThat(tokenInQuery).isEqualTo(401);
		assertThat(feedTitles(guest)).containsExactly("Article");
	}

	@Test
	void anUnknownStateIsABadRequest() {
		Guest guest = guest();
		UUID article = receive(guest, "Article", false);

		assertThat(status(guest, article, "BOOKMARKED")).isEqualTo(400);
		assertThat(status(guest, article, null)).isEqualTo(400);
		assertThat(feedTitles(guest)).containsExactly("Article");
	}

	private record Guest(String token, UUID id) {
	}

	private Guest guest() {
		String token = client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
		Map<String, Object> me = client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return new Guest(token, UUID.fromString((String) me.get("id")));
	}

	/** Puts a private article in the guest's feed as Received, the way a letter's piece arrives. */
	private UUID receive(Guest guest, String title, boolean ad) {
		byte[] hash = new byte[32];
		new java.util.Random().nextBytes(hash);
		UUID id = jdbc.queryForObject("""
				insert into articles (owner_id, title, url, url_hash, ad) values (?, ?, ?, ?, ?) returning id
				""", UUID.class, guest.id(), title, "https://example.org/" + UUID.randomUUID(), hash, ad);
		jdbc.update("insert into user_article_states (user_id, article_id, url_hash, sort_at) values (?, ?, ?, now())",
				guest.id(), id, hash);
		return id;
	}

	private Map<String, Object> write(Guest guest, UUID article, String state) {
		return client().put()
			.uri("/v1/articles/{id}/state", article)
			.header("Authorization", "Bearer " + guest.token())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("state", state))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private int status(Guest guest, UUID article, String state) {
		Map<String, Object> body = new java.util.HashMap<>();
		body.put("state", state);
		return client().put()
			.uri("/v1/articles/{id}/state", article)
			.header("Authorization", "Bearer " + guest.token())
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange((req, res) -> res.getStatusCode().value());
	}

	private long consumed(Guest guest, Instant since) {
		return consumption.count(guest.id(), since, Instant.now().plusSeconds(60));
	}

	private List<Object> feedTitles(Guest guest) {
		Map<String, List<Map<String, Object>>> feed = client().get()
			.uri("/v1/feed")
			.header("Authorization", "Bearer " + guest.token())
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return feed.get("articles").stream().map(article -> article.get("title")).toList();
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

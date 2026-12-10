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

/** The Library's three lists over HTTP: Picked and not Read, Read, and Discarded, newest decision first. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LibraryTests {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void theLibrarySplitsDecidedArticlesByStateAndReadNewestDecisionFirst() {
		Guest guest = guest();
		UUID firstPick = receive(guest, "First pick");
		UUID secondPick = receive(guest, "Second pick");
		UUID readPick = receive(guest, "Read pick");
		UUID firstDiscard = receive(guest, "First discard");
		UUID secondDiscard = receive(guest, "Second discard");
		receive(guest, "Still received");

		write(guest, firstPick, "PICKED");
		write(guest, firstDiscard, "DISCARDED");
		write(guest, readPick, "PICKED");
		write(guest, secondPick, "PICKED");
		write(guest, secondDiscard, "DISCARDED");
		// Read can't be set over HTTP until #27; set it the way that endpoint will.
		jdbc.update("update user_article_states set read_at = now() where user_id = ? and article_id = ?", guest.id(),
				readPick);

		Map<String, List<Map<String, Object>>> library = library(guest);
		assertThat(titles(library, "picked")).containsExactly("Second pick", "First pick");
		assertThat(titles(library, "read")).containsExactly("Read pick");
		assertThat(titles(library, "discarded")).containsExactly("Second discard", "First discard");

		Map<String, Object> item = library.get("picked").get(0);
		assertThat(item).containsEntry("id", secondPick.toString())
			.containsEntry("ad", false)
			.containsEntry("source", Map.of("kind", "newsletter", "title", "Example Weekly"));
		assertThat((String) item.get("url")).startsWith("https://example.org/");
		assertThat(Instant.parse((String) item.get("decidedAt"))).isNotNull();
	}

	@Test
	void anUndoTakesTheArticleOutOfTheLibrary() {
		Guest guest = guest();
		UUID picked = receive(guest, "Picked");
		UUID discarded = receive(guest, "Discarded");
		write(guest, picked, "PICKED");
		write(guest, discarded, "DISCARDED");

		write(guest, picked, "RECEIVED");
		write(guest, discarded, "RECEIVED");

		Map<String, List<Map<String, Object>>> library = library(guest);
		assertThat(library.get("picked")).isEmpty();
		assertThat(library.get("read")).isEmpty();
		assertThat(library.get("discarded")).isEmpty();
	}

	@Test
	void anotherUsersDecisionsNeverAppear() {
		Guest owner = guest();
		Guest other = guest();
		write(owner, receive(owner, "Private"), "PICKED");

		Map<String, List<Map<String, Object>>> library = library(other);
		assertThat(library.get("picked")).isEmpty();
		assertThat(library.get("read")).isEmpty();
		assertThat(library.get("discarded")).isEmpty();
	}

	@Test
	void theLibraryNeedsATokenInTheAuthorizationHeader() {
		Guest guest = guest();
		int withoutToken = client().get().uri("/v1/library").exchange((req, res) -> res.getStatusCode().value());
		int tokenInQuery = client().get()
			.uri("/v1/library?access_token={token}", guest.token())
			.exchange((req, res) -> res.getStatusCode().value());
		assertThat(withoutToken).isEqualTo(401);
		assertThat(tokenInQuery).isEqualTo(401);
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

	/** Puts a private newsletter article in the guest's feed as Received, the way a letter's piece arrives. */
	private UUID receive(Guest guest, String title) {
		byte[] hash = new byte[32];
		new java.util.Random().nextBytes(hash);
		UUID id = jdbc.queryForObject("""
				insert into articles (owner_id, title, url, url_hash, source_title) values (?, ?, ?, ?, 'Example Weekly')
				returning id
				""", UUID.class, guest.id(), title, "https://example.org/" + UUID.randomUUID(), hash);
		jdbc.update("insert into user_article_states (user_id, article_id, url_hash, sort_at) values (?, ?, ?, now())",
				guest.id(), id, hash);
		return id;
	}

	private void write(Guest guest, UUID article, String state) {
		client().put()
			.uri("/v1/articles/{id}/state", article)
			.header("Authorization", "Bearer " + guest.token())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("state", state))
			.retrieve()
			.toBodilessEntity();
	}

	private Map<String, List<Map<String, Object>>> library(Guest guest) {
		return client().get()
			.uri("/v1/library")
			.header("Authorization", "Bearer " + guest.token())
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private static List<Object> titles(Map<String, List<Map<String, Object>>> library, String list) {
		return library.get(list).stream().map(article -> article.get("title")).toList();
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

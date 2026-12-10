package kr.seheon.joobjoob.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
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
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

@Import({ TestcontainersConfiguration.class, StalwartTestConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PersonalAddressTests {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StalwartAdmin stalwart;

	@Test
	void accountUserIssuesAChosenHandleAndGetsAStalwartAccount() {
		String user = accountUser(null);

		var issued = issue(user, "alice", "abc234", "Alice");

		assertThat(issued.getStatusCode().value()).isEqualTo(201);
		assertThat(issued.getBody()).containsEntry("handle", "alice-abc234")
			.containsEntry("address", "alice-abc234@joobjoob.seheon.kr")
			.containsEntry("displayName", "Alice");
		assertThat(stalwart.account("alice-abc234").path("emailAddress").asString())
			.isEqualTo("alice-abc234@joobjoob.seheon.kr");
		var mailbox = stalwart.account("alice-abc234");
		assertThat(mailbox.at("/quotas/maxDiskQuota").asLong()).isEqualTo(256L * 1024 * 1024);
		assertThat(mailbox.at("/roles/@type").asString()).isEqualTo("Custom");
		assertThat(mailbox.at("/permissions/enabledPermissions/emailReceive").asBoolean()).isTrue();
		assertThat(address(user).getBody()).containsEntry("address", "alice-abc234@joobjoob.seheon.kr");
	}

	@Test
	void aSecondIssueIsRefusedAndTheAddressNeverChanges() {
		String user = accountUser(null);
		issue(user, "bob", "bbbbbb", null);

		assertThat(issue(user, "bob", "cccccc", null).getStatusCode().value()).isEqualTo(409);
		assertThat(issue(user, "robert", "dddddd", null).getStatusCode().value()).isEqualTo(409);

		assertThat(address(user).getBody()).containsEntry("handle", "bob-bbbbbb");
		assertThat(stalwart.account("bob-cccccc").isMissingNode()).isTrue();
		assertThat(stalwart.account("robert-dddddd").isMissingNode()).isTrue();
	}

	@Test
	void theFrontPartAloneNeedNotBeUniqueButTheHandleMust() {
		issue(accountUser(null), "carol", "aaaaaa", null);

		assertThat(issue(accountUser(null), "carol", "bbbbbb", null).getStatusCode().value()).isEqualTo(201);
		String third = accountUser(null);
		assertThat(issue(third, "carol", "aaaaaa", null).getStatusCode().value()).isEqualTo(409);
		assertThat(address(third).getStatusCode().value()).isEqualTo(404);
	}

	@Test
	void aHandleStalwartAlreadyHoldsIsNeverAdopted() {
		// e.g. the account a withdrawn user left behind, still holding their mail
		String domain = stalwart.jmap("[[\"x:Domain/query\",{\"filter\":{\"name\":\"joobjoob.seheon.kr\"}},\"0\"]]")
			.at("/0/1/ids/0")
			.asString();
		stalwart.jmap("""
				[["x:Account/set",{"create":{"u":{"@type":"User","name":"dave-zzzzzz","domainId":"%s"}}},"0"]]"""
			.formatted(domain));
		String user = accountUser(null);

		assertThat(issue(user, "dave", "zzzzzz", null).getStatusCode().value()).isEqualTo(409);
		assertThat(address(user).getStatusCode().value()).isEqualTo(404);
		assertThat(options(user, "dave").getStatusCode().value()).isEqualTo(200);
	}

	@Test
	void aWithdrawnUsersHandleIsNeverIssuedAgainEvenAfterTheOperatorDeletesTheirMailbox() {
		String user = accountUser(null);
		issue(user, "gina", "gggggg", null);
		withdraw(user);
		// The operator deletes the Stalwart account by hand once its retention ends.
		stalwart.jmap("[[\"x:Account/set\",{\"destroy\":[\"%s\"]},\"0\"]]"
			.formatted(stalwart.account("gina-gggggg").path("id").asString()));
		assertThat(stalwart.account("gina-gggggg").isMissingNode()).isTrue();

		String next = accountUser(null);
		assertThat(issue(next, "gina", "gggggg", null).getStatusCode().value()).isEqualTo(409);
		assertThat(stalwart.account("gina-gggggg").isMissingNode()).as("no new mailbox for the retired handle").isTrue();
		assertThat(jdbc.queryForList("select * from retired_handles where handle = 'gina-gggggg'"))
			.singleElement()
			.satisfies(row -> assertThat(row.keySet()).doesNotContain("user_id"));
	}

	@Test
	void optionsOfferRandomBackPartsAndSuggestAProfileNameOrTheFrontPart() {
		var options = options(accountUser("Erin Kim"), "erin").getBody();

		@SuppressWarnings("unchecked")
		List<String> backs = (List<String>) options.get("backs");
		assertThat(backs).hasSizeGreaterThanOrEqualTo(3).doesNotHaveDuplicates().allMatch(b -> b.matches("[a-z2-7]{6}"));
		assertThat(options).containsEntry("displayName", "Erin Kim");
		assertThat(options(accountUser(null), "erin").getBody()).containsEntry("displayName", "erin");

		String user = accountUser(null);
		assertThat(issue(user, "erin", backs.get(0), "Erin Kim").getStatusCode().value()).isEqualTo(201);
	}

	@Test
	void displayNameCanBeEditedOrCleared() {
		String user = accountUser(null);
		issue(user, "frank", "ffffff", "Frank");

		assertThat(rename(user, "  Frankie ").getBody()).containsEntry("displayName", "Frankie");
		assertThat(address(user).getBody()).containsEntry("displayName", "Frankie");
		assertThat(rename(user, null).getBody()).containsEntry("displayName", null);
		assertThat(rename(user, "").getBody()).containsEntry("displayName", null);
		assertThat(address(user).getBody()).containsEntry("displayName", null)
			.containsEntry("address", "frank-ffffff@joobjoob.seheon.kr");
		assertThat(rename(user, "Frank\r\nBcc: x@example.org").getStatusCode().value()).isEqualTo(400);
		assertThat(rename(accountUser(null), "No address").getStatusCode().value()).isEqualTo(404);
	}

	@Test
	void guestsCannotGetAnAddress() {
		String guest = guest();

		assertThat(options(guest, "guest").getStatusCode().value()).isEqualTo(403);
		assertThat(issue(guest, "guest", "gggggg", null).getStatusCode().value()).isEqualTo(403);
		assertThat(address(guest).getStatusCode().value()).isEqualTo(403);
		assertThat(rename(guest, "Guest").getStatusCode().value()).isEqualTo(403);
		assertThat(stalwart.account("guest-gggggg").isMissingNode()).isTrue();
	}

	@Test
	void malformedHandlesAreRejected() {
		String user = accountUser(null);

		assertThat(issue(user, "ab", "aaaaaa", null).getStatusCode().value()).as("front too short").isEqualTo(400);
		assertThat(issue(user, "a".repeat(21), "aaaaaa", null).getStatusCode().value()).as("front too long")
			.isEqualTo(400);
		assertThat(issue(user, "Alice", "aaaaaa", null).getStatusCode().value()).as("uppercase").isEqualTo(400);
		assertThat(issue(user, "al-ice", "aaaaaa", null).getStatusCode().value()).as("hyphen").isEqualTo(400);
		assertThat(issue(user, "alice", "aaaaa1", null).getStatusCode().value()).as("not base32").isEqualTo(400);
		assertThat(issue(user, "alice", null, null).getStatusCode().value()).as("no back").isEqualTo(400);
		assertThat(options(user, "a b").getStatusCode().value()).isEqualTo(400);
		assertThat(address(user).getStatusCode().value()).isEqualTo(404);
	}

	/** Arranges an Account User; signing in with Google or Apple itself is covered by AccountSignInTests. */
	private String accountUser(String profileName) {
		String token = client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
		Object id = me(token).get("id");
		jdbc.update("update users set linked_at = now() where id = ?::uuid", id);
		jdbc.update("insert into user_identities (user_id, provider, subject, name) values (?::uuid, 'google', ?, ?)",
				id, "g-" + id, profileName);
		return token;
	}

	private void withdraw(String token) {
		client().delete().uri("/v1/me").header("Authorization", "Bearer " + token).retrieve().toBodilessEntity();
	}

	private String guest() {
		return client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
	}

	private Map<String, Object> me(String token) {
		return client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private ResponseEntity<Map<String, Object>> issue(String token, String front, String back, String displayName) {
		Map<String, Object> body = new HashMap<>();
		body.put("front", front);
		body.put("back", back);
		body.put("displayName", displayName);
		return exchange(client().post().uri("/v1/address").contentType(MediaType.APPLICATION_JSON).body(body), token);
	}

	private ResponseEntity<Map<String, Object>> address(String token) {
		return exchange(client().get().uri("/v1/address"), token);
	}

	private ResponseEntity<Map<String, Object>> options(String token, String front) {
		return exchange(client().get().uri("/v1/address/options?front={front}", front), token);
	}

	private ResponseEntity<Map<String, Object>> rename(String token, String displayName) {
		Map<String, Object> body = new HashMap<>();
		body.put("displayName", displayName);
		return exchange(client().patch().uri("/v1/address").contentType(MediaType.APPLICATION_JSON).body(body), token);
	}

	private static ResponseEntity<Map<String, Object>> exchange(RestClient.RequestHeadersSpec<?> request, String token) {
		return request.header("Authorization", "Bearer " + token)
			.exchange((req, res) -> ResponseEntity.status(res.getStatusCode())
				.body(res.getStatusCode().is2xxSuccessful() && res.getHeaders().getContentLength() != 0
						? res.bodyTo(new ParameterizedTypeReference<Map<String, Object>>() {})
						: null));
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

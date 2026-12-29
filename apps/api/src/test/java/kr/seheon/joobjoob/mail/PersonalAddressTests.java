package kr.seheon.joobjoob.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.sql.DataSource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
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

	private static final JsonMapper JSON = new JsonMapper();

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	DataSource dataSource;

	@Autowired
	StalwartAdmin stalwart;

	@Test
	void accountUserIssuesANumberedAddressAndGetsAStalwartAccount() {
		String user = accountUser(null);

		var issued = issue(user, "alice", "Alice");

		assertThat(issued.getStatusCode().value()).isEqualTo(201);
		String localPart = (String) issued.getBody().get("address");
		assertThat(issued.getBody()).containsEntry("handle", "alice");
		assertThat(issued.getBody().get("addressNumber")).isInstanceOf(Number.class);
		assertThat(localPart).matches("[1-9][0-9]*-alice@mail\\.example\\.test");
		localPart = localPart.substring(0, localPart.indexOf('@'));
		assertThat(issued.getBody()).containsEntry("address", localPart + "@mail.example.test")
			.containsEntry("displayName", "Alice");
		assertThat(stalwart.account(localPart).path("emailAddress").asString())
			.isEqualTo(localPart + "@mail.example.test");
		var mailbox = stalwart.account(localPart);
		assertThat(mailbox.at("/quotas/maxDiskQuota").asLong()).isEqualTo(256L * 1024 * 1024);
		assertThat(mailbox.at("/roles/@type").asString()).isEqualTo("Custom");
		assertThat(mailbox.at("/permissions/enabledPermissions/emailReceive").asBoolean()).isTrue();
		assertThat(address(user).getBody()).containsEntry("address", localPart + "@mail.example.test");
	}

	@Test
	void sameHandleCanBeIssuedToDifferentUsersWithDistinctNumbers() {
		String first = accountUser(null);
		String second = accountUser(null);
		String firstHandle = (String) issue(first, "carol", null).getBody().get("address");
		String secondHandle = (String) issue(second, "carol", null).getBody().get("address");

		assertThat(firstHandle).matches("[1-9][0-9]*-carol@mail\\.example\\.test");
		assertThat(secondHandle).matches("[1-9][0-9]*-carol@mail\\.example\\.test").isNotEqualTo(firstHandle);
		assertThat(jdbc.queryForObject("select count(*) from personal_addresses where address_number is not null", Integer.class))
			.isGreaterThanOrEqualTo(2);
	}

	@Test
	void addressSuggestionUsesTheProviderNameOrChosenHandle() {
		String namedUser = accountUser("Erin Kim");
		String unnamedUser = accountUser(null);

		assertThat(suggestion(namedUser, "erin")).containsEntry("displayName", "Erin Kim");
		assertThat(suggestion(unnamedUser, "erin")).containsEntry("displayName", "erin");
	}

	@Test
	void concurrentAndRetriedIssuesReturnOneAddressAndProvisionOneMailbox() {
		String user = accountUser(null);
		var one = CompletableFuture.supplyAsync(() -> issue(user, "diana", null));
		var two = CompletableFuture.supplyAsync(() -> issue(user, "diana", null));
		var first = one.join();
		var second = two.join();

		assertThat(first.getStatusCode().value()).isEqualTo(201);
		assertThat(second.getStatusCode().value()).isEqualTo(201);
		assertThat(first.getBody()).isEqualTo(second.getBody());
		String localPart = ((String) first.getBody().get("address")).split("@", 2)[0];
		assertThat(jdbc.queryForObject("select count(*) from personal_addresses where user_id = ?::uuid", Integer.class,
				me(user).get("id"))).isEqualTo(1);
		assertThat(stalwart.account(localPart).path("emailAddress").asString())
			.isEqualTo(localPart + "@mail.example.test");
	}

	@Test
	void aWithdrawnAddressReservesItsFullLocalPartAfterMailboxDeletion() {
		String user = accountUser(null);
		String localPart = ((String) issue(user, "gina", null).getBody().get("address")).split("@", 2)[0];
		withdraw(user);
		stalwart.jmap("[[\"x:Account/set\",{\"destroy\":[\"%s\"]},\"0\"]]"
			.formatted(stalwart.account(localPart).path("id").asString()));
		assertThat(stalwart.account(localPart).isMissingNode()).isTrue();

		String next = accountUser(null);
		var second = issue(next, "gina", null);
		assertThat(second.getStatusCode().value()).isEqualTo(201);
		assertThat(second.getBody().get("address")).isNotEqualTo(localPart + "@mail.example.test");
		assertThat(jdbc.queryForList("select handle from retired_handles where handle = ?", localPart))
			.singleElement().satisfies(row -> assertThat(row).containsEntry("handle", localPart)
				.doesNotContainKey("user_id"));
	}

	@Test
	void existingLegacyAddressRowsRemainUnnumberedAndUnchanged() {
		String user = accountUser(null);
		UUID id = UUID.fromString((String) me(user).get("id"));
		jdbc.update("insert into personal_addresses (user_id, handle, stalwart_account_id) values (?, ?, ?)", id,
				"legacy-abcdef", "legacy-account-" + id);

		assertThat(address(user).getBody()).containsEntry("handle", "legacy")
			.containsEntry("address", "legacy-abcdef@mail.example.test");
		assertThat(jdbc.queryForObject("select address_number from personal_addresses where user_id = ?", Long.class, id))
			.isNull();
	}

	@Test
	void migrationKeepsAnAddressIssuedBeforeNumberingWithoutBackfillingIt() {
		String schema = "address_migration_" + UUID.randomUUID().toString().replace("-", "");
		jdbc.execute("create schema " + schema);
		try {
			Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").schemas(schema)
				.defaultSchema(schema).target(MigrationVersion.fromVersion("6")).load().migrate();
			UUID account = UUID.randomUUID();
			UUID guest = UUID.randomUUID();
			UUID withoutAddress = UUID.randomUUID();
			jdbc.update("insert into " + schema + ".users (id, linked_at) values (?, now()), (?, null), (?, now())",
					account, guest, withoutAddress);
			jdbc.update("insert into " + schema + ".user_identities (user_id, provider, subject, name) "
					+ "values (?, 'google', 'legacy-account-subject', 'Account User')", account);
			jdbc.update("insert into " + schema + ".sessions (user_id, token_hash, platform, expires_at) "
					+ "values (?, ?, 'web', now() + interval '1 day'), (?, ?, 'ios', now() + interval '1 day')",
					account, new byte[32], guest, new byte[] { 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
							0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 });
			jdbc.update("insert into " + schema + ".personal_addresses (user_id, handle, display_name, stalwart_account_id) "
					+ "values (?, 'legacy-abcdef', 'Legacy name', 'legacy-account')", account);

			Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").schemas(schema)
				.defaultSchema(schema).load().migrate();

			assertThat(jdbc.queryForMap("select handle, display_name, stalwart_account_id, address_number, user_handle "
					+ "from " + schema + ".personal_addresses where user_id = ?", account))
				.containsEntry("handle", "legacy-abcdef")
				.containsEntry("display_name", "Legacy name")
				.containsEntry("stalwart_account_id", "legacy-account")
				.containsEntry("address_number", null)
				.containsEntry("user_handle", null);
			assertThat(jdbc.queryForObject("select count(*) from " + schema + ".users", Integer.class)).isEqualTo(3);
			assertThat(jdbc.queryForObject("select count(*) from " + schema + ".user_identities where user_id = ?",
					Integer.class, account)).isEqualTo(1);
			assertThat(jdbc.queryForObject("select count(*) from " + schema + ".sessions", Integer.class)).isEqualTo(2);
			assertThat(jdbc.queryForObject("select count(*) from " + schema + ".personal_addresses where user_id = ?",
					Integer.class, withoutAddress)).isZero();
		} finally {
			jdbc.execute("drop schema " + schema + " cascade");
		}
	}

	@Test
	void aStalwartAccountAlreadyUsingTheNextFullLocalPartIsNotAdopted() {
		long number = jdbc.queryForObject(
				"select case when is_called then last_value + 1 else last_value end from personal_address_number_seq",
				Long.class);
		String localPart = number + "-dave";
		String domain = stalwart.jmap("[[\"x:Domain/query\",{\"filter\":{\"name\":\"mail.example.test\"}},\"0\"]]")
			.at("/0/1/ids/0").asString();
		stalwart.jmap("[[\"x:Account/set\",{\"create\":{\"u\":{\"@type\":\"User\",\"name\":\"%s\",\"domainId\":\"%s\"}}},\"0\"]]"
			.formatted(localPart, domain));
		String user = accountUser(null);

		assertThat(issue(user, "dave", null).getStatusCode().value()).isEqualTo(409);
		assertThat(address(user).getStatusCode().value()).isEqualTo(404);
		assertThat(stalwart.account(localPart).path("emailAddress").asString()).isEqualTo(localPart + "@mail.example.test");
	}

	@Test
	void anAmbiguousProvisioningReservationFailsClosedWithoutAdoptingOrCreatingAnotherAccount() {
		long number = jdbc.queryForObject("select nextval('personal_address_number_seq')", Long.class);
		String localPart = number + "-reserved";
		String domain = stalwart.jmap("[[\"x:Domain/query\",{\"filter\":{\"name\":\"mail.example.test\"}},\"0\"]]")
			.at("/0/1/ids/0").asString();
		stalwart.jmap("[[\"x:Account/set\",{\"create\":{\"u\":{\"@type\":\"User\",\"name\":\"%s\",\"domainId\":\"%s\"}}},\"0\"]]"
			.formatted(localPart, domain));
		String user = accountUser(null);
		UUID id = UUID.fromString((String) me(user).get("id"));
		jdbc.update("insert into personal_address_issuance_reservations (user_id, address_number, user_handle) "
				+ "values (?, ?, 'reserved')", id, number);

		assertThat(issue(user, "reserved", null).getStatusCode().value()).isEqualTo(409);
		assertThat(issue(user, "reserved", null).getStatusCode().value()).isEqualTo(409);
		assertThat(address(user).getStatusCode().value()).isEqualTo(404);
		assertThat(jdbc.queryForObject("select count(*) from personal_addresses where user_id = ?", Integer.class, id))
			.isZero();
		assertThat(stalwart.account(localPart).path("emailAddress").asString())
			.isEqualTo(localPart + "@mail.example.test");
	}

	@Test
	void retriesAnAccountCreatedBeforeDatabaseFinalizationFailed() {
		String user = accountUser(null);
		UUID id = UUID.fromString((String) me(user).get("id"));
		String function = "fail_address_finalization_" + UUID.randomUUID().toString().replace("-", "");
		jdbc.execute("create function " + function + "() returns trigger language plpgsql as $$ begin "
				+ "if new.user_id = '" + id + "' then raise exception 'injected finalization failure'; end if; "
				+ "return new; end $$");
		jdbc.execute("create trigger fail_address_finalization before insert on personal_addresses "
				+ "for each row execute function " + function + "()");
		try {
			assertThat(issue(user, "recover", null).getStatusCode().is2xxSuccessful()).isFalse();
		} finally {
			jdbc.execute("drop trigger fail_address_finalization on personal_addresses");
			jdbc.execute("drop function " + function + "()");
		}
		long reservedNumber = jdbc.queryForObject("select address_number from personal_address_issuance_reservations where user_id = ?",
				Long.class, id);
		String reservedMarker = jdbc.queryForObject("select 'joobjoob:personal-address-reservation:' || reservation_marker "
				+ "from personal_address_issuance_reservations where user_id = ?", String.class, id);
		assertThat(stalwart.account(reservedNumber + "-recover").path("description").asString())
			.withFailMessage("Created account: %s", stalwart.account(reservedNumber + "-recover"))
			.isEqualTo(reservedMarker);
		var retried = issue(user, "recover", null);

		assertThat(retried.getStatusCode().value()).withFailMessage("Retry failed: %s", retried).isEqualTo(201);
		String localPart = ((String) retried.getBody().get("address")).split("@", 2)[0];
		assertThat(issue(user, "recover", null).getBody()).isEqualTo(retried.getBody());
		assertThat(jdbc.queryForObject("select count(*) from personal_addresses where user_id = ?", Integer.class, id))
			.isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from personal_address_issuance_reservations where user_id = ?",
				Integer.class, id)).isZero();
		assertThat(stalwart.account(localPart).path("description").asString())
			.matches("joobjoob:personal-address-reservation:[0-9a-f-]{36}");
	}

	@Test
	void aReservedAddressCanBeRetriedAfterStalwartWasUnavailableBeforeProvisioning() {
		String user = accountUser(null);
		UUID id = UUID.fromString((String) me(user).get("id"));
		long number = jdbc.queryForObject("select nextval('personal_address_number_seq')", Long.class);
		jdbc.update("insert into personal_address_issuance_reservations (user_id, address_number, user_handle) "
				+ "values (?, ?, 'recover')", id, number);

		var issued = issue(user, "recover", null);

		assertThat(issued.getStatusCode().value()).isEqualTo(201);
		assertThat(issued.getBody()).containsEntry("address", number + "-recover@mail.example.test")
			.containsEntry("handle", "recover");
		assertThat(jdbc.queryForObject("select count(*) from personal_address_issuance_reservations where user_id = ?",
				Integer.class, id)).isZero();
		assertThat(stalwart.account(number + "-recover").path("emailAddress").asString())
			.isEqualTo(number + "-recover@mail.example.test");
	}

	@Test
	void anIssuedAddressLocalPartCannotBeChanged() {
		String user = accountUser(null);
		String localPart = ((String) issue(user, "henry", null).getBody().get("address")).split("@", 2)[0];

		org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
				"update personal_addresses set handle = ? where user_id = ?::uuid", "changed-handle", me(user).get("id")))
			.isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
		assertThat(address(user).getBody()).containsEntry("handle", "henry");
	}

	@Test
	void guestsCannotGetAnAddressAndMalformedHandlesAreRejected() {
		String guest = guest();
		assertThat(issue(guest, "guest", null).getStatusCode().value()).isEqualTo(403);
		assertThat(address(guest).getStatusCode().value()).isEqualTo(403);

		String user = accountUser(null);
		assertThat(issue(user, "ab", null).getStatusCode().value()).isEqualTo(400);
		assertThat(issue(user, "a".repeat(21), null).getStatusCode().value()).isEqualTo(400);
		assertThat(issue(user, "Alice", null).getStatusCode().value()).isEqualTo(400);
		assertThat(issue(user, "ali-ce", null).getStatusCode().value()).isEqualTo(400);
		assertThat(address(user).getStatusCode().value()).isEqualTo(404);
	}

	@Test
	void displayNameCanBeEditedOrClearedWithoutChangingTheAddress() {
		String user = accountUser(null);
		String localPart = ((String) issue(user, "frank", "Frank").getBody().get("address")).split("@", 2)[0];

		assertThat(rename(user, "  Frankie ").getBody()).containsEntry("displayName", "Frankie");
		assertThat(rename(user, null).getBody()).containsEntry("displayName", null);
		assertThat(address(user).getBody()).containsEntry("displayName", null)
			.containsEntry("handle", "frank");
		assertThat(rename(user, "Frank\r\nBcc: x@example.org").getStatusCode().value()).isEqualTo(400);
		assertThat(rename(accountUser(null), "No address").getStatusCode().value()).isEqualTo(404);
	}

	/** Arranges an Account User; signing in with Google or Apple itself is covered by AccountSignInTests. */
	private String accountUser(String profileName) {
		String token = guest();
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
		return client().post().uri("/v1/guest-tokens").retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {}).get("token");
	}

	private Map<String, Object> me(String token) {
		return client().get().uri("/v1/me").header("Authorization", "Bearer " + token).retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private ResponseEntity<Map<String, Object>> issue(String token, String handle, String displayName) {
		Map<String, Object> body = new HashMap<>();
		body.put("handle", handle);
		body.put("displayName", displayName);
		return exchange(client().post().uri("/v1/address").contentType(MediaType.APPLICATION_JSON).body(body), token);
	}

	private ResponseEntity<Map<String, Object>> address(String token) {
		return exchange(client().get().uri("/v1/address"), token);
	}

	private Map<String, Object> suggestion(String token, String handle) {
		return exchange(client().get().uri("/v1/address/suggestion?handle={handle}", handle), token).getBody();
	}

	private ResponseEntity<Map<String, Object>> rename(String token, String displayName) {
		Map<String, Object> body = new HashMap<>();
		body.put("displayName", displayName);
		return exchange(client().patch().uri("/v1/address").contentType(MediaType.APPLICATION_JSON).body(body), token);
	}

	private ResponseEntity<Map<String, Object>> exchange(RestClient.RequestHeadersSpec<?> request, String token) {
		return request.header("Authorization", "Bearer " + token).exchange((incoming, response) -> {
			byte[] body = response.getBody().readAllBytes();
			Map<String, Object> parsed = body.length == 0 ? null : JSON.readValue(body, new TypeReference<>() {});
			return ResponseEntity.status(response.getStatusCode()).body(parsed);
		});
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

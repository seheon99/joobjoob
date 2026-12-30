package kr.seheon.joobjoob.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

/** Sign in with Apple server-to-server notifications at {@code POST /v1/notifications/apple}. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AppleNotificationTests {

	@DynamicPropertySource
	static void providers(DynamicPropertyRegistry registry) {
		StubIdentityProvider.register(registry);
	}

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void aDeletedAppleAccountWithdrawsTheUserAndARepeatedNoticeIsHarmless() {
		String account = appleAccount("a-deleted");
		UUID id = id(account);

		assertThat(notify(StubIdentityProvider.KEY, "apple-client", "account-delete", "a-deleted")).isEqualTo(200);
		// Apple's docs say account-delete; live notices have been seen to say account-deleted.
		assertThat(notify(StubIdentityProvider.KEY, "apple-client", "account-deleted", "a-deleted")).isEqualTo(200);

		assertThat(meStatus(account)).isEqualTo(401);
		assertThat(jdbc.queryForObject("select count(*) from users where id = ?", Integer.class, id)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from user_identities where subject = 'a-deleted'",
				Integer.class)).isZero();
	}

	@Test
	void aDeletedAppleAccountWithAnotherSignInMethodKeepsTheAccountAndTheOtherMethod() {
		ApiClient api = new ApiClient(port);
		String account = appleAccount("a-linked");
		UUID id = id(account);
		assertThat(api.linkGoogle(account, "g-linked")).isEqualTo(204);

		assertThat(notify(StubIdentityProvider.KEY, "apple-client", "account-delete", "a-linked")).isEqualTo(200);
		assertThat(notify(StubIdentityProvider.KEY, "apple-client", "account-delete", "a-linked")).isEqualTo(200);

		assertThat(meStatus(account)).isEqualTo(200);
		assertThat(jdbc.queryForObject("select count(*) from users where id = ?", Integer.class, id)).isOne();
		assertThat(jdbc.queryForObject("select count(*) from user_identities where user_id = ? and provider = 'apple'",
				Integer.class, id)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from user_identities where user_id = ? and provider = 'google'",
				Integer.class, id)).isOne();
		assertThat(api.identities(account)).extracting(identity -> identity.get("provider")).containsExactly("google");
	}

	@Test
	void revokedConsentSignsTheUserOutEverywhereButKeepsTheAccount() {
		String first = appleAccount("a-revoked");
		UUID id = id(first);
		String second = appleAccount("a-revoked");

		assertThat(notify(StubIdentityProvider.KEY, "apple-client", "consent-revoked", "a-revoked")).isEqualTo(200);

		assertThat(meStatus(first)).isEqualTo(401);
		assertThat(meStatus(second)).isEqualTo(401);
		assertThat(id(appleAccount("a-revoked"))).as("signing in again reaches the same account").isEqualTo(id);
	}

	@Test
	void emailNoticesAndUnknownAccountsAreAcknowledgedWithoutChange() {
		String account = appleAccount("a-email");

		assertThat(notify(StubIdentityProvider.KEY, "apple-client", "email-disabled", "a-email")).isEqualTo(200);
		assertThat(notify(StubIdentityProvider.KEY, "apple-client", "account-delete", "a-never-seen")).isEqualTo(200);

		assertThat(meStatus(account)).isEqualTo(200);
	}

	@Test
	void untrustedNoticesAreRefusedAndChangeNothing() {
		String account = appleAccount("a-forged");

		assertThat(notify(StubIdentityProvider.OTHER_KEY, "apple-client", "account-delete", "a-forged"))
			.as("signed by an unknown key")
			.isEqualTo(401);
		assertThat(notify(StubIdentityProvider.KEY, "someone-else", "account-delete", "a-forged"))
			.as("issued to another client")
			.isEqualTo(401);
		assertThat(notify(StubIdentityProvider.KEY, "apple-client", "account-delete", "a-forged",
				Instant.now().minus(Duration.ofDays(8))))
			.as("a captured notice replayed long after")
			.isEqualTo(401);
		int malformed = client().post()
			.uri("/v1/notifications/apple")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("payload", "not-a-jwt"))
			.exchange((req, res) -> res.getStatusCode().value());
		assertThat(malformed).as("malformed").isEqualTo(401);

		assertThat(meStatus(account)).isEqualTo(200);
	}

	/** Posts a notice the way Apple does: a signed JWT whose {@code events} claim is a JSON string. */
	private int notify(RSAKey key, String audience, String type, String subject) {
		return notify(key, audience, type, subject, Instant.now());
	}

	private int notify(RSAKey key, String audience, String type, String subject, Instant issuedAt) {
		String payload = StubIdentityProvider.sign(key, new JWTClaimsSet.Builder().issuer("https://appleid.apple.com")
			.audience(audience)
			.issueTime(Date.from(issuedAt))
			.jwtID(UUID.randomUUID().toString())
			.claim("events", """
					{"type":"%s","sub":"%s","event_time":%d}""".formatted(type, subject, Instant.now().toEpochMilli()))
			.build());
		return client().post()
			.uri("/v1/notifications/apple")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("payload", payload))
			.exchange((req, res) -> res.getStatusCode().value());
	}

	/** Signs a new guest in with Apple as {@code subject}, through the stub provider. */
	private String appleAccount(String subject) {
		String guest = client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
		String nonce = client().post()
			.uri("/v1/sign-in-nonces")
			.header("Authorization", "Bearer " + guest)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("nonce");
		String idToken = StubIdentityProvider.sign(StubIdentityProvider.KEY, new JWTClaimsSet.Builder()
			.issuer("https://appleid.apple.com")
			.audience("apple-client")
			.subject(subject)
			.expirationTime(Date.from(Instant.now().plusSeconds(300)))
			.claim("nonce", nonce)
			.build());
		return client().post()
			.uri("/v1/sessions/apple")
			.header("Authorization", "Bearer " + guest)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("idToken", idToken))
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
	}

	private UUID id(String bearer) {
		Map<String, Object> me = client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + bearer)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return UUID.fromString((String) me.get("id"));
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

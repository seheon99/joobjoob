package kr.seheon.joobjoob.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterAll;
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

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AccountSignInTests {

	static final RSAKey KEY = generateKey();

	static final RSAKey OTHER_KEY = generateKey();

	static final HttpServer JWKS = serveJwks();

	@DynamicPropertySource
	static void providers(DynamicPropertyRegistry registry) {
		String jwks = "http://localhost:" + JWKS.getAddress().getPort() + "/jwks";
		registry.add("joobjoob.identity.providers.google.jwk-set-uri", () -> jwks);
		registry.add("joobjoob.identity.providers.google.audiences", () -> "google-client");
		registry.add("joobjoob.identity.providers.apple.jwk-set-uri", () -> jwks);
		registry.add("joobjoob.identity.providers.apple.audiences", () -> "apple-client");
	}

	@AfterAll
	static void stopJwks() {
		JWKS.stop(0);
	}

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void guestLinkingGoogleKeepsTheSameUserAndBecomesAnAccountUser() {
		String guest = guestToken();
		Object id = me(guest).get("id");

		String account = signIn(guest, "google", googleToken(guest, "g-keep", claims -> claims.claim("name", "Seheon")));

		assertThat(me(account)).containsEntry("id", id).containsEntry("linked", true);
		assertThat(jdbc.queryForObject("select name from user_identities where subject = 'g-keep'", String.class))
			.isEqualTo("Seheon");
	}

	@Test
	void linkingReplacesTheGuestToken() {
		String guest = guestToken();

		String account = signIn(guest, "apple", appleToken(guest, "a-replace"));

		assertThat(meStatus(guest)).isEqualTo(401);
		assertThat(me(account)).containsEntry("linked", true);
	}

	@Test
	void signingInAgainFromAnotherGuestReachesTheSameAccount() {
		String first = guestToken();
		Object account = me(signIn(first, "google", googleToken(first, "g-again", claims -> {}))).get("id");

		String second = guestToken();
		String again = signIn(second, "google", idToken(KEY, "accounts.google.com", "google-client", "g-again",
				claims -> claims.claim("nonce", nonce(second))));

		assertThat(me(again)).containsEntry("id", account);
	}

	@Test
	void logoutRevokesTheSessionButKeepsTheAccount() {
		String first = googleAccount("g-logout");
		Object account = me(first).get("id");

		assertThat(logout(first)).isEqualTo(204);

		assertThat(meStatus(first)).isEqualTo(401);
		assertThat(me(googleAccount("g-logout"))).containsEntry("id", account);
	}

	@Test
	void guestsCannotLogOutAndLoseTheirToken() {
		String guest = guestToken();

		assertThat(logout(guest)).isEqualTo(409);
		assertThat(meStatus(guest)).isEqualTo(200);
	}

	@Test
	void accountsStayIsolated() {
		String alice = googleAccount("g-alice");
		String bobGuest = guestToken();
		String bob = signIn(bobGuest, "apple", appleToken(bobGuest, "a-bob"));

		assertThat(me(alice).get("id")).isNotEqualTo(me(bob).get("id"));
		// An Account User cannot attach someone else's new identity to their own account.
		assertThat(signInStatus(alice, "apple", appleToken(alice, "a-new"))).isEqualTo(409);
		logout(alice);
		assertThat(meStatus(alice)).isEqualTo(401);
		assertThat(meStatus(bob)).isEqualTo(200);
	}

	@Test
	void expiredSessionsAreRejected() {
		String account = googleAccount("g-expired");
		jdbc.update("update sessions set expires_at = now() - interval '1 second' where user_id = ?::uuid",
				me(account).get("id"));

		assertThat(meStatus(account)).isEqualTo(401);
	}

	@Test
	void untrustedIdTokensAreRejectedAndLeaveTheGuestAlone() {
		String guest = guestToken();

		assertThat(signInStatus(guest, "google",
				idToken(OTHER_KEY, "https://accounts.google.com", "google-client", "g-bad",
						claims -> claims.claim("nonce", nonce(guest)))))
			.as("signed by an unknown key")
			.isEqualTo(401);
		assertThat(signInStatus(guest, "google",
				idToken(KEY, "https://accounts.google.com", "someone-else", "g-bad",
						claims -> claims.claim("nonce", nonce(guest)))))
			.as("issued to another client")
			.isEqualTo(401);
		assertThat(signInStatus(guest, "google",
				idToken(KEY, "https://attacker.example", "google-client", "g-bad",
						claims -> claims.claim("nonce", nonce(guest)))))
			.as("from another issuer")
			.isEqualTo(401);
		assertThat(signInStatus(guest, "google", googleToken(guest, "g-bad",
				claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(3600))))))
			.as("expired")
			.isEqualTo(401);
		assertThat(signInStatus(guest, "google", "not-a-jwt")).as("malformed").isEqualTo(401);
		assertThat(signInStatus(guest, "github", googleToken(guest, "g-bad", claims -> {}))).as("unknown provider")
			.isEqualTo(404);
		assertThat(me(guest)).containsEntry("linked", false);
	}

	@Test
	void idTokensWithoutANonceIssuedToTheGuestAreRejected() {
		String guest = guestToken();
		String other = guestToken();

		assertThat(signInStatus(guest, "google",
				idToken(KEY, "https://accounts.google.com", "google-client", "g-nonce", claims -> {})))
			.as("no nonce")
			.isEqualTo(401);
		assertThat(signInStatus(guest, "google", googleTokenWithNonce("g-nonce", "made-up")))
			.as("a nonce the server never issued")
			.isEqualTo(401);
		assertThat(signInStatus(guest, "google", googleTokenWithNonce("g-nonce", nonce(other))))
			.as("a nonce issued to another guest")
			.isEqualTo(401);
		assertThat(me(guest)).containsEntry("linked", false);
	}

	@Test
	void aNonceSignsInOnlyOnce() {
		String account = googleAccount("g-once");
		String token = appleToken(account, "a-once");

		assertThat(signInStatus(account, "apple", token)).as("refused, which still spends the nonce").isEqualTo(409);
		assertThat(signInStatus(account, "apple", token)).isEqualTo(401);
	}

	@Test
	void expiredNoncesAreRejected() {
		String guest = guestToken();
		String nonce = nonce(guest);
		jdbc.update("update sign_in_nonces set expires_at = now() - interval '1 second'");

		assertThat(signInStatus(guest, "google", googleTokenWithNonce("g-stale-nonce", nonce))).isEqualTo(401);
	}

	@Test
	void onlyTheNewestFewNoncesStayLive() {
		String guest = guestToken();
		String oldest = nonce(guest);
		for (int i = 0; i < 4; i++) {
			nonce(guest);
		}

		assertThat(signInStatus(guest, "google", googleTokenWithNonce("g-crowded", oldest))).isEqualTo(401);
	}

	@Test
	void aNativeAppNonceArrivesAsItsSha256Hash() throws Exception {
		// Sign in with Apple on iOS takes SHA-256(nonce) and puts that hash in the ID token.
		String guest = guestToken();
		String hashed = HexFormat.of()
			.formatHex(MessageDigest.getInstance("SHA-256").digest(nonce(guest).getBytes(StandardCharsets.UTF_8)));

		String account = signIn(guest, "apple", idToken(KEY, "https://appleid.apple.com", "apple-client", "a-native",
				claims -> claims.claim("nonce", hashed)));

		assertThat(me(account)).containsEntry("linked", true);
	}

	private String googleAccount(String subject) {
		String guest = guestToken();
		return signIn(guest, "google", googleToken(guest, subject, claims -> {}));
	}

	private String googleTokenWithNonce(String subject, String nonce) {
		return idToken(KEY, "https://accounts.google.com", "google-client", subject,
				claims -> claims.claim("nonce", nonce));
	}

	/** A Google ID token carrying a nonce freshly issued to {@code bearer}. */
	private String googleToken(String bearer, String subject, Consumer<JWTClaimsSet.Builder> customize) {
		String nonce = nonce(bearer);
		return idToken(KEY, "https://accounts.google.com", "google-client", subject, claims -> {
			claims.claim("nonce", nonce);
			customize.accept(claims);
		});
	}

	private String appleToken(String bearer, String subject) {
		String nonce = nonce(bearer);
		return idToken(KEY, "https://appleid.apple.com", "apple-client", subject,
				claims -> claims.claim("nonce", nonce));
	}

	private String nonce(String bearer) {
		return client().post()
			.uri("/v1/sign-in-nonces")
			.header("Authorization", "Bearer " + bearer)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("nonce");
	}

	private static String idToken(RSAKey key, String issuer, String audience, String subject,
			Consumer<JWTClaimsSet.Builder> customize) {
		JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().issuer(issuer)
			.audience(audience)
			.subject(subject)
			.issueTime(new Date())
			.expirationTime(Date.from(Instant.now().plusSeconds(300)));
		customize.accept(claims);
		try {
			SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
					claims.build());
			jwt.sign(new RSASSASigner(key));
			return jwt.serialize();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private String guestToken() {
		return client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
	}

	private String signIn(String bearer, String provider, String idToken) {
		return client().post()
			.uri("/v1/sessions/" + provider)
			.header("Authorization", "Bearer " + bearer)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("idToken", idToken))
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
	}

	private int signInStatus(String bearer, String provider, String idToken) {
		return client().post()
			.uri("/v1/sessions/" + provider)
			.header("Authorization", "Bearer " + bearer)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("idToken", idToken))
			.exchange((req, res) -> res.getStatusCode().value());
	}

	private Map<String, Object> me(String bearer) {
		return client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + bearer)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private int meStatus(String bearer) {
		return client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + bearer)
			.exchange((req, res) -> res.getStatusCode().value());
	}

	private int logout(String bearer) {
		return client().post()
			.uri("/v1/logout")
			.header("Authorization", "Bearer " + bearer)
			.exchange((req, res) -> res.getStatusCode().value());
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

	private static RSAKey generateKey() {
		try {
			return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static HttpServer serveJwks() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
			byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
			server.createContext("/jwks", exchange -> {
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.start();
			return server;
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

}

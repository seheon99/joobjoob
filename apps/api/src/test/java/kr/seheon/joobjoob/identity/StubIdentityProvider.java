package kr.seheon.joobjoob.identity;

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
import java.util.UUID;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * Stands in for Google's and Apple's JWKS: one key it publishes ({@link #KEY}) and one it doesn't ({@link #OTHER_KEY}).
 * Client IDs are {@code google-client} and {@code apple-client}.
 */
final class StubIdentityProvider {

	static final RSAKey KEY = generateKey();

	static final RSAKey OTHER_KEY = generateKey();

	private static final HttpServer JWKS = serveJwks();

	private StubIdentityProvider() {
	}

	static void register(DynamicPropertyRegistry registry) {
		String jwks = "http://localhost:" + JWKS.getAddress().getPort() + "/jwks";
		registry.add("joobjoob.identity.providers.google.jwk-set-uri", () -> jwks);
		registry.add("joobjoob.identity.providers.google.audiences", () -> "google-client,google-ios-client");
		registry.add("joobjoob.identity.providers.apple.jwk-set-uri", () -> jwks);
		registry.add("joobjoob.identity.providers.apple.audiences", () -> "apple-client");
	}

	static String sign(RSAKey key, JWTClaimsSet claims) {
		try {
			SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
					claims);
			jwt.sign(new RSASSASigner(key));
			return jwt.serialize();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static RSAKey generateKey() {
		try {
			return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	// Lives for the whole test JVM, shared by every test class that signs tokens.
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
			server.setExecutor(null);
			server.start();
			return server;
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

}

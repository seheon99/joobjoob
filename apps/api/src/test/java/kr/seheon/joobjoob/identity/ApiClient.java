package kr.seheon.joobjoob.identity;

import com.nimbusds.jwt.JWTClaimsSet;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** The API as a client sees it, for sign-in tests. */
final class ApiClient {

	private static final ParameterizedTypeReference<Map<String, Object>> OBJECT = new ParameterizedTypeReference<>() {};

	record Response(int status, Map<String, Object> body, int retryAfter) {

		String token() {
			return (String) body.get("token");
		}

	}

	private final RestClient client;

	ApiClient(int port) {
		// The default client would wait out Retry-After and retry a 429 or 503 by itself.
		client = RestClient.builder()
			.requestFactory(new JdkClientHttpRequestFactory())
			.baseUrl("http://localhost:" + port)
			.build();
	}

	String guestToken() {
		return (String) exchange(HttpMethod.POST, null, "/v1/guest-tokens", null).body().get("token");
	}

	Response post(String bearer, String path, Map<String, ?> body) {
		return exchange(HttpMethod.POST, bearer, path, body);
	}

	Response requestMail(String bearer, String email) {
		return post(bearer, "/v1/sign-in-emails", Map.of("email", email));
	}

	Response signIn(String bearer, Map<String, String> proof) {
		return post(bearer, "/v1/sessions/email", proof);
	}

	Map<String, Object> me(String bearer) {
		return exchange(HttpMethod.GET, bearer, "/v1/me", null).body();
	}

	int status(String bearer) {
		return exchange(HttpMethod.GET, bearer, "/v1/me", null).status();
	}

	@SuppressWarnings("unchecked")
	List<Map<String, Object>> identities(String bearer) {
		return (List<Map<String, Object>>) exchange(HttpMethod.GET, bearer, "/v1/identities", null).body()
			.get("identities");
	}

	int unlink(String bearer, Object identity) {
		return exchange(HttpMethod.DELETE, bearer, "/v1/identities/" + identity, null).status();
	}

	/** A Google account under {@code subject}, signed in from a new guest. */
	String googleAccount(String subject, String email) {
		String guest = guestToken();
		return post(guest, "/v1/sessions/google", Map.of("idToken", googleToken(guest, subject, email))).token();
	}

	int linkGoogle(String bearer, String subject) {
		return post(bearer, "/v1/identities/social/google", Map.of("idToken", googleToken(bearer, subject, null))).status();
	}

	private String googleToken(String bearer, String subject, String email) {
		String nonce = (String) post(bearer, "/v1/sign-in-nonces", Map.of()).body().get("nonce");
		JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().issuer("https://accounts.google.com")
			.audience("google-client")
			.subject(subject)
			.issueTime(new Date())
			.expirationTime(Date.from(Instant.now().plusSeconds(300)))
			.claim("nonce", nonce);
		if (email != null) {
			claims.claim("email", email);
		}
		return StubIdentityProvider.sign(StubIdentityProvider.KEY, claims.build());
	}

	private Response exchange(HttpMethod method, String bearer, String path, Object body) {
		var request = client.method(method).uri(path);
		if (bearer != null) {
			request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
		}
		if (body != null) {
			request.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return request.exchange((sent, response) -> {
			int status = response.getStatusCode().value();
			String retryAfter = response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER);
			MediaType type = response.getHeaders().getContentType();
			Map<String, Object> read = type != null && type.getSubtype().endsWith("json") ? response.bodyTo(OBJECT)
					: Map.of();
			return new Response(status, read, retryAfter == null ? 0 : Integer.parseInt(retryAfter));
		});
	}

}

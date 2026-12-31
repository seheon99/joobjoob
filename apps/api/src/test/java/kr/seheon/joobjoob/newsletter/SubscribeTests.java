package kr.seheon.joobjoob.newsletter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import kr.seheon.joobjoob.StalwartAdmin;
import kr.seheon.joobjoob.StalwartTestConfiguration;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import kr.seheon.joobjoob.newsletter.internal.StaleCheck;
import kr.seheon.joobjoob.rss.PublicWeb;
import org.apache.hc.client5.http.DnsResolver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** Seam 2: subscribing to catalog newsletters whose signup and confirm endpoints are a local stub HTTP server. */
@ExtendWith(OutputCaptureExtension.class)
@Import({ TestcontainersConfiguration.class, StalwartTestConfiguration.class, SubscribeTests.Stubs.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SubscribeTests {

	private static final Duration WAIT = Duration.ofSeconds(20);

	/** Every request the stub received, as "METHOD host path?query body". */
	static final List<String> REQUESTS = new CopyOnWriteArrayList<>();

	static final HttpServer STUB = startStub();

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StalwartAdmin stalwart;

	@Autowired
	StaleCheck staleCheck;

	@AfterAll
	static void stopStub() {
		STUB.stop(0);
	}

	@Test
	void theCatalogListsEveryNewsletterBean() {
		var user = userWithAddress("Reader");

		assertThat(catalog(user)).extracting(n -> n.get("id"))
			.contains("geeknews-weekly", "stub-weekly", "stub-captcha");
		assertThat(entry(user, "stub-weekly")).containsEntry("name", "Stub stub-weekly")
			.containsEntry("description", "A newsletter served by the stub HTTP server.")
			.containsEntry("signupUrl", "http://newsletter.test/signup/stub-weekly")
			.containsEntry("state", null);
	}

	@Test
	void anAutomaticSubscriptionIsConfirmedAndBecomesActiveOnTheFirstLetter() {
		var user = userWithAddress("Reader");

		Map<String, Object> subscribed = subscribe(user, "stub-weekly");

		assertThat(subscribed).containsEntry("state", "CONFIRMING").containsEntry("signup", null);
		assertThat(requests(user)).containsExactly(
				"POST newsletter.test /signup/stub-weekly email=" + user.address() + "&name=Reader");

		String token = UUID.randomUUID().toString();
		deliver(user, "stub-weekly", "Confirm your subscription",
				"<a href=\"http://newsletter.test/confirm?t=" + token + "\">Confirm</a>");
		await().atMost(WAIT).until(() -> REQUESTS.contains("GET newsletter.test /confirm?t=" + token + " "));
		await().atMost(WAIT).until(() -> inMailbox(user, "Processed") == 1);
		assertThat(mails(user)).isEmpty();
		assertThat(entry(user, "stub-weekly")).containsEntry("state", "CONFIRMING");

		deliver(user, "stub-weekly", "Stub Weekly #1", "<a href=\"https://example.org/one\">One</a>");
		await().atMost(WAIT).until(() -> feed(user).size() == 1);
		assertThat(entry(user, "stub-weekly")).containsEntry("state", "ACTIVE");
	}

	@Test
	void aConfirmLinkOnAnotherHostIsNeverFollowedAndNeedsAction() {
		for (String link : List.of("http://evil.test/confirm", "http://newsletter.test/redirect-to-evil",
				"http://localhost/confirm")) {
			var user = userWithAddress("Reader");
			subscribe(user, "stub-weekly");

			deliver(user, "stub-weekly", "Confirm your subscription", "<a href=\"" + link + "\">Confirm</a>");

			await().atMost(WAIT).until(() -> mails(user).size() == 1);
			assertThat(entry(user, "stub-weekly")).containsEntry("state", "NEEDS_ACTION");
			assertThat(entry(user, "stub-weekly").get("signup")).isNotNull();
		}
		assertThat(REQUESTS).noneMatch(r -> r.contains(" evil.test ") || r.contains(" localhost "));
	}

	@Test
	void aFailedSubscriptionCanBeRetried() {
		var user = userWithAddress(null);
		subscribe(user, "stub-weekly");
		deliver(user, "stub-weekly", "Confirm your subscription", "<a href=\"http://evil.test/confirm\">Confirm</a>");
		await().atMost(WAIT).until(() -> "NEEDS_ACTION".equals(entry(user, "stub-weekly").get("state")));

		Map<String, Object> retried = subscribe(user, "stub-weekly");

		assertThat(retried).containsEntry("state", "CONFIRMING");
		assertThat(requests(user)).containsExactly("POST newsletter.test /signup/stub-weekly email=" + user.address(),
				"POST newsletter.test /signup/stub-weekly email=" + user.address());
	}

	@Test
	void aCaptchaNewsletterShowsTheManualSignupAndLaterMailFollowsThePipeline() {
		var user = userWithAddress("Reader");

		Map<String, Object> subscribed = subscribe(user, "stub-captcha");

		assertThat(subscribed).containsEntry("state", "NEEDS_ACTION")
			.containsEntry("signup", Map.of("url", "http://newsletter.test/signup/stub-captcha", "address",
					user.address(), "displayName", "Reader"));
		assertThat(requests(user)).isEmpty();

		String token = UUID.randomUUID().toString();
		deliver(user, "stub-captcha", "Confirm your subscription",
				"<a href=\"http://newsletter.test/confirm?t=" + token + "\">Confirm</a>");
		await().atMost(WAIT).until(() -> "CONFIRMING".equals(entry(user, "stub-captcha").get("state")));
		deliver(user, "stub-captcha", "Stub Captcha #1", "<a href=\"https://example.org/one\">One</a>");
		await().atMost(WAIT).until(() -> "ACTIVE".equals(entry(user, "stub-captcha").get("state")));
		assertThat(mails(user)).isEmpty();
	}

	@Test
	void theSubscriptionListShowsStateLatestLetterAndActions() {
		var user = userWithAddress("Reader");
		subscribe(user, "stub-captcha");

		assertThat(subscription(user, "stub-captcha")).containsEntry("kind", "NEWSLETTER")
			.containsEntry("name", "Stub stub-captcha")
			.containsEntry("state", "NEEDS_ACTION")
			.containsEntry("latestLetterAt", null)
			.containsEntry("unsubscribeUrl", null)
			.containsEntry("actions", List.of("RETRY"));
		assertThat(subscription(user, "stub-captcha").get("signup")).isNotNull();
		assertThat(subscriptions(user)).extracting(s -> s.get("newsletterId")).containsExactly("stub-captcha");

		deliver(user, "stub-captcha", "Stub Captcha #1", "<a href=\"https://example.org/one\">One</a>",
				"List-Unsubscribe: <mailto:leave@newsletter.test>,\n <https://newsletter.test/unsubscribe/1>\n");
		await().atMost(WAIT).until(() -> "ACTIVE".equals(subscription(user, "stub-captcha").get("state")));
		assertThat(subscription(user, "stub-captcha")).containsEntry("unsubscribeUrl",
				"https://newsletter.test/unsubscribe/1")
			.containsEntry("actions", List.of("UNSUBSCRIBE"));
		assertThat(subscription(user, "stub-captcha").get("latestLetterAt")).isNotNull();

		deliver(user, "stub-captcha", "Stub Captcha #2", "<a href=\"https://example.org/two\">Two</a>",
				"List-Unsubscribe: <https://newsletter.test/unsubscribe/2>\n");
		await().atMost(WAIT).until(() -> "https://newsletter.test/unsubscribe/2"
			.equals(subscription(user, "stub-captcha").get("unsubscribeUrl")));

		deliver(user, "stub-captcha", "Stub Captcha #3", "<a href=\"https://example.org/three\">Three</a>",
				"List-Unsubscribe: <javascript:alert(1)>\n");
		await().atMost(WAIT).until(() -> feed(user).size() == 3);
		assertThat(subscription(user, "stub-captcha")).containsEntry("unsubscribeUrl",
				"https://newsletter.test/unsubscribe/2");
	}

	@Test
	void noLetterForTwiceTheIntervalMakesASubscriptionStaleWithOneLogLine(CapturedOutput output) {
		var user = userWithAddress("Reader");
		subscribe(user, "stub-captcha");
		deliver(user, "stub-captcha", "Stub Captcha #1", "<a href=\"https://example.org/one\">One</a>");
		await().atMost(WAIT).until(() -> "ACTIVE".equals(subscription(user, "stub-captcha").get("state")));
		staleCheck.run();
		assertThat(subscription(user, "stub-captcha")).containsEntry("state", "ACTIVE");

		// The stub is weekly: 15 days without a letter is past twice its interval.
		jdbc.update("""
				update newsletter_subscriptions set last_letter_at = now() - interval '15 days',
				    confirming_at = now() - interval '15 days', active_at = now() - interval '15 days'
				where user_id = ?""", id(user));
		staleCheck.run();
		staleCheck.run();

		assertThat(subscription(user, "stub-captcha")).containsEntry("state", "STALE")
			.containsEntry("actions", List.of("RETRY"));
		assertThat(output.getAll().lines().filter(line -> line.contains("event=newsletter_subscription_stale")
				&& line.contains("newsletter=stub-captcha"))).hasSize(1);
	}

	@Test
	void aLetterThatFailsParsingDoesNotKeepASubscriptionFromGoingStale() {
		var user = userWithAddress("Reader");
		subscribe(user, "stub-captcha");
		deliver(user, "stub-captcha", "Stub Captcha #1", "<a href=\"https://example.org/one\">One</a>");
		await().atMost(WAIT).until(() -> "ACTIVE".equals(subscription(user, "stub-captcha").get("state")));
		jdbc.update("""
				update newsletter_subscriptions set last_letter_at = now() - interval '15 days',
				    confirming_at = now() - interval '15 days', active_at = now() - interval '15 days'
				where user_id = ?""", id(user));

		deliver(user, "stub-captcha", "Stub Captcha #2", "<p>No links, so the parser finds nothing.</p>");
		// The status lands at commit, unlike the move to Failed in Stalwart, which happens inside the transaction.
		await().atMost(WAIT).until(() -> jdbc.queryForList("""
				select m.processing_status from mails m join personal_addresses p on p.id = m.personal_address_id
				where p.user_id = ? and m.subject = 'Stub Captcha #2'""", String.class, id(user))
			.contains("failed"));
		staleCheck.run();

		assertThat(subscription(user, "stub-captcha")).containsEntry("state", "STALE");
	}

	@Test
	void aConfirmationThatCannotBeFollowedLeavesAnActiveSubscriptionActive() {
		var user = userWithAddress("Reader");
		subscribe(user, "stub-captcha");
		deliver(user, "stub-captcha", "Stub Captcha #1", "<a href=\"https://example.org/one\">One</a>");
		await().atMost(WAIT).until(() -> "ACTIVE".equals(subscription(user, "stub-captcha").get("state")));

		deliver(user, "stub-captcha", "Confirm your subscription", "<a href=\"http://evil.test/confirm\">Confirm</a>");
		await().atMost(WAIT).until(() -> mails(user).size() == 1);

		assertThat(subscription(user, "stub-captcha")).containsEntry("state", "ACTIVE").containsEntry("lastError", null);
	}

	@Test
	void anUnsubscribedSubscriptionComesBackWithTheNextLetterKeepingDiscardedArticles() {
		var user = userWithAddress("Reader");
		subscribe(user, "stub-captcha");
		deliver(user, "stub-captcha", "Stub Captcha #1", "<a href=\"https://example.org/one\">One</a>",
				"List-Unsubscribe: <https://newsletter.test/unsubscribe/1>\n");
		await().atMost(WAIT).until(() -> feed(user).size() == 1);
		jdbc.update("update user_article_states set state = 'discarded', decided_at = now() where user_id = ?",
				id(user));

		Map<String, Object> unsubscribed = unsubscribe(user, "stub-captcha");

		assertThat(unsubscribed).containsEntry("kind", "NEWSLETTER").containsEntry("state", "UNSUBSCRIBED").containsEntry("actions", List.of("RETRY"));
		assertThat(subscription(user, "stub-captcha")).containsEntry("state", "UNSUBSCRIBED");

		deliver(user, "stub-captcha", "Stub Captcha #2", "<a href=\"https://example.org/two\">Two</a>");
		await().atMost(WAIT).until(() -> "ACTIVE".equals(subscription(user, "stub-captcha").get("state")));
		assertThat(feed(user)).extracting(a -> a.get("title")).containsExactly("Two");
	}

	@Test
	void reprocessingALetterFromBeforeUnsubscribingKeepsTheSubscriptionUnsubscribed() throws InterruptedException {
		var user = userWithAddress("Reader");
		subscribe(user, "stub-captcha");
		deliver(user, "stub-captcha", "Stub Captcha #1", "<a href=\"https://example.org/one\">One</a>");
		await().atMost(WAIT).until(() -> "ACTIVE".equals(subscription(user, "stub-captcha").get("state")));
		// Received times are whole seconds and a tie counts as after, so the unsubscribe lands in a later second.
		Thread.sleep(1100);
		unsubscribe(user, "stub-captcha");

		String letter = jdbc.queryForObject("""
				select m.id::text from mails m join personal_addresses p on p.id = m.personal_address_id
				where p.user_id = ? and m.subject = 'Stub Captcha #1'""", String.class, id(user));
		client().post()
			.uri("/internal/reprocess")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("mails", List.of(letter)))
			.retrieve()
			.toBodilessEntity();

		assertThat(subscription(user, "stub-captcha")).containsEntry("state", "UNSUBSCRIBED");
	}

	@Test
	void onlyAnExistingSubscriptionCanBeMarkedUnsubscribed() {
		var user = userWithAddress("Reader");
		assertThatThrownBy(() -> unsubscribe(user, "stub-weekly"))
			.isInstanceOfSatisfying(HttpClientErrorException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
	}

	@Test
	void subscribingNeedsAnAddressAndACatalogNewsletter() {
		String guest = token();
		assertThatThrownBy(() -> subscribe(new User(guest, null), "stub-weekly"))
			.isInstanceOfSatisfying(HttpClientErrorException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(403));

		var user = userWithAddress("Reader");
		assertThatThrownBy(() -> subscribe(user, "no-such-newsletter"))
			.isInstanceOfSatisfying(HttpClientErrorException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
	}

	private void deliver(User user, String newsletter, String subject, String html) {
		deliver(user, newsletter, subject, html, "");
	}

	/** {@code headers} are extra header lines, each ending in a newline. */
	private void deliver(User user, String newsletter, String subject, String html, String headers) {
		stalwart.deliverRaw(user.address(), newsletter + "@newsletter.test", """
				From: %1$s@newsletter.test
				To: %2$s
				Subject: %3$s
				Message-ID: <%4$s@newsletter.test>
				List-Id: Stub <%1$s.newsletter.test>
				%6$sMIME-Version: 1.0
				Content-Type: text/html; charset=utf-8

				<html><body>%5$s</body></html>
				""".formatted(newsletter, user.address(), subject, UUID.randomUUID(), html, headers));
	}

	private static List<String> requests(User user) {
		String encoded = URLEncoder.encode(user.address(), StandardCharsets.UTF_8);
		return REQUESTS.stream()
			.filter(r -> r.contains(encoded) || r.contains(user.address()))
			.map(r -> URLDecoder.decode(r, StandardCharsets.UTF_8))
			.toList();
	}

	private int inMailbox(User user, String name) {
		String account = stalwart.account(user.handle()).path("id").asString();
		String mailbox = stalwart.jmap("""
				[["Mailbox/query",{"accountId":"%s","filter":{"name":"%s"}},"0"]]""".formatted(account, name))
			.at("/0/1/ids/0")
			.asString(null);
		if (mailbox == null) {
			return 0;
		}
		return stalwart.jmap("""
				[["Email/query",{"accountId":"%s","filter":{"inMailbox":"%s"}},"0"]]""".formatted(account, mailbox))
			.at("/0/1/ids")
			.size();
	}

	private record User(String token, String address) {

		String handle() {
			return address.substring(0, address.indexOf('@'));
		}

	}

	private String token() {
		return client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
	}

	private User userWithAddress(String displayName) {
		String token = token();
		Object id = client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {})
			.get("id");
		jdbc.update("update users set linked_at = now() where id = ?", id);
		String front = "s" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
		Map<String, Object> request = new java.util.HashMap<>();
		request.put("handle", front);
		if (displayName != null) {
			request.put("displayName", displayName);
		}
		Map<String, Object> issued = client().post()
			.uri("/v1/address")
			.header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(request)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return new User(token, (String) issued.get("address"));
	}

	private Map<String, Object> subscribe(User user, String newsletter) {
		return client().post()
			.uri("/v1/newsletter-subscriptions")
			.header("Authorization", "Bearer " + user.token())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("newsletterId", newsletter))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private Map<String, Object> unsubscribe(User user, String newsletter) {
		return client().post()
			.uri("/v1/newsletter-subscriptions/{id}/unsubscribed", newsletter)
			.header("Authorization", "Bearer " + user.token())
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private Map<String, Object> subscription(User user, String newsletter) {
		return subscriptions(user).stream()
			.filter(s -> newsletter.equals(s.get("newsletterId")))
			.findFirst()
			.orElseThrow();
	}

	private List<Map<String, Object>> subscriptions(User user) {
		return list(user, "/v1/subscriptions", "subscriptions");
	}

	private Long id(User user) {
		return ((Number) client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + user.token())
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {})
			.get("id")).longValue();
	}

	private Map<String, Object> entry(User user, String newsletter) {
		return catalog(user).stream().filter(n -> newsletter.equals(n.get("id"))).findFirst().orElseThrow();
	}

	private List<Map<String, Object>> catalog(User user) {
		return list(user, "/v1/newsletters", "newsletters");
	}

	private List<Map<String, Object>> feed(User user) {
		return list(user, "/v1/feed", "articles");
	}

	private List<Map<String, Object>> mails(User user) {
		return list(user, "/v1/mail", "mails");
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> list(User user, String path, String key) {
		return (List<Map<String, Object>>) client().get()
			.uri(path)
			.header("Authorization", "Bearer " + user.token())
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {})
			.get(key);
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

	private static HttpServer startStub() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/", exchange -> {
				String host = exchange.getRequestHeaders().getFirst("Host").replaceFirst(":\\d+$", "");
				String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				REQUESTS.add(exchange.getRequestMethod() + " " + host + " " + exchange.getRequestURI() + " " + body);
				if (exchange.getRequestURI().getPath().equals("/redirect-to-evil")) {
					exchange.getResponseHeaders().add("Location", "http://evil.test/confirm");
					exchange.sendResponseHeaders(302, -1);
				}
				else {
					exchange.sendResponseHeaders(200, -1);
				}
				exchange.close();
			});
			server.start();
			return server;
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * The two stub newsletters, and DNS that routes the stub hosts to the loopback stub, so a request that reaches
	 * the network on any of them is recorded. Every other host is unknown.
	 */
	@TestConfiguration(proxyBeanMethods = false)
	static class Stubs {

		private static final Set<String> STUB_HOSTS = Set.of("newsletter.test", "evil.test", "localhost");

		@Bean
		NewsletterSource stubWeekly(PublicWeb web) {
			return new StubNewsletter("stub-weekly", false, web);
		}

		@Bean
		NewsletterSource stubCaptcha(PublicWeb web) {
			return new StubNewsletter("stub-captcha", true, web);
		}

		@Bean
		@Primary
		DnsResolver stubDnsResolver() {
			return new DnsResolver() {

				@Override
				public List<InetSocketAddress> resolve(String host, int port) throws UnknownHostException {
					if (!STUB_HOSTS.contains(host)) {
						throw new UnknownHostException(host);
					}
					return List.of(new InetSocketAddress(InetAddress.getLoopbackAddress(), STUB.getAddress().getPort()));
				}

				@Override
				public InetAddress[] resolve(String host) throws UnknownHostException {
					if (!STUB_HOSTS.contains(host)) {
						throw new UnknownHostException(host);
					}
					return new InetAddress[] { InetAddress.getLoopbackAddress() };
				}

				@Override
				public String resolveCanonicalHostname(String host) {
					return host;
				}

			};
		}

	}

}

package kr.seheon.joobjoob.rss.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import kr.seheon.joobjoob.feed.Inflow;
import org.apache.hc.client5.http.DnsResolver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;

@Import({ TestcontainersConfiguration.class, RssSubscriptionTests.StubDns.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "joobjoob.rss.collect-interval=P1D")
class RssSubscriptionTests {

	static final String RSS = """
			<?xml version="1.0" encoding="UTF-8"?>
			<rss version="2.0"><channel><title>Stub &amp; Feed</title>
			<item><title>Older</title><link>https://example.org/older</link><description>&lt;p&gt;Old &lt;b&gt;news&lt;/b&gt;&lt;/p&gt;</description>
			<pubDate>Mon, 01 Jun 2026 09:00:00 GMT</pubDate></item>
			<item><title>Newer</title><link>/newer</link><guid>newer-guid</guid><pubDate>Tue, 02 Jun 2026 09:00:00 +0900</pubDate></item>
			<item><title>No link</title></item>
			</channel></rss>
			""";

	private static final AtomicReference<StubResponse> PERIODIC = new AtomicReference<>(StubResponse.ok(RSS));

	private static final AtomicInteger PERIODIC_REQUESTS = new AtomicInteger();

	static final HttpServer STUB = startStub();

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Inflow inflow;

	@AfterAll
	static void stopStub() {
		STUB.stop(0);
	}

	@Autowired
	RssCollection collection;

	@Test
	void periodicCollectionDeliversNewArticlesToActiveSubscribersAndPreservesDecisions() {
		String url = "http://feed.test/periodic.xml";
		jdbc.update("insert into rss_feeds (title, feed_url) values ('Periodic', ?)", url);
		String first = issueToken();
		String second = issueToken();
		String outsider = issueToken();
		subscribe(first, url);
		subscribe(second, url, 0);
		Object picked = feed(first).getFirst().get("id");
		client().put()
			.uri("/v1/articles/{id}/state", picked)
			.header("Authorization", "Bearer " + first)
			.body(Map.of("state", "PICKED"))
			.retrieve()
			.toBodilessEntity();
		jdbc.update("update user_article_states set read_at = now() where article_id = ? and state = 'picked'",
				UUID.fromString(picked.toString()));

		PERIODIC.set(StubResponse.ok(withArticle("Fresh")));
		collection.run();
		assertThat(feed(first)).extracting(a -> a.get("title")).containsExactly("Fresh", "Older");
		assertThat(feed(second)).extracting(a -> a.get("title")).containsExactly("Fresh");
		assertThat(feed(outsider)).isEmpty();
		var received = feed(second);

		collection.run();
		assertThat(feed(second)).isEqualTo(received);
		assertThat(feed(first)).extracting(a -> a.get("title")).containsExactly("Fresh", "Older");

		PERIODIC.set(StubResponse.ok("<html>unavailable</html>"));
		collection.run();
		PERIODIC.set(StubResponse.redirect("http://internal.test/feed.xml"));
		collection.run();
		assertThat(feed(second)).isEqualTo(received);
		var library = client().get()
			.uri("/v1/library")
			.header("Authorization", "Bearer " + first)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, List<Map<String, Object>>>>() {});
		assertThat(library.get("read")).extracting(article -> article.get("id")).containsExactly(picked);

		Object feedId = rssSubscriptions(first).getFirst().get("id");
		unsubscribe(first, feedId);
		PERIODIC.set(StubResponse.ok(withArticle("Later")));
		collection.run();
		assertThat(feed(first)).isEmpty();
		assertThat(feed(second)).extracting(a -> a.get("title")).containsExactly("Later", "Fresh");

		subscribe(first, url, 0);
		collection.run();
		assertThat(feed(first)).extracting(a -> a.get("title")).containsExactly("Fresh", "Older");

		PERIODIC.set(StubResponse.ok(withArticle("Transient")));
		subscribe(outsider, url, 0);
		PERIODIC.set(StubResponse.ok(RSS));
		collection.run();
		assertThat(feed(second)).extracting(a -> a.get("title")).containsExactly("Transient", "Later", "Fresh");
		assertThat(feed(outsider)).isEmpty();

		unsubscribe(first, feedId);
		unsubscribe(second, feedId);
		unsubscribe(outsider, feedId);
		int requests = PERIODIC_REQUESTS.get();
		collection.run();
		assertThat(PERIODIC_REQUESTS.get()).isEqualTo(requests);
	}

	@Test
	void collectionWaitsForAnActiveSubscriptionButSkipsALockedInactiveSubscription() throws Exception {
		String url = "http://feed.test/periodic.xml?test=subscription-locks";
		jdbc.update("insert into rss_feeds (title, feed_url) values ('Subscription locks', ?)", url);
		PERIODIC.set(StubResponse.ok(RSS));
		String active = issueToken();
		String inactive = issueToken();
		subscribe(active, url, 0);
		subscribe(inactive, url, 0);
		UUID feedId = UUID.fromString(rssSubscriptions(inactive).getFirst().get("id").toString());
		unsubscribe(inactive, feedId);
		CompletableFuture<Void> collectionRun = null;
		try (var connection = jdbc.getDataSource().getConnection();
				var lockSubscription = connection.prepareStatement("""
						select pg_backend_pid() from rss_subscriptions
						where feed_id = ? and (unsubscribed_at is null) = ?
						for update
						""")) {
			connection.setAutoCommit(false);
			lockSubscription.setObject(1, feedId);
			lockSubscription.setBoolean(2, false);
			int blockerPid;
			try (var row = lockSubscription.executeQuery()) {
				assertThat(row.next()).isTrue();
				blockerPid = row.getInt(1);
			}
			var beforeActiveLock = connection.setSavepoint();
			lockSubscription.setBoolean(2, true);
			try (var row = lockSubscription.executeQuery()) {
				assertThat(row.next()).isTrue();
			}

			PERIODIC.set(StubResponse.ok(withArticle("Fresh")));
			collectionRun = CompletableFuture.runAsync(collection::run);
			await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
					select exists (select 1 from pg_stat_activity where ? = any(pg_blocking_pids(pid)))
					""", Boolean.class, blockerPid));
			assertThat(feed(active)).isEmpty();

			// Release the active row while the inactive row remains locked.
			connection.rollback(beforeActiveLock);
			collectionRun.get(10, TimeUnit.SECONDS);
			assertThat(feed(active)).extracting(article -> article.get("title")).containsExactly("Fresh");
			assertThat(feed(inactive)).isEmpty();
			connection.rollback();
		}
		finally {
			if (collectionRun != null) {
				collectionRun.get(10, TimeUnit.SECONDS);
			}
			unsubscribe(active, feedId);
			PERIODIC.set(StubResponse.ok(RSS));
		}
	}

	private static String withArticle(String title) {
		return RSS.replace("</channel>", "<item><title>" + title + "</title><link>/" + title
				+ "</link></item></channel>");
	}

	@Test
	void subscribingImportsTheFeedIntoOnlyTheSubscribersFeed() {
		String reader = issueToken();
		String other = issueToken();

		Map<String, Object> subscription = subscribe(reader, "http://feed.test/feed.xml#top");
		assertThat(subscription).containsEntry("url", "http://feed.test/feed.xml").containsEntry("title", "Stub & Feed");

		List<Map<String, Object>> articles = feed(reader);
		assertThat(articles).extracting(a -> a.get("title")).containsExactly("Newer", "Older");
		assertThat(articles).extracting(a -> a.get("url"))
			.containsExactly("http://feed.test/newer", "https://example.org/older");
		assertThat(articles.get(1)).containsEntry("summary", "Old news")
			.containsEntry("publishedAt", "2026-06-01T09:00:00Z")
			.containsEntry("source", Map.of("kind", "rss", "title", "Stub & Feed", "feedId", rssSubscriptions(reader).getFirst().get("id")));
		assertThat(feed(other)).isEmpty();

		subscribe(reader, "http://feed.test/feed.xml", 0);
		assertThat(feed(reader)).hasSize(2);

		subscribe(other, "http://feed.test/feed.xml");
		assertThat(feed(other)).extracting(a -> a.get("title")).containsExactly("Newer", "Older");
		assertThat(feed(reader)).hasSize(2);

		String follower = issueToken();
		subscribe(follower, "http://feed.test/moved");
		assertThat(feed(follower)).extracting(a -> a.get("url"))
			.containsExactly("http://feed.test/newer", "https://example.org/older");
	}

	@Test
	void catalogFeedArticlesAreSharedNotDuplicated() {
		jdbc.update("insert into rss_feeds (title, feed_url) values ('Catalog', 'http://feed.test/catalog.xml')");
		Integer shared = sharedArticles();
		String first = issueToken();
		String second = issueToken();

		subscribe(first, "http://feed.test/catalog.xml", 0);
		assertThat(feed(first)).isEmpty();
		assertThat(sharedArticles()).isEqualTo(shared + 2);
		unsubscribe(first, rssSubscriptions(first).getFirst().get("id"));

		subscribe(first, "http://feed.test/catalog.xml");
		subscribe(second, "http://feed.test/catalog.xml");
		subscribe(second, "http://feed.test/catalog.xml", 0);

		assertThat(feed(first)).hasSize(2);
		assertThat(feed(second)).hasSize(2);
		assertThat(sharedArticles()).isEqualTo(shared + 2);
	}

	@Test
	void unsubscribingHidesOnlyTheReadersReceivedArticlesUntilTheyResubscribe() {
		String url = "http://feed.test/visibility.xml";
		jdbc.update("insert into rss_feeds (title, feed_url) values ('Visibility', ?)", url);
		String reader = issueToken();
		String other = issueToken();
		subscribe(reader, url);
		subscribe(other, url);
		subscribe(reader, "http://feed.test/feed.xml");

		Object feedId = rssSubscriptions(other).getFirst().get("id");
		List<Map<String, Object>> shared = feed(other);
		assertThat(feed(reader)).containsAll(shared);
		unsubscribe(reader, feedId);

		assertThat(feed(reader)).hasSize(2).doesNotContainAnyElementsOf(shared);
		assertThat(feed(other)).isEqualTo(shared);

		subscribe(reader, url, 0);
		assertThat(feed(reader)).hasSize(4).containsAll(shared);
	}

	@Test
	void subscribingRequiresAnExplicitWholeArticleCount() {
		String url = "http://feed.test/feed.xml";
		String reader = issueToken();

		for (var body : List.of(Map.of("url", url), Map.of("url", url, "lookbackDays", 7),
				Map.of("url", url, "importCount", 2, "lookbackDays", 0),
				Map.of("url", url, "importCount", -1), Map.of("url", url, "importCount", 1.5))) {
			int status = client().post()
				.uri("/v1/rss-subscriptions")
				.header("Authorization", "Bearer " + reader)
				.body(body)
				.exchange((request, response) -> response.getStatusCode().value());
			assertThat(status).as("request %s", body).isEqualTo(400);
		}
		assertThat(rssSubscriptions(reader)).isEmpty();
	}

	@Test
	void countImportRejectsTooFewAvailableArticlesAndImportsTheNewest() {
		String url = "http://feed.test/feed.xml";
		String reader = issueToken();

		int staleStatus = client().post()
			.uri("/v1/rss-subscriptions")
			.header("Authorization", "Bearer " + reader)
			.body(Map.of("url", url, "importCount", 3))
			.exchange((request, response) -> response.getStatusCode().value());
		assertThat(staleStatus).isEqualTo(409);
		assertThat(rssSubscriptions(reader)).isEmpty();
		assertThat(feed(reader)).isEmpty();

		client().post()
			.uri("/v1/rss-subscriptions")
			.header("Authorization", "Bearer " + reader)
			.body(Map.of("url", url, "importCount", 1))
			.retrieve()
			.toBodilessEntity();
		assertThat(feed(reader)).extracting(article -> article.get("title")).containsExactly("Newer");
	}

	@Test
	void recommendedFeedsCanBePreviewedSubscribedAndUnsubscribed() {
		String url = "http://feed.test/recommended.xml";
		jdbc.update("insert into rss_feeds (title, feed_url, recommended) values ('Recommended', ?, true)", url);
		String reader = issueToken();
		String other = issueToken();
		var catalog = client().get()
			.uri("/v1/rss-catalog")
			.header("Authorization", "Bearer " + reader)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, List<Map<String, Object>>>>() {});
		assertThat(catalog.get("feeds")).extracting(feed -> feed.get("url")).contains(url);
		assertThat(rssSubscriptions(reader)).isEmpty();

		var preview = preview(reader, url);
		assertThat(preview).containsEntry("availableArticleCount", 2);
		assertThat(feed(reader)).isEmpty();

		Instant beforeImport = Instant.now();
		var me = client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + reader)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {});
		UUID readerId = UUID.fromString(me.get("id").toString());

		subscribe(reader, url, 0);
		assertThat(feed(reader)).isEmpty();
		var subscription = rssSubscriptions(reader).getFirst();
		assertThat(preview(reader, url)).containsEntry("subscribed", true).containsEntry("availableArticleCount", 0);
		int staleStatus = client().post()
			.uri("/v1/rss-subscriptions")
			.header("Authorization", "Bearer " + reader)
			.body(Map.of("url", url, "importCount", 1))
			.exchange((request, response) -> response.getStatusCode().value());
		assertThat(staleStatus).isEqualTo(409);
		unsubscribe(reader, subscription.get("id"));
		assertThat(rssSubscriptions(reader)).isEmpty();

		subscribe(reader, url, 1);
		assertThat(feed(reader)).extracting(article -> article.get("title")).containsExactly("Newer");
		Object discarded = feed(reader).getFirst().get("id");
		client().put()
			.uri("/v1/articles/{id}/state", discarded)
			.header("Authorization", "Bearer " + reader)
			.body(Map.of("state", "DISCARDED"))
			.retrieve()
			.toBodilessEntity();
		unsubscribe(other, subscription.get("id"));
		assertThat(rssSubscriptions(reader)).hasSize(1);
		unsubscribe(reader, subscription.get("id"));
		assertThat(rssSubscriptions(reader)).isEmpty();
		assertThat(feed(reader)).isEmpty();
		assertThat(preview(reader, url)).containsEntry("availableArticleCount", 1);
		subscribe(reader, url, 1);
		assertThat(feed(reader)).extracting(article -> article.get("title")).containsExactly("Older");
		var library = client().get()
			.uri("/v1/library")
			.header("Authorization", "Bearer " + reader)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, List<Map<String, Object>>>>() {});
		assertThat(library.get("discarded")).extracting(article -> article.get("id")).containsExactly(discarded);
		assertThat(inflow.count(readerId, beforeImport, Instant.now())).isEqualTo(2);
		assertThat(inflow.count(readerId, Instant.EPOCH, beforeImport)).isZero();
	}

	private Map<String, Object> preview(String token, String url) {
		return client().post()
			.uri("/v1/rss-subscriptions/preview")
			.header("Authorization", "Bearer " + token)
			.body(Map.of("url", url))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private void unsubscribe(String token, Object id) {
		client().delete()
			.uri("/v1/rss-subscriptions/{id}", id)
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.toBodilessEntity();
	}

	private Integer sharedArticles() {
		return jdbc.queryForObject("""
				select count(distinct o.article_id) from article_occurrences o
				join rss_snapshots s on s.id = o.snapshot_id
				join rss_feeds f on f.id = s.feed_id
				where f.feed_url = 'http://feed.test/catalog.xml'
				""", Integer.class);
	}

	@Test
	void urlsReachingNonPublicAddressesAreRejected() {
		String reader = issueToken();

		for (String url : List.of("http://127.0.0.1/feed.xml", "http://localhost/feed.xml",
				"http://feed.test/to-literal", "http://feed.test/to-internal", "http://internal.test/feed.xml",
				"http://feed.test:8080/feed.xml")) {
			assertThat(subscribeStatus(reader, url)).as(url).isEqualTo(400);
		}
		assertThat(feed(reader)).isEmpty();
		String detail = client().post()
			.uri("/v1/rss-subscriptions")
			.header("Authorization", "Bearer " + reader)
			.body(Map.of("url", "http://127.0.0.1/feed.xml"))
			.exchange((req, res) -> res.bodyTo(new ParameterizedTypeReference<Map<String, Object>>() {}))
			.get("detail")
			.toString();
		assertThat(detail).isEqualTo("올바른 HTTP 또는 HTTPS 피드 주소를 입력해 주세요.");
	}

	@Test
	void feedsThatCantBeReadAreRejectedWithoutSubscribing() {
		String reader = issueToken();

		assertThat(subscribeStatus(reader, "http://feed.test/not-a-feed")).isEqualTo(502);
		assertThat(subscribeStatus(reader, "http://feed.test/missing")).isEqualTo(502);
		assertThat(feed(reader)).isEmpty();
	}

	@Test
	void theCallerSeesOnlyTheirOwnRssSubscriptions() {
		String reader = issueToken();
		String other = issueToken();
		subscribe(reader, "http://feed.test/feed.xml");
		subscribe(reader, "http://feed.test/feed.xml", 0);

		List<Map<String, Object>> subscriptions = rssSubscriptions(reader);

		assertThat(subscriptions).singleElement().satisfies(s -> {
			assertThat(s).containsEntry("url", "http://feed.test/feed.xml").containsEntry("title", "Stub & Feed");
			assertThat(s.get("id")).asString().isNotBlank();
		});
		assertThat(rssSubscriptions(reader).getFirst().get("id")).isEqualTo(subscriptions.getFirst().get("id"));
		assertThat(rssSubscriptions(other)).isEmpty();
	}

	@Test
	void subscribingAnswersWithTheNewSubscriptionsId() {
		String reader = issueToken();

		var subscribed = subscribe(reader, "http://feed.test/feed.xml");

		assertThat(rssSubscriptions(reader)).singleElement()
			.satisfies(s -> assertThat(subscribed).containsEntry("id", s.get("id")));
		assertThat(subscribe(reader, "http://feed.test/feed.xml", 0))
			.as("an already subscribed feed answers with the same id")
			.containsEntry("id", subscribed.get("id"));
	}

	private List<Map<String, Object>> rssSubscriptions(String token) {
		Map<String, List<Map<String, Object>>> body = client().get()
			.uri("/v1/rss-subscriptions")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return body.get("subscriptions");
	}

	private Map<String, Object> subscribe(String token, String url) {
		return subscribe(token, url, 2);
	}

	private Map<String, Object> subscribe(String token, String url, int importCount) {
		return client().post()
			.uri("/v1/rss-subscriptions")
			.header("Authorization", "Bearer " + token)
			.body(Map.of("url", url, "importCount", importCount))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
	}

	private int subscribeStatus(String token, String url) {
		return client().post()
			.uri("/v1/rss-subscriptions")
			.header("Authorization", "Bearer " + token)
			.body(Map.of("url", url, "importCount", 0))
			.exchange((req, res) -> res.getStatusCode().value());
	}

	private List<Map<String, Object>> feed(String token) {
		Map<String, List<Map<String, Object>>> body = client().get()
			.uri("/v1/feed")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return body.get("articles");
	}

	private String issueToken() {
		return client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

	private static HttpServer startStub() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/", exchange -> {
				StubResponse response = switch (exchange.getRequestURI().getPath()) {
					case "/moved" -> StubResponse.redirect("/feed.xml");
					case "/to-literal" -> StubResponse.redirect("http://127.0.0.1/feed.xml");
					case "/to-internal" -> StubResponse.redirect("http://internal.test/feed.xml");
					case "/feed.xml", "/catalog.xml", "/visibility.xml" -> StubResponse.ok(RSS);
					case "/periodic.xml" -> {
						PERIODIC_REQUESTS.incrementAndGet();
						yield PERIODIC.get();
					}
					case "/recommended.xml" -> StubResponse.ok(RSS.replace("Tue, 02 Jun", "Thu, 04 Jun"));
					case "/not-a-feed" -> StubResponse.ok("<html><body>hello</body></html>");
					default -> new StubResponse(404, Map.of(), "");
				};
				response.headers().forEach(exchange.getResponseHeaders()::add);
				byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(response.status(), body.length == 0 ? -1 : body.length);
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

	private record StubResponse(int status, Map<String, String> headers, String body) {

		static StubResponse ok(String body) {
			return new StubResponse(200, Map.of(), body);
		}

		static StubResponse redirect(String location) {
			return new StubResponse(302, Map.of("Location", location), "");
		}

	}

	/** Routes feed.test to the loopback stub; every other host goes through the real public-address check. */
	@TestConfiguration(proxyBeanMethods = false)
	static class StubDns {

		@Bean
		@Primary
		DnsResolver stubDnsResolver() {
			PublicDnsResolver real = new PublicDnsResolver(host -> host.equals("internal.test")
					? new InetAddress[] { InetAddress.ofLiteral("10.0.0.1") } : InetAddress.getAllByName(host));
			return new DnsResolver() {

				@Override
				public List<InetSocketAddress> resolve(String host, int port) throws UnknownHostException {
					return host.equals("feed.test")
							? List.of(new InetSocketAddress(InetAddress.getLoopbackAddress(), STUB.getAddress().getPort()))
							: real.resolve(host, port);
				}

				@Override
				public InetAddress[] resolve(String host) throws UnknownHostException {
					return real.resolve(host);
				}

				@Override
				public String resolveCanonicalHostname(String host) throws UnknownHostException {
					return real.resolveCanonicalHostname(host);
				}

			};
		}

	}

}

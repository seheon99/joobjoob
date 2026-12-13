package kr.seheon.joobjoob.newsletter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.seheon.joobjoob.StalwartAdmin;
import kr.seheon.joobjoob.StalwartTestConfiguration;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import kr.seheon.joobjoob.feed.LetterArticle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/**
 * The operator reprocesses letters by hand through {@code POST /internal/reprocess}, after fixing a parser or adding a
 * newsletter; a withdrawn user's mail never becomes articles.
 */
@Import({ TestcontainersConfiguration.class, StalwartTestConfiguration.class, ReprocessingTests.Catalog.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReprocessingTests {

	private static final Duration WAIT = Duration.ofSeconds(20);

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	StalwartAdmin stalwart;

	@Autowired
	TrialNewsletter trial;

	@Test
	void aFailedLetterBecomesArticlesWhenReprocessedAfterAParserFix() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		String sender = sender();
		trial.add(sender, null);
		stalwart.deliver(user.address(), sender, sender + "-1", null, "Letter #1");
		await().atMost(WAIT).until(() -> inMailbox(user, "Failed") == 1);

		trial.add(sender, "Fixed");
		reprocess(mailFrom(sender));

		assertThat(feed(user)).extracting(article -> article.get("title")).containsExactly("Fixed 1", "Fixed 2");
		assertThat(inMailbox(user, "Processed")).isEqualTo(1);
		assertThat(inMailbox(user, "Failed")).isZero();
	}

	@Test
	void concurrentReprocessingOfOneLetterCreatesItsArticlesOnce() throws Exception {
		stalwart.spamScore(100);
		var user = userWithAddress();
		String sender = sender();
		trial.add(sender, null);
		stalwart.deliver(user.address(), sender, sender + "-1", null, "Letter #1");
		await().atMost(WAIT).until(() -> inMailbox(user, "Failed") == 1);

		trial.add(sender, "Race");
		String mail = mailFrom(sender);
		try (var pool = Executors.newFixedThreadPool(8)) {
			List<Future<Integer>> calls = new ArrayList<>();
			for (int i = 0; i < 8; i++) {
				calls.add(pool.submit(() -> client().post()
					.uri("/internal/reprocess")
					.contentType(MediaType.APPLICATION_JSON)
					.body(Map.of("mails", List.of(mail)))
					.exchange((request, response) -> response.getStatusCode().value())));
			}
			for (Future<Integer> call : calls) {
				assertThat(call.get()).isEqualTo(200);
			}
		}

		assertThat(feed(user)).extracting(article -> article.get("title")).containsExactly("Race 1", "Race 2");
	}

	@Test
	void heldMailBecomesArticlesWhenReprocessedOnceItsNewsletterJoinsTheCatalog() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		String sender = sender();
		stalwart.deliver(user.address(), sender, sender + "-1", null, "Letter #1");
		await().atMost(WAIT).until(() -> mails(user).size() == 1);
		assertThat(feed(user)).isEmpty();

		trial.add(sender, "Added");
		reprocess(mailFrom(sender));

		assertThat(feed(user)).extracting(article -> article.get("title")).containsExactly("Added 1", "Added 2");
		assertThat(mails(user)).isEmpty();
		assertThat(inMailbox(user, "Processed")).isEqualTo(1);
	}

	@Test
	void reprocessingRewritesOnlyArticlesThatAreStillReceived() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		String sender = sender();
		trial.add(sender, "Old");
		stalwart.deliver(user.address(), sender, sender + "-1", null, "Letter #1");
		await().atMost(WAIT).until(() -> feed(user).size() == 2);
		// Deciding has no /v1 endpoint yet (#65), so the first article is Picked directly.
		jdbc.update("""
				update user_article_states s set state = 'picked', decided_at = now()
				from articles a where a.id = s.article_id and a.title = 'Old 1' and s.user_id = ?::uuid""",
				user.id());

		trial.add(sender, "New");
		reprocess(mailFrom(sender));

		assertThat(feed(user)).extracting(article -> article.get("title")).containsExactly("New 2");
		assertThat(feed(user).getFirst()).containsEntry("url", "https://example.com/New/2");
		assertThat(jdbc.queryForList("""
				select a.title from list_picked_articles(?::uuid) p join articles a on a.id = p.article_id""",
				String.class, user.id())).containsExactly("Old 1");
	}

	@ParameterizedTest
	@ValueSource(strings = { "PICKED", "DISCARDED" })
	void reprocessingKeepsTheOriginalArticleWhenAConcurrentDecisionWinsTheLock(String state) throws Exception {
		stalwart.spamScore(100);
		var user = userWithAddress();
		String sender = sender();
		trial.add(sender, "Original");
		stalwart.deliver(user.address(), sender, sender + "-1", null, "Letter #1");
		await().atMost(WAIT).until(() -> feed(user).size() == 2);
		Object article = feed(user).getFirst().get("id");
		String mail = mailFrom(sender);
		trial.add(sender, "Rewritten");

		try (var pool = Executors.newFixedThreadPool(2)) {
			var calls = new ArrayList<Future<?>>();
			transaction.executeWithoutResult(status -> {
				// Queue the decision first. Keep both HTTP requests pending until they reach the state row.
				int blocker = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
				jdbc.queryForObject("""
						select article_id from user_article_states where user_id = ?::uuid and article_id = ?::uuid
						for update
						""", UUID.class, user.id(), article);
				calls.add(pool.submit(() -> client().put()
					.uri("/v1/articles/{id}/state", article)
					.header("Authorization", "Bearer " + user.token())
					.contentType(MediaType.APPLICATION_JSON)
					.body(Map.of("state", state))
					.retrieve()
					.toBodilessEntity()));
				await().atMost(WAIT).until(() -> blockedBy(blocker) == 1);
				calls.add(pool.submit(() -> reprocess(mail)));
				await().atMost(WAIT).until(() -> blockedBy(blocker) == 2);
			});
			for (Future<?> call : calls) {
				call.get(20, TimeUnit.SECONDS);
			}
		}

		assertThat(list(user, "/v1/library", state.toLowerCase(Locale.ROOT))).singleElement()
			.satisfies(articleInLibrary -> assertThat(articleInLibrary)
				.containsEntry("title", "Original 1").containsEntry("url", "https://example.com/Original/1"));
		assertThat(feed(user)).extracting(row -> row.get("title")).containsExactly("Rewritten 2");
	}

	private int blockedBy(int blocker) {
		return jdbc.queryForObject("""
				with recursive waiting(pid) as (
				    select ?
				    union
				    select activity.pid from pg_stat_activity activity
				    join waiting on waiting.pid = any(pg_blocking_pids(activity.pid))
				)
				select count(*) - 1 from waiting
				""", Integer.class, blocker);
	}

	@Test
	void aWithdrawnUsersMailNeverBecomesArticlesAndTheirStalwartAccountStays() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		String sender = sender();
		trial.add(sender, "Gone");
		jdbc.update("delete from users where id = ?::uuid", user.id());

		stalwart.deliver(user.address(), sender, sender + "-1", null, "Letter #1");

		await().during(Duration.ofSeconds(5)).atMost(WAIT).until(() -> inMailbox(user, "Inbox") == 1);
		assertThat(inMailbox(user, "Processed")).isZero();
		assertThat(jdbc.queryForObject("select count(*) from articles where title like 'Gone %'", Integer.class))
			.isZero();
		assertThat(stalwart.account(user.handle()).path("id").isMissingNode()).isFalse();
	}

	@Test
	void reprocessingIsNotReachableThroughThePublicRoute() {
		var response = client().post()
			.uri("/internal/reprocess")
			.header("X-Forwarded-For", "203.0.113.7")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("mails", List.of(UUID.randomUUID().toString())))
			.retrieve()
			.onStatus(status -> true, (request, reply) -> {
			})
			.toBodilessEntity();

		assertThat(response.getStatusCode().value()).isEqualTo(404);
	}

	private static String sender() {
		return "letters-" + UUID.randomUUID().toString().substring(0, 8) + "@example.org";
	}

	/** The operator finds the letters to reprocess with SQL. */
	private String mailFrom(String sender) {
		return jdbc.queryForObject("select id::text from mails where from_address = ?", String.class, sender);
	}

	private void reprocess(String mail) {
		client().post()
			.uri("/internal/reprocess")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("mails", List.of(mail)))
			.retrieve()
			.toBodilessEntity();
	}

	/**
	 * A catalog newsletter the tests change at will: adding a sender stands in for adding its bean and redeploying, a
	 * new title prefix for a parser fix. A null prefix is a parser that finds nothing.
	 */
	static class TrialNewsletter implements NewsletterSource {

		private final Map<String, String> prefixes = new ConcurrentHashMap<>();

		void add(String sender, String prefix) {
			prefixes.put(sender, prefix == null ? "" : prefix);
		}

		@Override
		public String id() {
			return "trial";
		}

		@Override
		public String name() {
			return "Trial";
		}

		@Override
		public String description() {
			return "A newsletter for tests.";
		}

		@Override
		public URI signupUrl() {
			return URI.create("https://example.org/signup");
		}

		@Override
		public String listId() {
			return null;
		}

		@Override
		public Set<String> senders() {
			return prefixes.keySet();
		}

		@Override
		public String parserVersion() {
			return "trial/1";
		}

		@Override
		public Interval interval() {
			return Interval.WEEKLY;
		}

		@Override
		public Signup subscribe(String address, String displayName) {
			return Signup.MANUAL;
		}

		@Override
		public boolean isConfirmation(MailContent mail) {
			return false;
		}

		@Override
		public boolean confirm(MailContent mail) {
			return false;
		}

		@Override
		public boolean isNotALetter(MailContent mail) {
			return false;
		}

		@Override
		public List<LetterArticle> parse(MailContent letter) {
			String prefix = prefixes.getOrDefault(letter.from(), "");
			if (prefix.isEmpty()) {
				return List.of();
			}
			return List.of(new LetterArticle(prefix + " 1", "", "https://example.com/" + prefix + "/1", false),
					new LetterArticle(prefix + " 2", "", "https://example.com/" + prefix + "/2", false));
		}

	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Catalog {

		@Bean
		TrialNewsletter trialNewsletter() {
			return new TrialNewsletter();
		}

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

	private record User(String id, String token, String address) {

		String handle() {
			return address.substring(0, address.indexOf('@'));
		}

	}

	private User userWithAddress() {
		String token = client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
		String id = (String) client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {})
			.get("id");
		jdbc.update("update users set linked_at = now() where id = ?::uuid", id);
		String front = "r" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
		Map<String, Object> issued = client().post()
			.uri("/v1/address")
			.header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("front", front, "back", "aaaaaa"))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return new User(id, token, (String) issued.get("address"));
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

}

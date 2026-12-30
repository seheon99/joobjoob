package kr.seheon.joobjoob.newsletter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.seheon.joobjoob.StalwartAdmin;
import kr.seheon.joobjoob.StalwartTestConfiguration;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

/** Seam 1: a letter from a catalog newsletter, delivered over SMTP, ends up as articles in the feed. */
@ExtendWith(OutputCaptureExtension.class)
@Import({ TestcontainersConfiguration.class, StalwartTestConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LetterProcessingTests {

	private static final Duration WAIT = Duration.ofSeconds(20);

	private static final String SENDER = "weekly@hada.io";

	private static final List<String> LETTER_TITLES = List.of("Postgres 18의 uuidv7 기본 지원",
			"Rust로 다시 작성한 grep 대체 도구 비교", "개발자를 위한 클라우드 크레딧 30만원 지원", "SQLite를 프로덕션에서 쓰는 이유");

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StalwartAdmin stalwart;

	@Test
	void aLetterBecomesReceivedArticlesInLetterOrderWithTheAdLabelled() {
		stalwart.spamScore(100);
		var user = userWithAddress();

		stalwart.deliverRaw(user.address(), SENDER, letter("weekly-301@news.hada.io"));

		await().atMost(WAIT).until(() -> feed(user).size() == 4);
		List<Map<String, Object>> feed = feed(user);
		assertThat(feed).extracting(article -> article.get("title")).containsExactlyElementsOf(LETTER_TITLES);
		assertThat(feed).extracting(article -> article.get("ad")).containsExactly(false, false, true, false);
		assertThat(feed.get(2)).containsEntry("url",
				"https://ads.example.com/landing?utm_source=geeknews&utm_medium=newsletter");
		assertThat(feed.getFirst()).containsEntry("url", "https://news.hada.io/topic?id=20101")
			.containsEntry("source",
					Map.of("kind", "newsletter", "title", "GeekNews Weekly", "imageUrl", "/v1/source-images/news.hada.io.png"));
		await().atMost(WAIT).until(() -> inMailbox(user, "Processed") == 1);
		assertThat(mails(user)).isEmpty();
		assertThat(jdbc.queryForList("""
				select distinct a.parser_version from articles a
				join user_article_states s on s.article_id = a.id
				join personal_addresses p on p.user_id = s.user_id
				where p.handle = ?""", String.class, user.handle())).containsExactly("geeknews-weekly/2");
	}

	@Test
	void aNewerLetterComesFirstAndEachKeepsItsOwnOrder() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliverRaw(user.address(), SENDER, letter("weekly-301@news.hada.io"));
		await().atMost(WAIT).until(() -> feed(user).size() == 4);

		stalwart.deliverRaw(user.address(), SENDER, letter("weekly-302@news.hada.io"));

		await().atMost(WAIT).until(() -> feed(user).size() == 8);
		assertThat(feed(user)).extracting(article -> article.get("title"))
			.containsExactlyElementsOf(java.util.stream.Stream.concat(LETTER_TITLES.stream(), LETTER_TITLES.stream())
				.toList());
	}

	@Test
	void theSameLetterDeliveredTwiceCreatesNoDuplicates() {
		stalwart.spamScore(100);
		var user = userWithAddress();

		stalwart.deliverRaw(user.address(), SENDER, letter("weekly-301@news.hada.io"));
		await().atMost(WAIT).until(() -> feed(user).size() == 4);
		stalwart.deliverRaw(user.address(), SENDER, letter("weekly-301@news.hada.io"));

		await().during(Duration.ofSeconds(4)).atMost(WAIT).until(() -> feed(user).size() == 4);
		await().atMost(WAIT).until(() -> inMailbox(user, "Processed") == 2);
		assertThat(inMailbox(user, "Inbox")).isZero();
	}

	@Test
	void aLetterYieldingNoArticlesMovesToFailedAndShowsNothing(CapturedOutput output) {
		stalwart.spamScore(100);
		var user = userWithAddress();

		stalwart.deliver(user.address(), SENDER, "weekly-broken@news.hada.io", "GeekNews Weekly <weekly.news.hada.io>",
				"[GeekNews Weekly] #303");

		await().atMost(WAIT).until(() -> inMailbox(user, "Failed") == 1);
		assertThat(output).contains("event=newsletter_parse_failed newsletter=geeknews-weekly")
			.doesNotContain("weekly@hada.io")
			.contains("message_id=weekly-broken@news.hada.io")
			.contains("parser_version=geeknews-weekly/2");
		assertThat(feed(user)).isEmpty();
		assertThat(mails(user)).isEmpty();
	}

	@Test
	void aLetterThatCannotBeDecodedMovesToFailed(CapturedOutput output) {
		stalwart.spamScore(100);
		var user = userWithAddress();

		stalwart.deliverRaw(user.address(), SENDER, """
				From: GeekNews <weekly@hada.io>
				To: %s
				Subject: [GeekNews Weekly] #304
				Message-ID: <weekly-undecodable@news.hada.io>
				List-Id: GeekNews Weekly <weekly.news.hada.io>
				MIME-Version: 1.0
				Content-Type: text/html; charset=utf-8
				Content-Transfer-Encoding: x-bogus

				<html><body>Not decodable</body></html>
				""".formatted(user.address()));

		await().atMost(WAIT).until(() -> inMailbox(user, "Failed") == 1);
		assertThat(output).contains("event=newsletter_parse_failed newsletter=geeknews-weekly")
			.doesNotContain("weekly@hada.io")
			.contains("message_id=weekly-undecodable@news.hada.io");
		assertThat(mails(user)).isEmpty();
	}

	@Test
	void serviceMailFromACatalogNewsletterStaysInTheMailList() throws IOException {
		stalwart.spamScore(100);
		var user = userWithAddress();

		stalwart.deliverRaw(user.address(), SENDER, fixture("confirmation.eml"));

		await().atMost(WAIT).until(() -> mails(user).size() == 1);
		assertThat(feed(user)).isEmpty();
	}

	@Test
	void anArticleFromALetterReturnsTheLettersBodies() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliverRaw(user.address(), SENDER, letter("weekly-301@news.hada.io"));
		await().atMost(WAIT).until(() -> feed(user).size() == 4);

		Map<String, String> letter = client().get()
			.uri("/v1/articles/{id}/letter", feed(user).get(1).get("id"))
			.header("Authorization", "Bearer " + user.token())
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});

		assertThat(letter.get("html")).contains("<h1 style=\"font-size:20px\">GeekNews Weekly #301</h1>");
		assertThat(letter.get("text")).contains("이 메일은 HTML로 보시는 것이 좋습니다.");
	}

	@Test
	void anArticleTheCallerDoesNotHoldHasNoLetter() {
		stalwart.spamScore(100);
		var owner = userWithAddress();
		var other = userWithAddress();
		stalwart.deliverRaw(owner.address(), SENDER, letter("weekly-301@news.hada.io"));
		await().atMost(WAIT).until(() -> feed(owner).size() == 4);

		assertThat(letterStatus(other, feed(owner).getFirst().get("id"))).isEqualTo(404);
		assertThat(letterStatus(owner, UUID.randomUUID())).isEqualTo(404);
	}

	@Test
	void anRssArticleHasNoLetter() {
		var user = userWithAddress();

		assertThat(letterStatus(user, rssArticle(user))).isEqualTo(404);
	}

	private int letterStatus(User user, Object article) {
		return client().get()
			.uri("/v1/articles/{id}/letter", article)
			.header("Authorization", "Bearer " + user.token())
			.exchange((request, response) -> response.getStatusCode().value());
	}

	/** Puts an article from an RSS feed in the user's feed, the way a snapshot delivers it. */
	private UUID rssArticle(User user) {
		UUID owner = jdbc.queryForObject("select user_id from personal_addresses where handle = ?", UUID.class,
				user.handle());
		UUID feed = jdbc.queryForObject("""
				insert into rss_feeds (owner_id, title, feed_url) values (?, 'Example', 'https://example.org/feed')
				returning id""", UUID.class, owner);
		UUID snapshot = jdbc.queryForObject("""
				insert into rss_snapshots (feed_id, captured_at, content_hash, content_size)
				values (?, now(), decode(repeat('00', 32), 'hex'), 0) returning id""", UUID.class, feed);
		UUID article = jdbc.queryForObject("""
				insert into articles (owner_id, title, url, url_hash)
				values (?, 'RSS entry', 'https://example.org/1', decode(repeat('00', 32), 'hex'))
				returning id""", UUID.class, owner);
		jdbc.update("insert into article_occurrences (article_id, snapshot_id, article_key) values (?, ?, '1')",
				article, snapshot);
		jdbc.update("""
				insert into user_article_states (user_id, article_id, url_hash, sort_at)
				values (?, ?, decode(repeat('00', 32), 'hex'), now())""", owner, article);
		return article;
	}

	private static String letter(String messageId) {
		return fixture("letter.eml").replace("<weekly-301@news.hada.io>", "<" + messageId + ">");
	}

	private static String fixture(String name) {
		try (InputStream in = LetterProcessingTests.class.getResourceAsStream("/newsletter/geeknews-weekly/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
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

	private record User(String token, String address) {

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
		Object id = client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {})
			.get("id");
		jdbc.update("update users set linked_at = now() where id = ?::uuid", id);
		String front = "n" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
		Map<String, Object> issued = client().post()
			.uri("/v1/address")
			.header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("handle", front))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return new User(token, (String) issued.get("address"));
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

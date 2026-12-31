package kr.seheon.joobjoob.feed;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import java.util.List;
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
import org.springframework.web.client.RestClient;

/** Each article's source carries the stored image of its source, on the Feed and in the Library. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ArticleSourceImageTests {

	private static final String HADA_IMAGE = "/v1/source-images/news.hada.io.png";

	private static final String RSS_WITH_IMAGE = "https://news.hada.io/rss/news";

	private static final String RSS_WITH_FEEDBURNER_ADDRESS = "https://feeds.feedburner.com/geeknews-feed";

	private static final String RSS_WITH_OTHER_FEEDBURNER_ADDRESS = "https://feeds.feedburner.com/other-publication";

	private static final String RSS_WITHOUT_IMAGE = "https://no-image.test/rss";

	private static final String NEWSLETTER = "geeknews-weekly";

	private static final SecureRandom RANDOM = new SecureRandom();

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void anRssArticleHasTheStoredImageOfItsFeed() {
		Guest guest = guest();
		UUID feed = feed(RSS_WITH_IMAGE);
		subscribe(guest, feed, false);
		UUID article = rssArticle(feed, "Feed article");
		receive(guest, article);

		assertThat(feedArticle(guest, article)).containsEntry("source", Map.of("kind", "rss", "title", "Feed", "feedId", feed.toString(), "imageUrl", HADA_IMAGE));
	}

	@Test
	void anRssArticleFromTheGeekNewsFeedburnerAddressHasTheGeekNewsImage() {
		Guest guest = guest();
		UUID feed = feed(RSS_WITH_FEEDBURNER_ADDRESS);
		subscribe(guest, feed, false);
		UUID article = rssArticle(feed, "GeekNews article");
		receive(guest, article);

		assertThat(feedArticle(guest, article)).containsEntry("source", Map.of("kind", "rss", "title", "Feed", "feedId", feed.toString(), "imageUrl", HADA_IMAGE));
	}

	@Test
	void aGeekNewsArticleFromTheFeedburnerAddressKeepsItsImageInTheLibrary() {
		Guest guest = guest();
		UUID feed = feed(RSS_WITH_FEEDBURNER_ADDRESS);
		subscribe(guest, feed, true);
		UUID article = rssArticle(feed, "GeekNews article");
		pick(guest, receive(guest, article));

		assertThat(libraryArticle(guest, article)).containsEntry("source", Map.of("kind", "rss", "title", "Feed", "feedId", feed.toString(), "imageUrl", HADA_IMAGE));
	}

	@Test
	void anArticleFromAnotherFeedburnerFeedHasNoGeekNewsImage() {
		Guest guest = guest();
		UUID feed = feed(RSS_WITH_OTHER_FEEDBURNER_ADDRESS);
		subscribe(guest, feed, false);
		UUID article = rssArticle(feed, "Other article");
		receive(guest, article);

		assertThat(sourceOf(feedArticle(guest, article))).doesNotContainKey("imageUrl");
	}

	@Test
	void anRssArticleFromAnUnsubscribedFeedKeepsTheImageInTheLibrary() {
		Guest guest = guest();
		UUID feed = feed(RSS_WITH_IMAGE);
		subscribe(guest, feed, true);
		UUID article = rssArticle(feed, "Kept article");
		receive(guest, article);
		pick(guest, article);

		assertThat(libraryArticle(guest, article)).containsEntry("source", Map.of("kind", "rss", "title", "Feed", "feedId", feed.toString(), "imageUrl", HADA_IMAGE));
	}

	@Test
	void anRssArticleWithoutAStoredImageHasNoImageUrl() {
		Guest guest = guest();
		UUID feed = feed(RSS_WITHOUT_IMAGE);
		subscribe(guest, feed, false);
		UUID article = rssArticle(feed, "Plain article");
		receive(guest, article);

		assertThat(sourceOf(feedArticle(guest, article))).doesNotContainKey("imageUrl");
	}

	@Test
	void aNewsletterArticleHasTheStoredImageOfItsCatalogNewsletter() {
		Guest guest = guest();
		UUID article = newsletterArticle(guest, "GeekNews Weekly", NEWSLETTER);
		receive(guest, article);

		assertThat(sourceOf(feedArticle(guest, article))).containsEntry("kind", "newsletter").containsEntry("imageUrl", HADA_IMAGE);
	}

	@Test
	void aNewsletterArticleKeepsItsImageAfterTheNewsletterIsRenamed() {
		Guest guest = guest();
		UUID article = newsletterArticle(guest, "Name before the rename", NEWSLETTER);
		pick(guest, receive(guest, article));

		assertThat(sourceOf(libraryArticle(guest, article))).containsEntry("imageUrl", HADA_IMAGE);
	}

	@Test
	void aNewsletterArticleWithoutALetterHasNoImageUrl() {
		Guest guest = guest();
		UUID article = jdbc.queryForObject("""
				insert into articles (owner_id, title, url, url_hash, source_title)
				values (?, 'Orphan', ?, ?, 'Example Weekly') returning id
				""", UUID.class, guest.id(), "https://example.org/" + UUID.randomUUID(), hash());
		receive(guest, article);

		assertThat(sourceOf(feedArticle(guest, article))).doesNotContainKey("imageUrl");
	}

	private record Guest(String token, UUID id) {
	}

	private Guest guest() {
		String token = client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
		Map<String, Object> me = client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return new Guest(token, UUID.fromString((String) me.get("id")));
	}

	private UUID feed(String url) {
		return jdbc.queryForObject("""
				insert into rss_feeds (title, feed_url) values ('Feed', ?)
				on conflict (feed_url) where owner_id is null do update set title = rss_feeds.title
				returning id
				""", UUID.class, url);
	}

	private void subscribe(Guest guest, UUID feed, boolean unsubscribed) {
		jdbc.update("insert into rss_subscriptions (user_id, feed_id, unsubscribed_at) values (?, ?, ?)", guest.id(), feed,
				unsubscribed ? java.sql.Timestamp.from(java.time.Instant.now()) : null);
	}

	/** An RSS article, from a snapshot of its feed. */
	private UUID rssArticle(UUID feed, String title) {
		UUID snapshot = jdbc.queryForObject("""
				insert into rss_snapshots (feed_id, captured_at, content_hash, content_size)
				values (?, now(), sha256(?::bytea), 0) returning id
				""", UUID.class, feed, UUID.randomUUID().toString());
		UUID article = jdbc.queryForObject("""
				insert into articles (title, url, url_hash) values (?, ?, ?) returning id
				""", UUID.class, title, "https://example.org/" + UUID.randomUUID(), hash());
		jdbc.update("insert into article_occurrences (article_id, snapshot_id, article_key) values (?, ?, '0')", article, snapshot);
		return article;
	}

	/** A private newsletter article from a letter the catalog newsletter sent, with the name it was received under. */
	private UUID newsletterArticle(Guest guest, String sourceTitle, String newsletterId) {
		UUID address = addressOf(guest);
		UUID mail = jdbc.queryForObject("""
				insert into mails (personal_address_id, newsletter_id, message_id, from_address, received_at)
				values (?, ?, ?, 'news@example.org', now()) returning id
				""", UUID.class, address, newsletterId, "<" + UUID.randomUUID() + "@example.org>");
		UUID article = jdbc.queryForObject("""
				insert into articles (owner_id, title, url, url_hash, source_title)
				values (?, 'Letter article', ?, ?, ?) returning id
				""", UUID.class, guest.id(), "https://example.org/" + UUID.randomUUID(), hash(), sourceTitle);
		jdbc.update("insert into article_occurrences (article_id, mail_id, article_key) values (?, ?, '0')", article, mail);
		return article;
	}

	private UUID addressOf(Guest guest) {
		var existing = jdbc.queryForList("select id from personal_addresses where user_id = ?", UUID.class, guest.id());
		if (!existing.isEmpty()) {
			return existing.get(0);
		}
		return jdbc.queryForObject("""
				insert into personal_addresses (user_id, handle, stalwart_account_id) values (?, ?, ?) returning id
				""", UUID.class, guest.id(), "img" + randomBase32(6) + "-" + randomBase32(6), UUID.randomUUID().toString());
	}

	private static String randomBase32(int length) {
		String alphabet = "abcdefghijklmnopqrstuvwxyz234567";
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < length; i++) {
			text.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
		}
		return text.toString();
	}

	/** Makes the article Received for the guest; returns it so calls can chain. */
	private UUID receive(Guest guest, UUID article) {
		jdbc.update("insert into user_article_states (user_id, article_id, url_hash, sort_at) values (?, ?, ?, now())",
				guest.id(), article, hash());
		return article;
	}

	private void pick(Guest guest, UUID article) {
		client().put()
			.uri("/v1/articles/{id}/state", article)
			.header("Authorization", "Bearer " + guest.token())
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("state", "PICKED"))
			.retrieve()
			.toBodilessEntity();
	}

	private Map<String, Object> feedArticle(Guest guest, UUID article) {
		Map<String, List<Map<String, Object>>> feed = client().get()
			.uri("/v1/feed")
			.header("Authorization", "Bearer " + guest.token())
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return find(feed.get("articles"), article);
	}

	private Map<String, Object> libraryArticle(Guest guest, UUID article) {
		Map<String, List<Map<String, Object>>> library = client().get()
			.uri("/v1/library")
			.header("Authorization", "Bearer " + guest.token())
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return find(library.get("picked"), article);
	}

	private static Map<String, Object> find(List<Map<String, Object>> articles, UUID article) {
		return articles.stream()
			.filter(item -> article.toString().equals(item.get("id")))
			.findFirst()
			.orElseThrow(() -> new AssertionError("article " + article + " is missing"));
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> sourceOf(Map<String, Object> article) {
		return (Map<String, Object>) article.get("source");
	}

	private static byte[] hash() {
		byte[] hash = new byte[32];
		RANDOM.nextBytes(hash);
		return hash;
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

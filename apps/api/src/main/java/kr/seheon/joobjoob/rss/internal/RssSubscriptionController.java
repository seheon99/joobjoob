package kr.seheon.joobjoob.rss.internal;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kr.seheon.joobjoob.feed.Articles;
import kr.seheon.joobjoob.feed.NewArticle;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class RssSubscriptionController {

	record SubscribeRequest(String url, Integer lookbackDays, Integer expectedCount) {
	}

	record CatalogFeed(String url, String title, String description) {
	}

	record Preview(String url, String title, int maxLookbackDays, List<Integer> articleAges, boolean subscribed) {
	}

	private record Feed(UUID id, UUID ownerId) {
	}

	/** One of the caller's RSS subscriptions; {@code id} is the feed's. */
	record RssSubscription(UUID id, String url, String title) {
	}

	private final FeedDownloader downloader;

	private final Articles articles;

	private final JdbcClient jdbc;

	private final TransactionTemplate transaction;

	RssSubscriptionController(FeedDownloader downloader, Articles articles, JdbcClient jdbc,
			TransactionTemplate transaction) {
		this.downloader = downloader;
		this.articles = articles;
		this.jdbc = jdbc;
		this.transaction = transaction;
	}

	/** The RSS feeds the caller is subscribed to, oldest subscription first. */
	@GetMapping("/v1/rss-subscriptions")
	Map<String, List<RssSubscription>> subscriptions(@AuthenticationPrincipal UUID user) {
		return Map.of("subscriptions", jdbc.sql("""
				select f.id, f.feed_url as url, f.title from rss_subscriptions s join rss_feeds f on f.id = s.feed_id
				where s.user_id = ? and s.unsubscribed_at is null
				order by s.subscribed_at, f.id
				""").param(user).query(RssSubscription.class).list());
	}

	@GetMapping("/v1/rss-catalog")
	Map<String, List<CatalogFeed>> catalog() {
		return Map.of("feeds", jdbc.sql("""
				select feed_url as url, title, description from rss_feeds
				where recommended and owner_id is null order by title, feed_url
				""").query(CatalogFeed.class).list());
	}

	@PostMapping("/v1/rss-subscriptions/preview")
	Preview preview(@AuthenticationPrincipal UUID user, @RequestBody SubscribeRequest request) {
		String url = normalizedUrl(request);
		Optional<Feed> existing = findFeed(user, url, false);
		var subscribedTitle = jdbc.sql("""
				select f.title from rss_subscriptions s join rss_feeds f on f.id = s.feed_id
				where s.user_id = ? and f.feed_url = ? and s.unsubscribed_at is null
				order by s.subscribed_at, f.id limit 1
				""").params(user, url).query(String.class).optional();
		if (subscribedTitle.isPresent()) {
			return new Preview(url, subscribedTitle.get(), 0, List.of(), true);
		}
		FetchedFeed fetched = fetch(url);
		FeedParser.ParsedFeed parsed = fetched.parsed();
		int maxDays = oldestAge(parsed.articles(), fetched.at());
		List<Integer> ages = existing
			.map(feed -> availableArticles(user, feed.id(), parsed.articles()))
			.orElse(parsed.articles())
			.stream()
			.map(article -> age(article, fetched.at(), maxDays))
			.toList();
		return new Preview(url, parsed.title(), maxDays, ages, false);
	}

	@DeleteMapping("/v1/rss-subscriptions/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void unsubscribe(@AuthenticationPrincipal UUID user, @PathVariable UUID id) {
		jdbc.sql("""
				update rss_subscriptions set unsubscribed_at = now()
				where user_id = ? and feed_id = ? and unsubscribed_at is null
				""").params(user, id).update();
	}

	@PostMapping("/v1/rss-subscriptions")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, String> subscribe(@AuthenticationPrincipal UUID user, @RequestBody SubscribeRequest request) {
		String url = normalizedUrl(request);
		int days = request.lookbackDays() == null ? 0 : request.lookbackDays();
		if (days < 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "가져올 기간은 0일 이상이어야 해요.");
		}
		FetchedFeed fetched = fetch(url);
		FeedDownloader.Download download = fetched.download();
		FeedParser.ParsedFeed parsed = fetched.parsed();
		Instant fetchedAt = fetched.at();
		transaction.executeWithoutResult(status -> {
			Feed feed = findFeed(user, url, true).orElseGet(() -> jdbc.sql("""
					insert into rss_feeds (owner_id, title, site_url, feed_url) values (:user, :title, :site, :url)
					on conflict (owner_id, feed_url) do update set title = excluded.title
					returning id, owner_id
					""")
				.param("user", user)
				.param("title", parsed.title())
				.param("site", parsed.siteUrl())
				.param("url", url)
				.query(Feed.class)
				.single());
			int activated = jdbc.sql("""
					insert into rss_subscriptions (user_id, feed_id) values (?, ?)
					on conflict (user_id, feed_id) do update set unsubscribed_at = null, subscribed_at = excluded.subscribed_at
					where rss_subscriptions.unsubscribed_at is not null
					""")
				.params(user, feed.id())
				.update();
			if (activated == 0) {
				checkExpectedCount(request, 0);
				return;
			}
			int maxDays = oldestAge(parsed.articles(), fetchedAt);
			List<NewArticle> imported = days == 0 ? List.of() : availableArticles(user, feed.id(), parsed.articles())
				.stream()
				.filter(article -> age(article, fetchedAt, maxDays) <= days)
				.toList();
			checkExpectedCount(request, imported.size());
			jdbc.sql("""
					update rss_feeds set last_checked_at = now(), last_successful_fetch_at = now() where id = ?
					""")
				.param(feed.id())
				.update();
			UUID snapshot = jdbc.sql("""
					insert into rss_snapshots (feed_id, captured_at, content_hash, content_size, etag, last_modified)
					values (?, now(), ?, ?, ?, ?) returning id
					""")
				.params(feed.id(), sha256(download.body()), download.body().length, download.etag(),
						download.lastModified())
				.query(UUID.class)
				.single();
			// Received state is created at import time, which is when the articles count toward Inflow.
			articles.receiveFromSnapshot(feed.ownerId(), snapshot, imported, user, fetchedAt);
		});
		return Map.of("url", url, "title", parsed.title());
	}

	private Optional<Feed> findFeed(UUID user, String url, boolean lock) {
		// Keep an existing private subscription attached to its history if its URL is later added to the catalog.
		return jdbc.sql("""
				select id, owner_id from rss_feeds
				where feed_url = :url and (owner_id is null or owner_id = :user)
				order by owner_id nulls last limit 1
				""" + (lock ? " for update" : ""))
			.param("url", url)
			.param("user", user)
			.query(Feed.class)
			.optional();
	}

	private record FetchedFeed(FeedDownloader.Download download, FeedParser.ParsedFeed parsed, Instant at) {
	}

	private FetchedFeed fetch(String url) {
		FeedDownloader.Download download = downloader.download(url);
		return new FetchedFeed(download, FeedParser.parse(download.body(), download.url()), Instant.now());
	}

	private static void checkExpectedCount(SubscribeRequest request, int count) {
		if (request.expectedCount() != null && request.expectedCount() != count) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "피드가 변경됐어요. 가져올 소식을 다시 확인해 주세요.");
		}
	}

	private List<NewArticle> availableArticles(UUID user, UUID feed, List<NewArticle> entries) {
		Set<String> seen = articles.receivedRssKeys(user, feed);
		return entries.stream().filter(article -> !seen.contains(article.key())).toList();
	}

	private static String normalizedUrl(SubscribeRequest request) {
		if (request == null || request.url() == null) {
			throw FeedException.invalidUrl();
		}
		return FeedUrls.normalize(request.url().strip());
	}

	private static int oldestAge(List<NewArticle> entries, Instant fetchedAt) {
		return entries.stream()
			.mapToInt(article -> age(article, fetchedAt, 1))
			.max()
			.orElse(0);
	}

	private static int age(NewArticle article, Instant fetchedAt, int undatedAge) {
		if (article.publishedAt() == null) {
			return undatedAge;
		}
		long seconds = Duration.between(article.publishedAt(), fetchedAt).getSeconds();
		return (int) Math.clamp(Math.ceilDiv(seconds, 86_400), 1, Integer.MAX_VALUE);
	}

	private static byte[] sha256(byte[] value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}

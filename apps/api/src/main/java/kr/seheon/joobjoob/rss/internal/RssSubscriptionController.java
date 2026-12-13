package kr.seheon.joobjoob.rss.internal;

import static kr.seheon.joobjoob.db.Tables.RSS_FEEDS;
import static kr.seheon.joobjoob.db.Tables.RSS_SUBSCRIPTIONS;
import static org.jooq.impl.DSL.currentOffsetDateTime;
import static org.jooq.impl.DSL.excluded;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kr.seheon.joobjoob.feed.Articles;
import kr.seheon.joobjoob.feed.NewArticle;
import org.jooq.DSLContext;
import org.springframework.http.HttpStatus;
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

	record SubscribeRequest(String url, Integer lookbackDays, Integer expectedCount, Integer importCount) {
	}

	record CatalogFeed(String url, String title, String description) {
	}

	record Preview(String url, String title, int maxLookbackDays, List<Integer> articleAges, boolean subscribed) {
	}

	/** One of the caller's RSS subscriptions; {@code id} is the feed's. */
	record RssSubscription(UUID id, String url, String title) {
	}

	private final RssSnapshots snapshots;

	private final Articles articles;

	private final DSLContext db;

	private final TransactionTemplate transaction;

	RssSubscriptionController(RssSnapshots snapshots, Articles articles, DSLContext db,
			TransactionTemplate transaction) {
		this.snapshots = snapshots;
		this.articles = articles;
		this.db = db;
		this.transaction = transaction;
	}

	/** The RSS feeds the caller is subscribed to, oldest subscription first. */
	@GetMapping("/v1/rss-subscriptions")
	Map<String, List<RssSubscription>> subscriptions(@AuthenticationPrincipal UUID user) {
		return Map.of("subscriptions", db.select(RSS_FEEDS.ID, RSS_FEEDS.FEED_URL, RSS_FEEDS.TITLE)
			.from(RSS_SUBSCRIPTIONS)
			.join(RSS_FEEDS).on(RSS_FEEDS.ID.eq(RSS_SUBSCRIPTIONS.FEED_ID))
			.where(RSS_SUBSCRIPTIONS.USER_ID.eq(user))
			.and(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT.isNull())
			.orderBy(RSS_SUBSCRIPTIONS.SUBSCRIBED_AT, RSS_FEEDS.ID)
			.fetch(row -> new RssSubscription(row.value1(), row.value2(), row.value3())));
	}

	@GetMapping("/v1/rss-catalog")
	Map<String, List<CatalogFeed>> catalog() {
		return Map.of("feeds", db.select(RSS_FEEDS.FEED_URL, RSS_FEEDS.TITLE, RSS_FEEDS.DESCRIPTION)
			.from(RSS_FEEDS)
			.where(RSS_FEEDS.RECOMMENDED.isTrue())
			.and(RSS_FEEDS.OWNER_ID.isNull())
			.orderBy(RSS_FEEDS.TITLE, RSS_FEEDS.FEED_URL)
			.fetch(row -> new CatalogFeed(row.value1(), row.value2(), row.value3())));
	}

	@PostMapping("/v1/rss-subscriptions/preview")
	Preview preview(@AuthenticationPrincipal UUID user, @RequestBody SubscribeRequest request) {
		String url = normalizedUrl(request);
		Optional<UUID> existing = findFeed(user, url, false);
		var subscribedTitle = db.select(RSS_FEEDS.TITLE)
			.from(RSS_SUBSCRIPTIONS)
			.join(RSS_FEEDS).on(RSS_FEEDS.ID.eq(RSS_SUBSCRIPTIONS.FEED_ID))
			.where(RSS_SUBSCRIPTIONS.USER_ID.eq(user))
			.and(RSS_FEEDS.FEED_URL.eq(url))
			.and(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT.isNull())
			.orderBy(RSS_SUBSCRIPTIONS.SUBSCRIBED_AT, RSS_FEEDS.ID)
			.limit(1)
			.fetchOptional(RSS_FEEDS.TITLE);
		if (subscribedTitle.isPresent()) {
			return new Preview(url, subscribedTitle.get(), 0, List.of(), true);
		}
		var fetched = snapshots.fetch(url);
		FeedParser.ParsedFeed parsed = fetched.parsed();
		int maxDays = oldestAge(parsed.articles(), fetched.capturedAt());
		List<Integer> ages = existing
			.map(feed -> availableArticles(user, feed, parsed.articles()))
			.orElse(parsed.articles())
			.stream()
			.map(article -> age(article, fetched.capturedAt(), maxDays))
			.toList();
		return new Preview(url, parsed.title(), maxDays, ages, false);
	}

	@DeleteMapping("/v1/rss-subscriptions/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void unsubscribe(@AuthenticationPrincipal UUID user, @PathVariable UUID id) {
		db.update(RSS_SUBSCRIPTIONS)
			.set(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT, currentOffsetDateTime())
			.where(RSS_SUBSCRIPTIONS.USER_ID.eq(user))
			.and(RSS_SUBSCRIPTIONS.FEED_ID.eq(id))
			.and(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT.isNull())
			.execute();
	}

	@PostMapping("/v1/rss-subscriptions")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, String> subscribe(@AuthenticationPrincipal UUID user, @RequestBody SubscribeRequest request) {
		String url = normalizedUrl(request);
		int lookbackDays = request.lookbackDays() == null ? 0 : request.lookbackDays();
		if (lookbackDays < 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "가져올 기간은 0일 이상이어야 해요.");
		}
		Integer requestedImportCount = request.importCount();
		if (requestedImportCount != null && (requestedImportCount < 0 || lookbackDays > 0)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "가져올 소식 개수는 0 이상이어야 하며 기간과 함께 지정할 수 없어요.");
		}
		var fetched = snapshots.fetch(url);
		FeedParser.ParsedFeed parsed = fetched.parsed();
		transaction.executeWithoutResult(status -> {
			UUID feed = findFeed(user, url, true).orElseGet(() -> db.insertInto(RSS_FEEDS, RSS_FEEDS.OWNER_ID,
					RSS_FEEDS.TITLE, RSS_FEEDS.SITE_URL, RSS_FEEDS.FEED_URL)
				.values(user, parsed.title(), parsed.siteUrl(), url)
				.onConflict(RSS_FEEDS.OWNER_ID, RSS_FEEDS.FEED_URL)
				.doUpdate()
				.set(RSS_FEEDS.TITLE, excluded(RSS_FEEDS.TITLE))
				.returningResult(RSS_FEEDS.ID)
				.fetchSingle(RSS_FEEDS.ID));
			int activated = db.insertInto(RSS_SUBSCRIPTIONS, RSS_SUBSCRIPTIONS.USER_ID, RSS_SUBSCRIPTIONS.FEED_ID)
				.values(user, feed)
				.onConflict(RSS_SUBSCRIPTIONS.USER_ID, RSS_SUBSCRIPTIONS.FEED_ID)
				.doUpdate()
				.setNull(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT)
				.set(RSS_SUBSCRIPTIONS.SUBSCRIBED_AT, excluded(RSS_SUBSCRIPTIONS.SUBSCRIBED_AT))
				.where(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT.isNotNull())
				.execute();
			if (activated == 0) {
				checkExpectedCount(request, 0);
				return;
			}
			List<NewArticle> imported = List.of();
			if (requestedImportCount != null && requestedImportCount > 0) {
				imported = availableArticles(user, feed, parsed.articles()).stream()
					.sorted(Comparator.comparing(NewArticle::publishedAt,
							Comparator.nullsLast(Comparator.reverseOrder())))
					.limit(requestedImportCount)
					.toList();
			}
			else if (lookbackDays > 0) {
				int maxDays = oldestAge(parsed.articles(), fetched.capturedAt());
				imported = availableArticles(user, feed, parsed.articles()).stream()
					.filter(article -> age(article, fetched.capturedAt(), maxDays) <= lookbackDays)
					.toList();
			}
			checkExpectedCount(request, imported.size());
			UUID snapshot = snapshots.ingest(feed, fetched);
			articles.deliverRssEntries(user, snapshot, imported.stream().map(NewArticle::key).toList());
		});
		return Map.of("url", url, "title", parsed.title());
	}

	private Optional<UUID> findFeed(UUID user, String url, boolean lock) {
		// Keep an existing private subscription attached to its history if its URL is later added to the catalog.
		var query = db.select(RSS_FEEDS.ID)
			.from(RSS_FEEDS)
			.where(RSS_FEEDS.FEED_URL.eq(url))
			.and(RSS_FEEDS.OWNER_ID.isNull().or(RSS_FEEDS.OWNER_ID.eq(user)))
			.orderBy(RSS_FEEDS.OWNER_ID.asc().nullsLast())
			.limit(1);
		return (lock ? query.forUpdate() : query).fetchOptional(RSS_FEEDS.ID);
	}

	private static void checkExpectedCount(SubscribeRequest request, int importedArticleCount) {
		Integer expectedImportCount = request.importCount() != null ? request.importCount() : request.expectedCount();
		if (expectedImportCount != null && expectedImportCount != importedArticleCount) {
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

}

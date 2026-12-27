package kr.seheon.joobjoob.rss.internal;

import static kr.seheon.joobjoob.db.Tables.RSS_FEEDS;
import static kr.seheon.joobjoob.db.Tables.RSS_SUBSCRIPTIONS;
import static org.jooq.impl.DSL.currentOffsetDateTime;
import static org.jooq.impl.DSL.excluded;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kr.seheon.joobjoob.ErrorResponses;
import kr.seheon.joobjoob.SourceImages;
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

	record PreviewRequest(String url) {
	}

	/** {@code imageUrl} is a path on this API, absent when no image is stored for the source. */
	@Schema(requiredProperties = { "url", "title" })
	record CatalogFeed(String url, String title, String description, String imageUrl) {
	}

	@Schema(requiredProperties = { "url", "title", "availableArticleCount", "subscribed" })
	record Preview(String url, String title, int availableArticleCount, boolean subscribed) {
	}

	/** One of the caller's RSS subscriptions; {@code id} is the feed's. */
	@Schema(requiredProperties = { "id", "url", "title" })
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
	RssSubscriptions subscriptions(@AuthenticationPrincipal UUID user) {
		return new RssSubscriptions(db.select(RSS_FEEDS.ID, RSS_FEEDS.FEED_URL, RSS_FEEDS.TITLE)
			.from(RSS_SUBSCRIPTIONS)
			.join(RSS_FEEDS).on(RSS_FEEDS.ID.eq(RSS_SUBSCRIPTIONS.FEED_ID))
			.where(RSS_SUBSCRIPTIONS.USER_ID.eq(user))
			.and(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT.isNull())
			.orderBy(RSS_SUBSCRIPTIONS.SUBSCRIBED_AT, RSS_FEEDS.ID)
			.fetch(row -> new RssSubscription(row.value1(), row.value2(), row.value3())));
	}

	@GetMapping("/v1/rss-catalog")
	RssCatalog catalog() {
		return new RssCatalog(db.select(RSS_FEEDS.FEED_URL, RSS_FEEDS.TITLE, RSS_FEEDS.DESCRIPTION)
			.from(RSS_FEEDS)
			.where(RSS_FEEDS.RECOMMENDED.isTrue())
			.and(RSS_FEEDS.OWNER_ID.isNull())
			.orderBy(RSS_FEEDS.TITLE, RSS_FEEDS.FEED_URL)
			.fetch(row -> new CatalogFeed(row.value1(), row.value2(), row.value3(),
					SourceImages.of(URI.create(row.value1())))));
	}

	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.BAD_GATEWAY })
	@PostMapping("/v1/rss-subscriptions/preview")
	Preview preview(@AuthenticationPrincipal UUID user, @RequestBody PreviewRequest request) {
		String url = normalizedUrl(request == null ? null : request.url());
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
			return new Preview(url, subscribedTitle.get(), 0, true);
		}
		var fetched = snapshots.fetch(url);
		FeedParser.ParsedFeed parsed = fetched.parsed();
		int availableArticleCount = existing
			.map(feed -> availableArticles(user, feed, parsed.articles()))
			.orElse(parsed.articles())
			.size();
		return new Preview(url, parsed.title(), availableArticleCount, false);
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

	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.CONFLICT, HttpStatus.BAD_GATEWAY })
	@PostMapping("/v1/rss-subscriptions")
	@ResponseStatus(HttpStatus.CREATED)
	SubscribedFeed subscribe(@AuthenticationPrincipal UUID user,
			// Read as a map to refuse a non-integer importCount and the retired lookbackDays, which a record would
			// coerce or ignore; the contract still names the fields.
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(
					schema = @Schema(implementation = RssSubscribeRequest.class))) @RequestBody Map<String, Object> request) {
		String url = normalizedUrl(request.get("url"));
		if (!(request.get("importCount") instanceof Integer requestedImportCount)
				|| requestedImportCount < 0 || request.containsKey("lookbackDays")) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "가져올 소식 개수를 0 이상의 정수로 입력해 주세요.");
		}
		var fetched = snapshots.fetch(url);
		FeedParser.ParsedFeed parsed = fetched.parsed();
		UUID subscription = transaction.execute(status -> {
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
			List<NewArticle> imported = activated == 0 || requestedImportCount == 0 ? List.of()
					: availableArticles(user, feed, parsed.articles()).stream()
						.sorted(Comparator.comparing(NewArticle::publishedAt,
								Comparator.nullsLast(Comparator.reverseOrder())))
						.limit(requestedImportCount)
						.toList();
			if (imported.size() != requestedImportCount) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "피드가 변경됐어요. 가져올 소식을 다시 선택해 주세요.");
			}
			if (activated == 0) {
				return feed;
			}
			UUID snapshot = snapshots.ingest(feed, fetched);
			articles.deliverRssEntries(user, snapshot, imported.stream().map(NewArticle::key).toList());
			return feed;
		});
		return new SubscribedFeed(subscription, url, parsed.title());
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

	private List<NewArticle> availableArticles(UUID user, UUID feed, List<NewArticle> entries) {
		Set<String> seen = articles.receivedRssKeys(user, feed);
		return entries.stream().filter(article -> !seen.contains(article.key())).toList();
	}

	private static String normalizedUrl(Object value) {
		if (!(value instanceof String url)) {
			throw FeedException.invalidUrl();
		}
		return FeedUrls.normalize(url.strip());
	}

	@Schema(requiredProperties = { "subscriptions" })
	record RssSubscriptions(List<RssSubscription> subscriptions) {
	}

	@Schema(requiredProperties = { "feeds" })
	record RssCatalog(List<CatalogFeed> feeds) {
	}

	@Schema(requiredProperties = { "id", "url", "title" })
	record SubscribedFeed(UUID id, String url, String title) {
	}

	/** The body of {@code POST /v1/rss-subscriptions}, for the contract only. */
	record RssSubscribeRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String url,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "0",
					description = "How many of the feed's latest entries to import") int importCount) {
	}
}

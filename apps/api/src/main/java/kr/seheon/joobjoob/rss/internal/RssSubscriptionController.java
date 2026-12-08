package kr.seheon.joobjoob.rss.internal;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.seheon.joobjoob.feed.Articles;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RssSubscriptionController {

	record SubscribeRequest(String url) {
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

	/**
	 * Subscribes the caller to any RSS feed, in the catalog or not, and imports its current entries as Received.
	 * Nothing is stored unless the feed could be fetched and read.
	 */
	@PostMapping("/v1/rss-subscriptions")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, String> subscribe(@AuthenticationPrincipal UUID user, @RequestBody SubscribeRequest request) {
		if (request == null || request.url() == null) {
			throw FeedException.invalidUrl();
		}
		String url = FeedUrls.normalize(request.url().strip());
		FeedDownloader.Download download = downloader.download(url);
		FeedParser.ParsedFeed parsed = FeedParser.parse(download.body(), download.url());
		Instant fetchedAt = Instant.now();
		transaction.executeWithoutResult(status -> {
			// A catalog feed with this URL is shared; otherwise the feed is private to the caller.
			Feed feed = jdbc.sql("""
					select id, owner_id from rss_feeds
					where feed_url = :url and (owner_id is null or owner_id = :user)
					order by owner_id nulls first limit 1
					for update
					""")
				.param("url", url)
				.param("user", user)
				.query(Feed.class)
				.optional()
				.orElseGet(() -> jdbc.sql("""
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
			jdbc.sql("""
					update rss_feeds set last_checked_at = now(), last_successful_fetch_at = now() where id = ?
					""")
				.param(feed.id())
				.update();
			jdbc.sql("""
					insert into rss_subscriptions (user_id, feed_id) values (?, ?)
					on conflict (user_id, feed_id) do update set unsubscribed_at = null
					""")
				.params(user, feed.id())
				.update();
			UUID snapshot = jdbc.sql("""
					insert into rss_snapshots (feed_id, captured_at, content_hash, content_size, etag, last_modified)
					values (?, now(), ?, ?, ?, ?) returning id
					""")
				.params(feed.id(), sha256(download.body()), download.body().length, download.etag(),
						download.lastModified())
				.query(UUID.class)
				.single();
			articles.receiveFromSnapshot(feed.ownerId(), snapshot, parsed.articles(), user, fetchedAt);
		});
		return Map.of("url", url, "title", parsed.title());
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

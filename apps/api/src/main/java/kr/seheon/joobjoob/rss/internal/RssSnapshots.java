package kr.seheon.joobjoob.rss.internal;

import static kr.seheon.joobjoob.db.Tables.RSS_FEEDS;
import static kr.seheon.joobjoob.db.Tables.RSS_SNAPSHOTS;
import static kr.seheon.joobjoob.db.Tables.RSS_SUBSCRIPTIONS;
import static org.jooq.impl.DSL.currentOffsetDateTime;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import kr.seheon.joobjoob.feed.Articles;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;

@Component
class RssSnapshots {

	record FetchedFeed(FeedDownloader.Download download, FeedParser.ParsedFeed parsed, Instant capturedAt) {
	}

	private final FeedDownloader downloader;

	private final Articles articles;

	private final DSLContext db;

	RssSnapshots(FeedDownloader downloader, Articles articles, DSLContext db) {
		this.downloader = downloader;
		this.articles = articles;
		this.db = db;
	}

	FetchedFeed fetch(String url) {
		FeedDownloader.Download download = downloader.download(url);
		return new FetchedFeed(download, FeedParser.parse(download.body(), download.url()), Instant.now());
	}

	/** The caller holds the feed row lock and commits the snapshot and delivery together. */
	UUID ingest(UUID feed, FetchedFeed fetched) {
		FeedDownloader.Download download = fetched.download();
		db.update(RSS_FEEDS)
			.set(RSS_FEEDS.LAST_CHECKED_AT, currentOffsetDateTime())
			.set(RSS_FEEDS.LAST_SUCCESSFUL_FETCH_AT, currentOffsetDateTime())
			.where(RSS_FEEDS.ID.eq(feed))
			.execute();
		UUID snapshot = db.insertInto(RSS_SNAPSHOTS, RSS_SNAPSHOTS.FEED_ID, RSS_SNAPSHOTS.CAPTURED_AT,
				RSS_SNAPSHOTS.CONTENT_HASH, RSS_SNAPSHOTS.CONTENT_SIZE, RSS_SNAPSHOTS.ETAG,
				RSS_SNAPSHOTS.LAST_MODIFIED)
			.values(feed, fetched.capturedAt().atOffset(ZoneOffset.UTC), sha256(download.body()),
					(long) download.body().length, download.etag(), download.lastModified())
			.returningResult(RSS_SNAPSHOTS.ID)
			.fetchSingle(RSS_SNAPSHOTS.ID);
		articles.ingestRssSnapshot(snapshot, fetched.parsed().articles());
		var subscriptions = db.select(RSS_SUBSCRIPTIONS.USER_ID, RSS_SUBSCRIPTIONS.SUBSCRIBED_AT)
			.from(RSS_SUBSCRIPTIONS)
			.where(RSS_SUBSCRIPTIONS.FEED_ID.eq(feed))
			.and(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT.isNull())
			.orderBy(RSS_SUBSCRIPTIONS.USER_ID)
			.forUpdate().of(RSS_SUBSCRIPTIONS)
			.fetch();
		// Registration and its first observations share a transaction timestamp. Lookback handles those entries.
		for (var subscription : subscriptions) {
			articles.deliverNewRssEntries(subscription.get(RSS_SUBSCRIPTIONS.USER_ID), snapshot,
					subscription.get(RSS_SUBSCRIPTIONS.SUBSCRIBED_AT).toInstant());
		}
		return snapshot;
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

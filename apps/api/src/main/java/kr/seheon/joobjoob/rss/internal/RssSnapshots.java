package kr.seheon.joobjoob.rss.internal;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import kr.seheon.joobjoob.feed.Articles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class RssSnapshots {

	record FetchedFeed(FeedDownloader.Download download, FeedParser.ParsedFeed parsed, Instant at) {
	}

	private final FeedDownloader downloader;

	private final Articles articles;

	private final JdbcClient jdbc;

	RssSnapshots(FeedDownloader downloader, Articles articles, JdbcClient jdbc) {
		this.downloader = downloader;
		this.articles = articles;
		this.jdbc = jdbc;
	}

	FetchedFeed fetch(String url) {
		FeedDownloader.Download download = downloader.download(url);
		return new FetchedFeed(download, FeedParser.parse(download.body(), download.url()), Instant.now());
	}

	/** The caller holds the feed row lock and commits the snapshot and delivery together. */
	UUID ingest(UUID feed, FetchedFeed fetched) {
		FeedDownloader.Download download = fetched.download();
		jdbc.sql("""
				update rss_feeds set last_checked_at = now(), last_successful_fetch_at = now() where id = ?
				""").param(feed).update();
		UUID snapshot = jdbc.sql("""
				insert into rss_snapshots (feed_id, captured_at, content_hash, content_size, etag, last_modified)
				values (?, ?, ?, ?, ?, ?) returning id
				""")
			.params(feed, Timestamp.from(fetched.at()), sha256(download.body()), download.body().length, download.etag(),
					download.lastModified())
			.query(UUID.class)
			.single();
		articles.ingestRssSnapshot(snapshot, fetched.parsed().articles());
		articles.deliverNewRssEntries(snapshot);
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

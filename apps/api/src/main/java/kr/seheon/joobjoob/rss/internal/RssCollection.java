package kr.seheon.joobjoob.rss.internal;

import java.util.UUID;
import kr.seheon.joobjoob.feed.Articles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class RssCollection {

	private static final Logger log = LoggerFactory.getLogger(RssCollection.class);

	private record Source(UUID id, String url) {
	}

	private final RssSnapshots snapshots;

	private final Articles articles;

	private final JdbcClient jdbc;

	private final TransactionTemplate transaction;

	RssCollection(RssSnapshots snapshots, Articles articles, JdbcClient jdbc, TransactionTemplate transaction) {
		this.snapshots = snapshots;
		this.articles = articles;
		this.jdbc = jdbc;
		this.transaction = transaction;
	}

	@Scheduled(fixedDelayString = "${joobjoob.rss.collect-interval:PT15M}",
			initialDelayString = "${joobjoob.rss.collect-interval:PT15M}")
	void run() {
		var sources = jdbc.sql("""
				select f.id, f.feed_url as url from rss_feeds f
				where exists (select 1 from rss_subscriptions s where s.feed_id = f.id and s.unsubscribed_at is null)
				order by f.id
				""").query(Source.class).list();
		for (Source source : sources) {
			try {
				var fetched = snapshots.fetch(source.url());
				transaction.executeWithoutResult(status -> collect(source.id(), fetched));
			}
			catch (RuntimeException e) {
				String reason = e instanceof FeedException failure ? failure.getReason() : e.getClass().getSimpleName();
				log.warn("event=rss_collection_failed feed={} reason={}", source.id(), reason);
				try {
					jdbc.sql("update rss_feeds set last_checked_at = now() where id = ?").param(source.id()).update();
				}
				catch (RuntimeException writeFailure) {
					log.warn("event=rss_collection_check_record_failed feed={} reason={}", source.id(),
							writeFailure.getClass().getSimpleName());
				}
			}
		}
	}

	private void collect(UUID feed, RssSnapshots.FetchedFeed fetched) {
		var locked = jdbc.sql("select id from rss_feeds where id = ? for update").param(feed).query(UUID.class).optional();
		if (locked.isEmpty()) {
			return;
		}
		boolean subscribed = jdbc.sql("""
				select exists (select 1 from rss_subscriptions where feed_id = ? and unsubscribed_at is null)
				""").param(feed).query(Boolean.class).single();
		if (subscribed) {
			UUID snapshot = snapshots.ingest(feed, fetched);
			articles.deliverNewRssEntries(snapshot);
		}
	}

}

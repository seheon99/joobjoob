package kr.seheon.joobjoob.rss.internal;

import static kr.seheon.joobjoob.db.Tables.RSS_FEEDS;
import static kr.seheon.joobjoob.db.Tables.RSS_SUBSCRIPTIONS;
import static org.jooq.impl.DSL.currentOffsetDateTime;
import static org.jooq.impl.DSL.selectOne;

import java.util.UUID;
import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class RssCollection {

	private static final Logger log = LoggerFactory.getLogger(RssCollection.class);

	private record Source(UUID id, String url) {
	}

	private final RssSnapshots snapshots;

	private final DSLContext db;

	private final TransactionTemplate transaction;

	RssCollection(RssSnapshots snapshots, DSLContext db, TransactionTemplate transaction) {
		this.snapshots = snapshots;
		this.db = db;
		this.transaction = transaction;
	}

	@Scheduled(fixedDelayString = "${joobjoob.rss.collect-interval:PT15M}",
			initialDelayString = "${joobjoob.rss.collect-interval:PT15M}")
	void run() {
		var sources = db.select(RSS_FEEDS.ID, RSS_FEEDS.FEED_URL)
			.from(RSS_FEEDS)
			.whereExists(selectOne().from(RSS_SUBSCRIPTIONS)
				.where(RSS_SUBSCRIPTIONS.FEED_ID.eq(RSS_FEEDS.ID))
				.and(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT.isNull()))
			.orderBy(RSS_FEEDS.ID)
			.fetch(row -> new Source(row.value1(), row.value2()));
		for (Source source : sources) {
			try {
				var fetched = snapshots.fetch(source.url());
				transaction.executeWithoutResult(status -> collect(source.id(), fetched));
			}
			catch (RuntimeException e) {
				String reason = e instanceof FeedException failure ? failure.getReason() : e.getClass().getSimpleName();
				log.warn("event=rss_collection_failed feed={} reason={}", source.id(), reason);
				try {
					db.update(RSS_FEEDS)
						.set(RSS_FEEDS.LAST_CHECKED_AT, currentOffsetDateTime())
						.where(RSS_FEEDS.ID.eq(source.id()))
						.execute();
				}
				catch (RuntimeException writeFailure) {
					log.warn("event=rss_collection_check_record_failed feed={} reason={}", source.id(),
							writeFailure.getClass().getSimpleName());
				}
			}
		}
	}

	private void collect(UUID feed, RssSnapshots.FetchedFeed fetched) {
		var locked = db.select(RSS_FEEDS.ID).from(RSS_FEEDS).where(RSS_FEEDS.ID.eq(feed)).forUpdate().fetchOptional();
		if (locked.isEmpty()) {
			return;
		}
		boolean subscribed = db.fetchExists(selectOne().from(RSS_SUBSCRIPTIONS)
			.where(RSS_SUBSCRIPTIONS.FEED_ID.eq(feed))
			.and(RSS_SUBSCRIPTIONS.UNSUBSCRIBED_AT.isNull()));
		if (subscribed) {
			snapshots.ingest(feed, fetched);
		}
	}

}

package kr.seheon.joobjoob.feed;

import static kr.seheon.joobjoob.db.Tables.ARTICLE_OCCURRENCES;
import static kr.seheon.joobjoob.db.Tables.ARTICLES;
import static kr.seheon.joobjoob.db.Tables.MAILS;
import static kr.seheon.joobjoob.db.Tables.RSS_FEEDS;
import static kr.seheon.joobjoob.db.Tables.RSS_SNAPSHOTS;
import static kr.seheon.joobjoob.db.Tables.USER_ARTICLE_STATES;
import static kr.seheon.joobjoob.db.Tables.USERS;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.notExists;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.val;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Stores articles from a source and puts them in a user's feed as Received. */
@Service
public class Articles {

	private final DSLContext db;

	Articles(DSLContext db) {
		this.db = db;
	}

	/** Keys from this feed that already have a state for the recipient, including discarded articles. */
	public Set<String> receivedRssKeys(UUID recipient, UUID feed) {
		return Set.copyOf(db.selectDistinct(ARTICLE_OCCURRENCES.ARTICLE_KEY)
			.from(ARTICLE_OCCURRENCES)
			.join(RSS_SNAPSHOTS).on(RSS_SNAPSHOTS.ID.eq(ARTICLE_OCCURRENCES.SNAPSHOT_ID))
			.join(USER_ARTICLE_STATES).on(USER_ARTICLE_STATES.ARTICLE_ID.eq(ARTICLE_OCCURRENCES.ARTICLE_ID))
			.where(RSS_SNAPSHOTS.FEED_ID.eq(feed))
			.and(USER_ARTICLE_STATES.USER_ID.eq(recipient))
			.fetch(ARTICLE_OCCURRENCES.ARTICLE_KEY));
	}

	/**
	 * Records every entry in the snapshot and reuses articles seen in earlier snapshots of the feed.
	 * The caller must hold a lock on the feed.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void ingestRssSnapshot(UUID snapshot, List<NewArticle> entries) {
		var snapshotFeed = RSS_SNAPSHOTS.as("snapshot_feed");
		for (NewArticle article : entries) {
			UUID id = db.select(ARTICLE_OCCURRENCES.ARTICLE_ID)
				.from(ARTICLE_OCCURRENCES)
				.join(RSS_SNAPSHOTS).on(RSS_SNAPSHOTS.ID.eq(ARTICLE_OCCURRENCES.SNAPSHOT_ID))
				.where(RSS_SNAPSHOTS.FEED_ID.eq(db.select(snapshotFeed.FEED_ID)
					.from(snapshotFeed).where(snapshotFeed.ID.eq(snapshot))))
				.and(ARTICLE_OCCURRENCES.ARTICLE_KEY.eq(article.key()))
				.limit(1)
				.fetchOptional(ARTICLE_OCCURRENCES.ARTICLE_ID)
				.orElseGet(() -> insertRssArticle(snapshot, article));
			db.insertInto(ARTICLE_OCCURRENCES, ARTICLE_OCCURRENCES.ARTICLE_ID, ARTICLE_OCCURRENCES.SNAPSHOT_ID,
					ARTICLE_OCCURRENCES.ARTICLE_KEY)
				.values(id, snapshot, article.key())
				.onConflictDoNothing()
				.execute();
		}
	}

	private UUID insertRssArticle(UUID snapshot, NewArticle article) {
		var publishedAt = article.publishedAt() == null ? null : article.publishedAt().atOffset(ZoneOffset.UTC);
		return db.insertInto(ARTICLES, ARTICLES.OWNER_ID, ARTICLES.TITLE, ARTICLES.SUMMARY, ARTICLES.URL,
				ARTICLES.URL_HASH, ARTICLES.PUBLISHED_AT)
			.select(db.select(RSS_FEEDS.OWNER_ID, val(article.title(), ARTICLES.TITLE),
					val(article.summary(), ARTICLES.SUMMARY), val(article.url(), ARTICLES.URL),
					val(sha256(article.url()), ARTICLES.URL_HASH), val(publishedAt, ARTICLES.PUBLISHED_AT))
				.from(RSS_SNAPSHOTS)
				.join(RSS_FEEDS).on(RSS_FEEDS.ID.eq(RSS_SNAPSHOTS.FEED_ID))
				.where(RSS_SNAPSHOTS.ID.eq(snapshot)))
			.returningResult(ARTICLES.ID)
			.fetchSingle(ARTICLES.ID);
	}

	/** Delivers selected entries while the caller holds the recipient's active subscription lock. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void deliverRssEntries(UUID recipient, UUID snapshot, List<String> keys) {
		if (keys.isEmpty()) {
			return;
		}
		deliver(recipient, snapshot, ARTICLE_OCCURRENCES.ARTICLE_KEY.in(keys));
	}

	/** Delivers entries first observed after a subscription started. The caller holds the subscription lock. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void deliverNewRssEntries(UUID recipient, UUID snapshot, Instant subscribedAt) {
		var earlier = ARTICLE_OCCURRENCES.as("earlier");
		deliver(recipient, snapshot, notExists(selectOne().from(earlier)
			.where(earlier.ARTICLE_ID.eq(ARTICLES.ID))
			.and(earlier.OBSERVED_AT.le(subscribedAt.atOffset(ZoneOffset.UTC)))));
	}

	private void deliver(UUID recipient, UUID snapshot, Condition eligible) {
		db.insertInto(USER_ARTICLE_STATES, USER_ARTICLE_STATES.USER_ID, USER_ARTICLE_STATES.ARTICLE_ID,
				USER_ARTICLE_STATES.URL_HASH, USER_ARTICLE_STATES.SORT_AT)
			.select(db.select(val(recipient, USER_ARTICLE_STATES.USER_ID), ARTICLES.ID, ARTICLES.URL_HASH,
					coalesce(ARTICLES.PUBLISHED_AT, RSS_SNAPSHOTS.CAPTURED_AT))
				.from(RSS_SNAPSHOTS)
				.join(ARTICLE_OCCURRENCES).on(ARTICLE_OCCURRENCES.SNAPSHOT_ID.eq(RSS_SNAPSHOTS.ID))
				.join(ARTICLES).on(ARTICLES.ID.eq(ARTICLE_OCCURRENCES.ARTICLE_ID))
				.where(RSS_SNAPSHOTS.ID.eq(snapshot))
				.and(eligible))
			.onConflictDoNothing()
			.execute();
	}

	/**
	 * Records a letter's pieces as {@code recipient}'s private articles and makes each one Received. Every piece is
	 * keyed by its index in the letter, so receiving the same mail again creates nothing new. All pieces share the
	 * letter's received time; ids grow in insertion order, which keeps the letter's own order in the feed. With
	 * {@code rewrite} (reprocessing), a piece seen before is rewritten from the new parse while it's still Received.
	 */
	// shortcut: pieces a new parse no longer finds are kept as they are; delete them by hand if a fix shrinks a letter.
	@Transactional(propagation = Propagation.MANDATORY)
	public void receiveFromLetter(UUID recipient, UUID mail, Instant receivedAt, String sourceTitle,
			String parserVersion, List<LetterArticle> articles, boolean rewrite) {
		var received = receivedAt.atOffset(ZoneOffset.UTC);
		// Withdrawal locks the user before cascading through mail. Take the owner lock in that order.
		db.select(USERS.ID).from(USERS).where(USERS.ID.eq(recipient)).forKeyShare().fetchSingle();
		// Reprocessing and first receipt serialize on the same mail before reading its occurrences.
		db.select(MAILS.ID).from(MAILS).where(MAILS.ID.eq(mail)).forNoKeyUpdate().fetchSingle();
		for (int index = 0; index < articles.size(); index++) {
			LetterArticle article = articles.get(index);
			String key = String.valueOf(index);
			UUID existing = db.select(ARTICLE_OCCURRENCES.ARTICLE_ID)
				.from(ARTICLE_OCCURRENCES)
				.where(ARTICLE_OCCURRENCES.MAIL_ID.eq(mail).and(ARTICLE_OCCURRENCES.ARTICLE_KEY.eq(key)))
				.fetchOne(ARTICLE_OCCURRENCES.ARTICLE_ID);
			if (existing != null) {
				if (rewrite) {
					rewrite(recipient, existing, article, sourceTitle, parserVersion);
				}
				continue;
			}
			byte[] urlHash = sha256(article.url());
			UUID id = db.insertInto(ARTICLES, ARTICLES.OWNER_ID, ARTICLES.TITLE, ARTICLES.SUMMARY, ARTICLES.URL,
					ARTICLES.URL_HASH, ARTICLES.PUBLISHED_AT, ARTICLES.AD, ARTICLES.PARSER_VERSION, ARTICLES.SOURCE_TITLE)
				.values(recipient, article.title(), article.summary(), article.url(), urlHash, received, article.ad(),
						parserVersion, sourceTitle)
				.returningResult(ARTICLES.ID)
				.fetchSingle(ARTICLES.ID);
			db.insertInto(ARTICLE_OCCURRENCES, ARTICLE_OCCURRENCES.ARTICLE_ID, ARTICLE_OCCURRENCES.MAIL_ID,
					ARTICLE_OCCURRENCES.ARTICLE_KEY)
				.values(id, mail, key)
				.execute();
			db.insertInto(USER_ARTICLE_STATES, USER_ARTICLE_STATES.USER_ID, USER_ARTICLE_STATES.ARTICLE_ID,
					USER_ARTICLE_STATES.URL_HASH, USER_ARTICLE_STATES.SORT_AT)
				.values(recipient, id, urlHash, received)
				.execute();
		}
	}

	private void rewrite(UUID recipient, UUID id, LetterArticle article, String sourceTitle, String parserVersion) {
		var forRecipient = USER_ARTICLE_STATES.USER_ID.eq(recipient).and(USER_ARTICLE_STATES.ARTICLE_ID.eq(id));
		// Pick and Discard take the same row lock. Read the state after acquiring it.
		String state = db.select(USER_ARTICLE_STATES.STATE).from(USER_ARTICLE_STATES)
			.where(forRecipient)
			.forUpdate()
			.fetchOne(USER_ARTICLE_STATES.STATE);
		if (!"received".equals(state)) {
			return;
		}
		byte[] urlHash = sha256(article.url());
		db.update(ARTICLES)
			.set(ARTICLES.TITLE, article.title())
			.set(ARTICLES.SUMMARY, article.summary())
			.set(ARTICLES.URL, article.url())
			.set(ARTICLES.URL_HASH, urlHash)
			.set(ARTICLES.AD, article.ad())
			.set(ARTICLES.PARSER_VERSION, parserVersion)
			.set(ARTICLES.SOURCE_TITLE, sourceTitle)
			.where(ARTICLES.ID.eq(id))
			.execute();
		db.update(USER_ARTICLE_STATES).set(USER_ARTICLE_STATES.URL_HASH, urlHash).where(forRecipient).execute();
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}

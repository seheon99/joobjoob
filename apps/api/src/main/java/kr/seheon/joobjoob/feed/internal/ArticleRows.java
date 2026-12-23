package kr.seheon.joobjoob.feed.internal;

import static kr.seheon.joobjoob.db.Tables.ARTICLE_OCCURRENCES;
import static kr.seheon.joobjoob.db.Tables.ARTICLES;
import static kr.seheon.joobjoob.db.Tables.RSS_FEEDS;
import static kr.seheon.joobjoob.db.Tables.RSS_SNAPSHOTS;
import static kr.seheon.joobjoob.db.Tables.USER_ARTICLE_STATES;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.lateral;
import static org.jooq.impl.DSL.row;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.trueCondition;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.Record4;
import org.jooq.SelectField;
import org.jooq.SelectJoinStep;
import org.jooq.Table;

/**
 * The article card shared by the Feed and the Library: one select over a user's article states and one mapping, so
 * the two can't drift. Callers supply their own filters and ordering.
 */
final class ArticleRows {

	/** Where an article came from: kind is {@code rss} or {@code newsletter}. */
	@Schema(requiredProperties = { "kind" })
	record Source(String kind, String title, @JsonInclude(JsonInclude.Include.NON_NULL) UUID feedId) {
	}

	/** {@code ad} marks an Ad, shown with the 광고 label. */
	@Schema(requiredProperties = { "id", "title", "url", "ad", "source" })
	record FeedArticle(UUID id, String title, String summary, String url, String imageUrl, Instant publishedAt,
			boolean ad, Source source) {
	}

	private static final Table<Record1<UUID>> LATEST_OCCURRENCE = lateral(
			select(ARTICLE_OCCURRENCES.SNAPSHOT_ID).from(ARTICLE_OCCURRENCES)
				.where(ARTICLE_OCCURRENCES.ARTICLE_ID.eq(ARTICLES.ID))
				.orderBy(ARTICLE_OCCURRENCES.OBSERVED_AT.desc()).limit(1)).as("latest_occurrence");

	private static final Field<UUID> SNAPSHOT_ID = LATEST_OCCURRENCE.field(ARTICLE_OCCURRENCES.SNAPSHOT_ID);

	private static final Field<String> SOURCE_TITLE = coalesce(RSS_FEEDS.TITLE, ARTICLES.SOURCE_TITLE);

	private static final SelectField<FeedArticle> ARTICLE = row(ARTICLES.ID, ARTICLES.TITLE, ARTICLES.SUMMARY,
			ARTICLES.URL, ARTICLES.IMAGE_URL, ARTICLES.PUBLISHED_AT, ARTICLES.AD, SNAPSHOT_ID, SOURCE_TITLE,
			RSS_SNAPSHOTS.FEED_ID).mapping(ArticleRows::article);

	private ArticleRows() {
	}

	static SelectJoinStep<Record4<FeedArticle, String, OffsetDateTime, OffsetDateTime>> selectArticles(DSLContext db) {
		return db.select(ARTICLE, USER_ARTICLE_STATES.STATE, USER_ARTICLE_STATES.READ_AT,
				USER_ARTICLE_STATES.DECIDED_AT)
			.from(USER_ARTICLE_STATES)
			.join(ARTICLES).on(ARTICLES.ID.eq(USER_ARTICLE_STATES.ARTICLE_ID))
			.leftJoin(LATEST_OCCURRENCE).on(trueCondition())
			.leftJoin(RSS_SNAPSHOTS).on(RSS_SNAPSHOTS.ID.eq(SNAPSHOT_ID))
			.leftJoin(RSS_FEEDS).on(RSS_FEEDS.ID.eq(RSS_SNAPSHOTS.FEED_ID));
	}

	private static FeedArticle article(UUID id, String title, String summary, String url, String imageUrl,
			OffsetDateTime publishedAt, boolean ad, UUID snapshot, String sourceTitle, UUID feedId) {
		return new FeedArticle(id, title, summary, url, imageUrl, instant(publishedAt), ad,
				new Source(snapshot == null ? "newsletter" : "rss", sourceTitle, feedId));
	}

	static Instant instant(OffsetDateTime timestamp) {
		return timestamp == null ? null : timestamp.toInstant();
	}

}

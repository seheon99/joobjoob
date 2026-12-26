package kr.seheon.joobjoob.feed.internal;

import static kr.seheon.joobjoob.db.Tables.ARTICLE_STATE_CHANGES;
import static kr.seheon.joobjoob.db.Tables.USER_ARTICLE_STATES;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Stores a user's decision on an article and counts consumption from it. */
@Service
class ArticleStates {

	enum State {

		RECEIVED, PICKED, DISCARDED;

		String column() {
			return name().toLowerCase(Locale.ROOT);
		}

		static State of(String column) {
			return valueOf(column.toUpperCase(Locale.ROOT));
		}

	}

	@Schema(requiredProperties = { "articleId", "state", "changedAt" })
	record Stored(UUID articleId, State state, Instant changedAt) {
	}

	private final DSLContext db;

	ArticleStates(DSLContext db) {
		this.db = db;
	}

	/**
	 * Sets {@code user}'s article to {@code target}, stamped with {@code arrivedAt}. A write that leaves the state
	 * unchanged changes nothing. Empty when the article isn't among the user's articles.
	 */
	@Transactional
	Optional<Stored> write(UUID user, UUID article, State target, Instant arrivedAt) {
		var articleForUser = USER_ARTICLE_STATES.USER_ID.eq(user).and(USER_ARTICLE_STATES.ARTICLE_ID.eq(article));
		Optional<Stored> current = db.select(USER_ARTICLE_STATES.STATE, USER_ARTICLE_STATES.CHANGED_AT)
			.from(USER_ARTICLE_STATES)
			.where(articleForUser)
			.forUpdate()
			.fetchOptional(row -> new Stored(article, State.of(row.value1()), row.value2().toInstant()));
		if (current.isEmpty() || current.get().state() == target) {
			return current;
		}
		State from = current.get().state();
		var changedAt = arrivedAt.atOffset(ZoneOffset.UTC);
		db.update(USER_ARTICLE_STATES)
			.set(USER_ARTICLE_STATES.STATE, target.column())
			.set(USER_ARTICLE_STATES.CHANGED_AT, changedAt)
			.set(USER_ARTICLE_STATES.DECIDED_AT, target == State.RECEIVED ? null : changedAt)
			.where(articleForUser)
			.execute();
		db.insertInto(ARTICLE_STATE_CHANGES, ARTICLE_STATE_CHANGES.USER_ID, ARTICLE_STATE_CHANGES.ARTICLE_ID,
				ARTICLE_STATE_CHANGES.FROM_STATE, ARTICLE_STATE_CHANGES.TO_STATE, ARTICLE_STATE_CHANGES.CONSUMPTION,
				ARTICLE_STATE_CHANGES.CHANGED_AT)
			.values(user, article, from.column(), target.column(), consumption(from, target), changedAt)
			.execute();
		return Optional.of(new Stored(article, target, arrivedAt));
	}

	/** Only Received -> Picked/Discarded counts; a write back to Received takes it out again. */
	private static short consumption(State from, State to) {
		if (from == State.RECEIVED) {
			return 1;
		}
		return to == State.RECEIVED ? (short) -1 : (short) 0;
	}

}

package kr.seheon.joobjoob.newsletter.internal;

import static kr.seheon.joobjoob.db.Tables.NEWSLETTER_SUBSCRIPTIONS;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.currentOffsetDateTime;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.greatest;
import static org.jooq.impl.DSL.val;
import static org.jooq.impl.DSL.when;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.springframework.stereotype.Component;

/** Each user's subscription state per catalog newsletter, with when each state was last entered. */
@Component
class Subscriptions {

	enum State {

		REQUESTED, CONFIRMING, ACTIVE, NEEDS_ACTION, STALE, UNSUBSCRIBED;

		String value() {
			return name().toLowerCase(Locale.ROOT);
		}

		Field<OffsetDateTime> enteredAt() {
			return switch (this) {
				case REQUESTED -> NEWSLETTER_SUBSCRIPTIONS.REQUESTED_AT;
				case CONFIRMING -> NEWSLETTER_SUBSCRIPTIONS.CONFIRMING_AT;
				case ACTIVE -> NEWSLETTER_SUBSCRIPTIONS.ACTIVE_AT;
				case NEEDS_ACTION -> NEWSLETTER_SUBSCRIPTIONS.NEEDS_ACTION_AT;
				case STALE -> NEWSLETTER_SUBSCRIPTIONS.STALE_AT;
				case UNSUBSCRIBED -> NEWSLETTER_SUBSCRIPTIONS.UNSUBSCRIBED_AT;
			};
		}

	}

	/** {@code latestLetterAt} and {@code unsubscribeUrl} come from the newest letter, both null before one arrives. */
	record Subscription(State state, String lastError, Instant latestLetterAt, String unsubscribeUrl) {
	}

	private final DSLContext db;

	Subscriptions(DSLContext db) {
		this.db = db;
	}

	Map<String, Subscription> of(UUID user) {
		return db.select(NEWSLETTER_SUBSCRIPTIONS.NEWSLETTER_ID, NEWSLETTER_SUBSCRIPTIONS.STATE,
				NEWSLETTER_SUBSCRIPTIONS.LAST_ERROR, NEWSLETTER_SUBSCRIPTIONS.LAST_LETTER_AT,
				NEWSLETTER_SUBSCRIPTIONS.UNSUBSCRIBE_URL)
			.from(NEWSLETTER_SUBSCRIPTIONS)
			.where(NEWSLETTER_SUBSCRIPTIONS.USER_ID.eq(user))
			.fetchMap(NEWSLETTER_SUBSCRIPTIONS.NEWSLETTER_ID, row -> {
				OffsetDateTime latest = row.get(NEWSLETTER_SUBSCRIPTIONS.LAST_LETTER_AT);
				return new Subscription(State.valueOf(row.get(NEWSLETTER_SUBSCRIPTIONS.STATE).toUpperCase(Locale.ROOT)),
						row.get(NEWSLETTER_SUBSCRIPTIONS.LAST_ERROR), latest == null ? null : latest.toInstant(),
						row.get(NEWSLETTER_SUBSCRIPTIONS.UNSUBSCRIBE_URL));
			});
	}

	/** Starts (or restarts) a subscription as requested. */
	void request(UUID user, String newsletter) {
		db.insertInto(NEWSLETTER_SUBSCRIPTIONS)
			.set(NEWSLETTER_SUBSCRIPTIONS.USER_ID, user)
			.set(NEWSLETTER_SUBSCRIPTIONS.NEWSLETTER_ID, newsletter)
			.set(NEWSLETTER_SUBSCRIPTIONS.STATE, State.REQUESTED.value())
			.set(NEWSLETTER_SUBSCRIPTIONS.REQUESTED_AT, currentOffsetDateTime())
			.onConflict(NEWSLETTER_SUBSCRIPTIONS.USER_ID, NEWSLETTER_SUBSCRIPTIONS.NEWSLETTER_ID)
			.doUpdate()
			.set(NEWSLETTER_SUBSCRIPTIONS.STATE, State.REQUESTED.value())
			.setNull(NEWSLETTER_SUBSCRIPTIONS.LAST_ERROR)
			.set(NEWSLETTER_SUBSCRIPTIONS.REQUESTED_AT, currentOffsetDateTime())
			.execute();
	}

	/** Moves a still-requested subscription on after its signup; a confirmation that already arrived wins. */
	void signedUp(UUID user, String newsletter, State state, String error) {
		move(user, newsletter, state, error, EnumSet.of(State.REQUESTED));
	}

	void confirmed(UUID user, String newsletter) {
		move(user, newsletter, State.CONFIRMING, null, EnumSet.of(State.REQUESTED, State.NEEDS_ACTION, State.CONFIRMING));
	}

	/** A confirmation that couldn't be followed never knocks back an active or unsubscribed subscription. */
	void confirmationFailed(UUID user, String newsletter, String error) {
		move(user, newsletter, State.NEEDS_ACTION, error,
				EnumSet.of(State.REQUESTED, State.CONFIRMING, State.NEEDS_ACTION, State.STALE));
	}

	/**
	 * A parsed letter records its arrival and makes any existing subscription active, including an unsubscribed one,
	 * when it was received after the subscription entered its current state.
	 * Only the newest letter sets the date and the unsubscribe link, so reprocessing an old letter never moves them
	 * back; a letter without an http(s) link keeps the last one.
	 */
	void letterParsed(UUID user, String newsletter, Instant receivedAt, String unsubscribeUrl) {
		var received = receivedAt.atOffset(ZoneOffset.UTC);
		var lastLetter = NEWSLETTER_SUBSCRIPTIONS.LAST_LETTER_AT;
		var unsubscribe = NEWSLETTER_SUBSCRIPTIONS.UNSUBSCRIBE_URL;
		db.update(NEWSLETTER_SUBSCRIPTIONS)
			.set(unsubscribe, when(lastLetter.isNull().or(lastLetter.le(received)),
					coalesce(val(unsubscribeUrl, unsubscribe), unsubscribe)).otherwise(unsubscribe))
			.set(lastLetter, greatest(lastLetter, val(received)))
			.where(subscription(user, newsletter))
			.execute();

		// Received times are whole seconds. Compare at the same precision so a letter arriving in the
		// second of a transition can activate the subscription.
		var state = NEWSLETTER_SUBSCRIPTIONS.STATE;
		var enteredAt = when(state.eq(State.REQUESTED.value()), State.REQUESTED.enteredAt())
			.when(state.eq(State.CONFIRMING.value()), State.CONFIRMING.enteredAt())
			.when(state.eq(State.NEEDS_ACTION.value()), State.NEEDS_ACTION.enteredAt())
			.when(state.eq(State.STALE.value()), State.STALE.enteredAt())
			.when(state.eq(State.UNSUBSCRIBED.value()), State.UNSUBSCRIBED.enteredAt());
		var enteredAtSecond = field("date_trunc('second', {0})", enteredAt.getDataType(), enteredAt);
		db.update(NEWSLETTER_SUBSCRIPTIONS)
			.set(state, State.ACTIVE.value())
			.setNull(NEWSLETTER_SUBSCRIPTIONS.LAST_ERROR)
			.set(State.ACTIVE.enteredAt(), currentOffsetDateTime())
			.where(subscription(user, newsletter).and(state.ne(State.ACTIVE.value()))
				.and(enteredAtSecond.le(received)))
			.execute();
	}

	/** Marks a subscription unsubscribed; false when the user never subscribed. */
	boolean unsubscribed(UUID user, String newsletter) {
		return move(user, newsletter, State.UNSUBSCRIBED, null, EnumSet.allOf(State.class)) > 0;
	}

	/**
	 * Moves {@code newsletter}'s active and confirming subscriptions whose newest letter, confirmation or activation
	 * is older than {@code before} to stale, returning their users. A stale subscription isn't moved again.
	 */
	List<UUID> markStale(String newsletter, Instant before) {
		return db.update(NEWSLETTER_SUBSCRIPTIONS)
			.set(NEWSLETTER_SUBSCRIPTIONS.STATE, State.STALE.value())
			.set(State.STALE.enteredAt(), currentOffsetDateTime())
			.where(NEWSLETTER_SUBSCRIPTIONS.NEWSLETTER_ID.eq(newsletter)
				.and(NEWSLETTER_SUBSCRIPTIONS.STATE.in(State.ACTIVE.value(), State.CONFIRMING.value()))
				.and(greatest(NEWSLETTER_SUBSCRIPTIONS.LAST_LETTER_AT, State.CONFIRMING.enteredAt(),
						State.ACTIVE.enteredAt()).lt(before.atOffset(ZoneOffset.UTC))))
			.returningResult(NEWSLETTER_SUBSCRIPTIONS.USER_ID)
			.fetch(NEWSLETTER_SUBSCRIPTIONS.USER_ID);
	}

	/** Moves the subscription to {@code state} only while it is in one of {@code from}. */
	private int move(UUID user, String newsletter, State state, String error, Set<State> from) {
		return db.update(NEWSLETTER_SUBSCRIPTIONS)
			.set(NEWSLETTER_SUBSCRIPTIONS.STATE, state.value())
			.set(NEWSLETTER_SUBSCRIPTIONS.LAST_ERROR, error)
			.set(state.enteredAt(), currentOffsetDateTime())
			.where(subscription(user, newsletter)
				.and(NEWSLETTER_SUBSCRIPTIONS.STATE.in(from.stream().map(State::value).toList())))
			.execute();
	}

	private static Condition subscription(UUID user, String newsletter) {
		return NEWSLETTER_SUBSCRIPTIONS.USER_ID.eq(user).and(NEWSLETTER_SUBSCRIPTIONS.NEWSLETTER_ID.eq(newsletter));
	}

}

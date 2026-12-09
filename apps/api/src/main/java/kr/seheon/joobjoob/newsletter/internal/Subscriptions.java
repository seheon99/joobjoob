package kr.seheon.joobjoob.newsletter.internal;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Each user's subscription state per catalog newsletter, with when each state was last entered. */
@Component
class Subscriptions {

	enum State {

		REQUESTED, CONFIRMING, ACTIVE, NEEDS_ACTION, STALE, UNSUBSCRIBED;

		String value() {
			return name().toLowerCase(Locale.ROOT);
		}

		/** The column holding when this state was last entered; built from the enum, never from input. */
		String enteredAt() {
			return value() + "_at";
		}

	}

	/** {@code latestLetterAt} and {@code unsubscribeUrl} come from the newest letter, both null before one arrives. */
	record Subscription(State state, String lastError, Instant latestLetterAt, String unsubscribeUrl) {
	}

	private final JdbcClient jdbc;

	Subscriptions(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Map<String, Subscription> of(UUID user) {
		return jdbc.sql("""
				select newsletter_id, state, last_error, last_letter_at, unsubscribe_url
				from newsletter_subscriptions where user_id = ?
				""")
			.param(user)
			.query((rs, i) -> {
				Timestamp latest = rs.getTimestamp("last_letter_at");
				return Map.entry(rs.getString("newsletter_id"),
						new Subscription(State.valueOf(rs.getString("state").toUpperCase(Locale.ROOT)),
								rs.getString("last_error"), latest == null ? null : latest.toInstant(),
								rs.getString("unsubscribe_url")));
			})
			.list()
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	/** Starts (or restarts) a subscription as requested. */
	void request(UUID user, String newsletter) {
		jdbc.sql("""
				insert into newsletter_subscriptions (user_id, newsletter_id, state, requested_at) values (?, ?, 'requested', now())
				on conflict (user_id, newsletter_id)
				do update set state = 'requested', last_error = null, requested_at = now()
				""").params(user, newsletter).update();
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
		Timestamp received = Timestamp.from(receivedAt);
		jdbc.sql("""
				update newsletter_subscriptions
				set unsubscribe_url = case when last_letter_at is null or last_letter_at <= ?
				                           then coalesce(?, unsubscribe_url) else unsubscribe_url end,
				    last_letter_at = greatest(last_letter_at, ?)
				where user_id = ? and newsletter_id = ?
				""").params(received, unsubscribeUrl, received, user, newsletter).update();
		// Only a letter received since the current state was entered moves it, so reprocessing an old letter never
		// undoes a later unsubscribe or stale. Received times are whole seconds, hence the truncation.
		jdbc.sql("""
				update newsletter_subscriptions set state = 'active', last_error = null, active_at = now()
				where user_id = ? and newsletter_id = ? and state <> 'active'
				  and ? >= date_trunc('second', case state
				      when 'requested' then requested_at when 'confirming' then confirming_at
				      when 'needs_action' then needs_action_at when 'stale' then stale_at
				      when 'unsubscribed' then unsubscribed_at end)
				""").params(user, newsletter, received).update();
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
		return jdbc.sql("""
				update newsletter_subscriptions set state = 'stale', stale_at = now()
				where newsletter_id = ? and state in ('active', 'confirming')
				  and greatest(last_letter_at, confirming_at, active_at) < ?
				returning user_id
				""").params(newsletter, Timestamp.from(before)).query(UUID.class).list();
	}

	/** Moves the subscription to {@code state} only while it is in one of {@code from}. */
	private int move(UUID user, String newsletter, State state, String error, Set<State> from) {
		return jdbc.sql("update newsletter_subscriptions set state = :state, last_error = :error, " + state.enteredAt()
				+ " = now() where user_id = :user and newsletter_id = :newsletter and state in (:from)")
			.param("state", state.value())
			.param("error", error)
			.param("user", user)
			.param("newsletter", newsletter)
			.param("from", from.stream().map(State::value).toList())
			.update();
	}

}

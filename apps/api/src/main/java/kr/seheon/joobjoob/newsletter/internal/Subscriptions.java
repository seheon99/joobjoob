package kr.seheon.joobjoob.newsletter.internal;

import java.util.Locale;
import java.util.Map;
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

	record Subscription(State state, String lastError) {
	}

	private final JdbcClient jdbc;

	Subscriptions(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Map<String, Subscription> of(UUID user) {
		return jdbc.sql("select newsletter_id, state, last_error from newsletter_subscriptions where user_id = ?")
			.param(user)
			.query((rs, i) -> Map.entry(rs.getString("newsletter_id"),
					new Subscription(State.valueOf(rs.getString("state").toUpperCase(Locale.ROOT)),
							rs.getString("last_error"))))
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
		move(user, newsletter, state, error, "state = 'requested'");
	}

	void confirmed(UUID user, String newsletter) {
		move(user, newsletter, State.CONFIRMING, null, "state in ('requested', 'needs_action', 'confirming')");
	}

	void confirmationFailed(UUID user, String newsletter, String error) {
		move(user, newsletter, State.NEEDS_ACTION, error, "true");
	}

	/** A parsed letter makes any existing subscription active, including an unsubscribed one. */
	void letterParsed(UUID user, String newsletter) {
		move(user, newsletter, State.ACTIVE, null, "state <> 'active'");
	}

	private void move(UUID user, String newsletter, State state, String error, String when) {
		jdbc.sql("update newsletter_subscriptions set state = ?, last_error = ?, " + state.enteredAt() + " = now() "
				+ "where user_id = ? and newsletter_id = ? and " + when)
			.params(state.value(), error, user, newsletter)
			.update();
	}

}

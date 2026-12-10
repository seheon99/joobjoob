package kr.seheon.joobjoob.feed.internal;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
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

	record Stored(UUID articleId, State state, Instant changedAt) {
	}

	private final JdbcClient jdbc;

	ArticleStates(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Sets {@code user}'s article to {@code target}, stamped with {@code arrivedAt}. A write that leaves the state
	 * unchanged changes nothing. Empty when the article isn't among the user's articles.
	 */
	@Transactional
	Optional<Stored> write(UUID user, UUID article, State target, Instant arrivedAt) {
		Optional<Stored> current = jdbc.sql("""
				select state, changed_at from user_article_states where user_id = ? and article_id = ? for update
				""")
			.params(user, article)
			.query((rs, row) -> new Stored(article, State.of(rs.getString("state")),
					rs.getTimestamp("changed_at").toInstant()))
			.optional();
		if (current.isEmpty() || current.get().state() == target) {
			return current;
		}
		State from = current.get().state();
		Timestamp changedAt = Timestamp.from(arrivedAt);
		Timestamp decidedAt = target == State.RECEIVED ? null : changedAt;
		jdbc.sql("""
				update user_article_states set state = ?, changed_at = ?, decided_at = ?
				where user_id = ? and article_id = ?
				""")
			.params(target.column(), changedAt, decidedAt, user, article)
			.update();
		jdbc.sql("""
				insert into article_state_changes (user_id, article_id, from_state, to_state, consumption, changed_at)
				values (?, ?, ?, ?, ?, ?)
				""")
			.params(user, article, from.column(), target.column(), consumption(from, target), changedAt)
			.update();
		return Optional.of(new Stored(article, target, arrivedAt));
	}

	/** Only Received -> Picked/Discarded counts; a write back to Received takes it out again. */
	private static int consumption(State from, State to) {
		if (from == State.RECEIVED) {
			return 1;
		}
		return to == State.RECEIVED ? -1 : 0;
	}

}

package kr.seheon.joobjoob.feed;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * A user's consumption: decisions that moved an article from Received to Picked or Discarded, minus the ones undone.
 * Only the server decides what counts, when it stores an article state write.
 */
@Component
public class Consumption {

	private final JdbcClient jdbc;

	Consumption(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** {@code user}'s consumption from state changes that arrived in {@code [from, to)}. */
	public long count(UUID user, Instant from, Instant to) {
		return jdbc.sql("""
				select coalesce(sum(consumption), 0) from article_state_changes
				where user_id = ? and changed_at >= ? and changed_at < ?
				""")
			.params(user, Timestamp.from(from), Timestamp.from(to))
			.query(Long.class)
			.single();
	}

}

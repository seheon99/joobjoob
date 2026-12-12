package kr.seheon.joobjoob.feed;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Counts articles when they first become available to a user, including historical imports. */
@Component
public class Inflow {

	private final JdbcClient jdbc;

	Inflow(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Articles that became available to the user in {@code [from, to)}. */
	public long count(UUID user, Instant from, Instant to) {
		return jdbc.sql("""
				select count(*) from user_article_states
				where user_id = ? and created_at >= ? and created_at < ?
				""")
			.params(user, Timestamp.from(from), Timestamp.from(to))
			.query(Long.class)
			.single();
	}

}

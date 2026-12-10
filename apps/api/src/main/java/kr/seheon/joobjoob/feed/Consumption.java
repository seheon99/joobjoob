package kr.seheon.joobjoob.feed;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import kr.seheon.joobjoob.identity.UserWithdrawing;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * A user's consumption: decisions that moved an article from Received to Picked or Discarded, minus the ones undone.
 * Only the server decides what counts, when it stores an article state write.
 */
@Component
public class Consumption {

	/** The Monday (Asia/Seoul) of the week a state change arrived in; the one definition of a week for consumption. */
	private static final String WEEK_START = "date_trunc('week', changed_at at time zone 'Asia/Seoul')::date";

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

	/**
	 * Everyone's consumption in the week starting on Monday {@code weekStart} (Asia/Seoul), including withdrawn users,
	 * whose decisions survive only as weekly totals.
	 */
	public long weekTotal(LocalDate weekStart) {
		return jdbc.sql("""
				select coalesce((select sum(consumption) from article_state_changes
				                 where %s = ?::date), 0)
				     + coalesce((select consumption from withdrawn_weekly_consumption where week_start = ?::date), 0)
				""".formatted(WEEK_START))
			.params(weekStart, weekStart)
			.query(Long.class)
			.single();
	}

	/**
	 * Folds a withdrawing user's state changes into weekly totals before they are deleted with the user. A user's own
	 * rows, with their exact times, can't be shown to be anonymous, so only the totals are kept.
	 */
	@EventListener
	void on(UserWithdrawing event) {
		jdbc.sql("""
				insert into withdrawn_weekly_consumption (week_start, consumption)
				select %s, sum(consumption) from article_state_changes where user_id = ?
				group by 1
				on conflict (week_start)
				do update set consumption = withdrawn_weekly_consumption.consumption + excluded.consumption
				""".formatted(WEEK_START))
			.param(event.user())
			.update();
	}

}

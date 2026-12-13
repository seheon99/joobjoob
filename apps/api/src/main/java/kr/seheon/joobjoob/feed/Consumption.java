package kr.seheon.joobjoob.feed;

import static kr.seheon.joobjoob.db.Tables.ARTICLE_STATE_CHANGES;
import static kr.seheon.joobjoob.db.Tables.WITHDRAWN_WEEKLY_CONSUMPTION;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.excluded;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.sum;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import kr.seheon.joobjoob.identity.UserWithdrawing;
import org.springframework.context.event.EventListener;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.springframework.stereotype.Component;

/**
 * A user's consumption: decisions that moved an article from Received to Picked or Discarded, minus the ones undone.
 * Only the server decides what counts, when it stores an article state write.
 */
@Component
public class Consumption {

	/** The Monday (Asia/Seoul) of the week a state change arrived in; the one definition of a week for consumption. */
	private static final Field<LocalDate> WEEK_START = field("date_trunc('week', {0} at time zone 'Asia/Seoul')::date",
			LocalDate.class, ARTICLE_STATE_CHANGES.CHANGED_AT);

	private final DSLContext db;

	Consumption(DSLContext db) {
		this.db = db;
	}

	/** {@code user}'s consumption from state changes that arrived in {@code [from, to)}. */
	public long count(UUID user, Instant from, Instant to) {
		return db.select(coalesce(sum(ARTICLE_STATE_CHANGES.CONSUMPTION), 0).cast(Long.class))
			.from(ARTICLE_STATE_CHANGES)
			.where(ARTICLE_STATE_CHANGES.USER_ID.eq(user))
			.and(ARTICLE_STATE_CHANGES.CHANGED_AT.ge(from.atOffset(ZoneOffset.UTC)))
			.and(ARTICLE_STATE_CHANGES.CHANGED_AT.lt(to.atOffset(ZoneOffset.UTC)))
			.fetchSingle().value1();
	}

	/**
	 * Everyone's consumption in the week starting on Monday {@code weekStart} (Asia/Seoul), including withdrawn users,
	 * whose decisions survive only as weekly totals.
	 */
	public long weekTotal(LocalDate weekStart) {
		Field<Long> active = db.select(sum(ARTICLE_STATE_CHANGES.CONSUMPTION).cast(Long.class))
			.from(ARTICLE_STATE_CHANGES).where(WEEK_START.eq(weekStart)).asField();
		Field<Long> withdrawn = db.select(WITHDRAWN_WEEKLY_CONSUMPTION.CONSUMPTION)
			.from(WITHDRAWN_WEEKLY_CONSUMPTION)
			.where(WITHDRAWN_WEEKLY_CONSUMPTION.WEEK_START.eq(weekStart)).asField();
		return db.select(coalesce(active, 0L).add(coalesce(withdrawn, 0L))).fetchSingle().value1();
	}

	/**
	 * Folds a withdrawing user's state changes into weekly totals before they are deleted with the user. A user's own
	 * rows, with their exact times, can't be shown to be anonymous, so only the totals are kept.
	 */
	@EventListener
	void on(UserWithdrawing event) {
		db.insertInto(WITHDRAWN_WEEKLY_CONSUMPTION, WITHDRAWN_WEEKLY_CONSUMPTION.WEEK_START,
				WITHDRAWN_WEEKLY_CONSUMPTION.CONSUMPTION)
			.select(db.select(WEEK_START, sum(ARTICLE_STATE_CHANGES.CONSUMPTION).cast(Long.class))
				.from(ARTICLE_STATE_CHANGES)
				.where(ARTICLE_STATE_CHANGES.USER_ID.eq(event.user()))
				.groupBy(WEEK_START))
			.onConflict(WITHDRAWN_WEEKLY_CONSUMPTION.WEEK_START)
			.doUpdate()
			.set(WITHDRAWN_WEEKLY_CONSUMPTION.CONSUMPTION,
					WITHDRAWN_WEEKLY_CONSUMPTION.CONSUMPTION.add(excluded(WITHDRAWN_WEEKLY_CONSUMPTION.CONSUMPTION)))
			.execute();
	}

}

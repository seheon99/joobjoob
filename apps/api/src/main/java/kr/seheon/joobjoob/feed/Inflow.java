package kr.seheon.joobjoob.feed;

import static kr.seheon.joobjoob.db.Tables.USER_ARTICLE_STATES;
import static org.jooq.impl.DSL.countLarge;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;

/** Counts articles when they first become available to a user, including historical imports. */
@Component
public class Inflow {

	private final DSLContext db;

	Inflow(DSLContext db) {
		this.db = db;
	}

	/** Articles that became available to the user in {@code [from, to)}. */
	public long count(UUID user, Instant from, Instant to) {
		return db.select(countLarge())
			.from(USER_ARTICLE_STATES)
			.where(USER_ARTICLE_STATES.USER_ID.eq(user))
			.and(USER_ARTICLE_STATES.CREATED_AT.ge(from.atOffset(ZoneOffset.UTC)))
			.and(USER_ARTICLE_STATES.CREATED_AT.lt(to.atOffset(ZoneOffset.UTC)))
			.fetchSingle().value1();
	}

}

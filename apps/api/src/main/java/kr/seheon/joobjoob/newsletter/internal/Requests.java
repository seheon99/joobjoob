package kr.seheon.joobjoob.newsletter.internal;

import static kr.seheon.joobjoob.db.Tables.NEWSLETTER_REQUESTS;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Record5;
import org.springframework.stereotype.Component;

/** Users' requests for newsletters outside the catalog; the operator moves them on with SQL. */
@Component
class Requests {

	enum Status {

		REQUESTED, ADDED, DECLINED

	}

	/** {@code newsletterId} is set once ADDED; {@code reason} only ever on DECLINED. */
	record Request(UUID id, String nameOrUrl, Status status, String newsletterId, String reason) {
	}

	private final DSLContext db;

	Requests(DSLContext db) {
		this.db = db;
	}

	Request create(UUID user, String nameOrUrl) {
		return db.insertInto(NEWSLETTER_REQUESTS, NEWSLETTER_REQUESTS.USER_ID, NEWSLETTER_REQUESTS.NAME_OR_URL)
			.values(user, nameOrUrl)
			.returningResult(NEWSLETTER_REQUESTS.ID, NEWSLETTER_REQUESTS.NAME_OR_URL, NEWSLETTER_REQUESTS.STATUS,
				NEWSLETTER_REQUESTS.NEWSLETTER_ID, NEWSLETTER_REQUESTS.REASON)
			.fetchSingle(Requests::map);
	}

	/** The user's requests, oldest first. */
	List<Request> of(UUID user) {
		return db.select(NEWSLETTER_REQUESTS.ID, NEWSLETTER_REQUESTS.NAME_OR_URL, NEWSLETTER_REQUESTS.STATUS,
				NEWSLETTER_REQUESTS.NEWSLETTER_ID, NEWSLETTER_REQUESTS.REASON)
			.from(NEWSLETTER_REQUESTS)
			.where(NEWSLETTER_REQUESTS.USER_ID.eq(user))
			.orderBy(NEWSLETTER_REQUESTS.REQUESTED_AT, NEWSLETTER_REQUESTS.ID)
			.fetch(Requests::map);
	}

	private static Request map(Record5<UUID, String, String, String, String> row) {
		return new Request(row.get(NEWSLETTER_REQUESTS.ID), row.get(NEWSLETTER_REQUESTS.NAME_OR_URL),
				Status.valueOf(row.get(NEWSLETTER_REQUESTS.STATUS).toUpperCase(Locale.ROOT)),
				row.get(NEWSLETTER_REQUESTS.NEWSLETTER_ID), row.get(NEWSLETTER_REQUESTS.REASON));
	}

}

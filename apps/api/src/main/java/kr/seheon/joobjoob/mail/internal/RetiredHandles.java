package kr.seheon.joobjoob.mail.internal;

import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;
import static kr.seheon.joobjoob.db.Tables.RETIRED_HANDLES;

import java.util.Collection;
import java.util.Set;
import kr.seheon.joobjoob.identity.UserWithdrawing;
import org.jooq.DSLContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Full local parts of withdrawn users' addresses. Stalwart keeps each account until the operator deletes it by hand,
 * and this keeps the local part taken after that, so mail still sent to the old address never reaches a new owner.
 */
@Component
class RetiredHandles {

	private final DSLContext db;

	RetiredHandles(DSLContext db) {
		this.db = db;
	}

	@EventListener
	void on(UserWithdrawing event) {
		db.insertInto(RETIRED_HANDLES, RETIRED_HANDLES.HANDLE)
			.select(db.select(PERSONAL_ADDRESSES.HANDLE)
				.from(PERSONAL_ADDRESSES)
				.where(PERSONAL_ADDRESSES.USER_ID.eq(event.user())))
			.onConflictDoNothing()
			.execute();
	}

	Set<String> retired(Collection<String> localParts) {
		if (localParts.isEmpty()) {
			return Set.of();
		}
		return db.select(RETIRED_HANDLES.HANDLE)
			.from(RETIRED_HANDLES)
			.where(RETIRED_HANDLES.HANDLE.in(localParts))
			.fetchSet(RETIRED_HANDLES.HANDLE);
	}

}

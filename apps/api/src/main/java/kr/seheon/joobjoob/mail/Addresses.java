package kr.seheon.joobjoob.mail;

import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;

import java.util.Optional;
import java.util.UUID;
import kr.seheon.joobjoob.mail.internal.Stalwart;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;

/** What other modules may read about a user's personal address. */
@Component
public class Addresses {

	private final DSLContext db;

	private final Stalwart stalwart;

	Addresses(DSLContext db, Stalwart stalwart) {
		this.db = db;
		this.stalwart = stalwart;
	}

	/** The user's issued address and display name (null when cleared), if an address was issued. */
	public Optional<Address> of(UUID user) {
		return db.select(PERSONAL_ADDRESSES.HANDLE, PERSONAL_ADDRESSES.DISPLAY_NAME)
			.from(PERSONAL_ADDRESSES)
			.where(PERSONAL_ADDRESSES.USER_ID.eq(user))
			.fetchOptional(r -> new Address(r.value1() + "@" + stalwart.domain(), r.value2()));
	}

	public record Address(String address, String displayName) {
	}

}

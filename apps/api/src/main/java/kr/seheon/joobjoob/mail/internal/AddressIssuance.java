package kr.seheon.joobjoob.mail.internal;

import static kr.seheon.joobjoob.db.Sequences.PERSONAL_ADDRESS_NUMBER_SEQ;
import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;
import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS;
import static kr.seheon.joobjoob.db.Tables.USERS;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.seheon.joobjoob.mail.internal.PersonalAddresses.Address;
import org.jooq.DSLContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Persists an issuance intent before provisioning outside the database. */
@Component
class AddressIssuance {

	private final DSLContext db;

	private final Stalwart stalwart;

	private final RetiredHandles retiredHandles;

	AddressIssuance(DSLContext db, Stalwart stalwart, RetiredHandles retiredHandles) {
		this.db = db;
		this.stalwart = stalwart;
		this.retiredHandles = retiredHandles;
	}

	@Transactional
	Reservation reserve(UUID user, String handle, String displayName) {
		if (db.fetchExists(PERSONAL_ADDRESSES, PERSONAL_ADDRESSES.USER_ID.eq(user))) {
			return new Reservation(null, null, null, null);
		}
		Long number = db.nextval(PERSONAL_ADDRESS_NUMBER_SEQ);
		db.insertInto(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS)
			.set(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.USER_ID, user)
			.set(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.ADDRESS_NUMBER, number)
			.set(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.USER_HANDLE, handle)
			.set(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.DISPLAY_NAME, displayName)
			.onConflict(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.USER_ID).doNothing()
			.execute();
		// A prior request may have persisted this intent before Stalwart was unavailable. Retry its
		// exact number and handle; never allocate a replacement intent for the same user.
		return db.select(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.ADDRESS_NUMBER,
				PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.USER_HANDLE,
				PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.DISPLAY_NAME,
				PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.RESERVATION_MARKER)
			.from(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS)
			.where(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.USER_ID.eq(user))
			.fetchSingle(r -> new Reservation(r.value1(), r.value2(), r.value3(), r.value4()));
	}

	/** Finalizes the durable intent; Stalwart refuses an occupied name, so ambiguous success remains fail-closed. */
	@Transactional
	Address provision(UUID user, Reservation reservation) {
		db.select(USERS.ID).from(USERS).where(USERS.ID.eq(user)).forUpdate().fetchSingle();
		Optional<Address> existing = PersonalAddresses.find(db, user, stalwart);
		if (existing.isPresent()) {
			return existing.get();
		}
		Long number = reservation.number();
		String handle = reservation.handle();
		String localPart = number + "-" + handle;
		if (db.fetchExists(PERSONAL_ADDRESSES, PERSONAL_ADDRESSES.HANDLE.eq(localPart)) ||
				!retiredHandles.retired(List.of(localPart)).isEmpty()) {
			throw unavailable();
		}
		String marker = "joobjoob:personal-address-reservation:" + reservation.marker();
		String accountId = stalwart.createAccount(localPart, marker).orElseThrow(AddressIssuance::unavailable);
		db.insertInto(PERSONAL_ADDRESSES, PERSONAL_ADDRESSES.USER_ID, PERSONAL_ADDRESSES.HANDLE,
				PERSONAL_ADDRESSES.ADDRESS_NUMBER, PERSONAL_ADDRESSES.USER_HANDLE, PERSONAL_ADDRESSES.DISPLAY_NAME,
				PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID)
			.values(user, localPart, number, handle, reservation.displayName(), accountId)
			.execute();
		db.deleteFrom(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS)
			.where(PERSONAL_ADDRESS_ISSUANCE_RESERVATIONS.USER_ID.eq(user)).execute();
		return PersonalAddresses.address(localPart, handle, number, reservation.displayName(), stalwart);
	}

	private static ResponseStatusException unavailable() {
		return new ResponseStatusException(HttpStatus.CONFLICT, "Address unavailable");
	}

	record Reservation(Long number, String handle, String displayName, UUID marker) {
	}

}

package kr.seheon.joobjoob.mail.internal;

import static kr.seheon.joobjoob.db.Sequences.PERSONAL_ADDRESS_NUMBER_SEQ;
import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;
import static kr.seheon.joobjoob.db.Tables.USERS;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import kr.seheon.joobjoob.identity.Users;
import org.jooq.DSLContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Issues each Account User one numbered personal address, backed by its own Stalwart account. */
@Component
class PersonalAddresses {

	static final Pattern HANDLE = Pattern.compile("[a-z0-9]{3,20}");

	private static final String GUEST_REFUSED = "Link Google or Apple to get an address";

	private static final int DISPLAY_NAME_MAX = 100;

	private final DSLContext db;

	private final Users users;

	private final Stalwart stalwart;

	private final RetiredHandles retiredHandles;

	PersonalAddresses(DSLContext db, Users users, Stalwart stalwart, RetiredHandles retiredHandles) {
		this.db = db;
		this.users = users;
		this.stalwart = stalwart;
		this.retiredHandles = retiredHandles;
	}

	Optional<Address> find(UUID user) {
		users.requireAccountUser(user, GUEST_REFUSED);
		return db.select(PERSONAL_ADDRESSES.HANDLE, PERSONAL_ADDRESSES.USER_HANDLE,
				PERSONAL_ADDRESSES.ADDRESS_NUMBER, PERSONAL_ADDRESSES.DISPLAY_NAME)
			.from(PERSONAL_ADDRESSES)
			.where(PERSONAL_ADDRESSES.USER_ID.eq(user))
			.fetchOptional(r -> address(r.value1(), r.value2(), r.value3(), r.value4()));
	}

	/** Suggests the provider profile name, falling back to the chosen handle. */
	Suggestion suggestion(UUID user, String handle) {
		users.requireAccountUser(user, GUEST_REFUSED);
		requireHandle(handle);
		return new Suggestion(users.profileName(user).orElse(handle));
	}

	/** Issues an address once; retries return the address already issued to this user. */
	@Transactional
	Address issue(UUID user, String handle, String displayName) {
		users.requireAccountUser(user, GUEST_REFUSED);
		requireHandle(handle);
		String name = displayName(displayName);
		// The user row serializes requests, including requests whose first transaction is still provisioning Stalwart.
		db.select(USERS.ID).from(USERS).where(USERS.ID.eq(user)).forUpdate().fetchSingle();
		Optional<Address> existing = db.select(PERSONAL_ADDRESSES.HANDLE, PERSONAL_ADDRESSES.USER_HANDLE,
				PERSONAL_ADDRESSES.ADDRESS_NUMBER, PERSONAL_ADDRESSES.DISPLAY_NAME)
			.from(PERSONAL_ADDRESSES)
			.where(PERSONAL_ADDRESSES.USER_ID.eq(user))
			.fetchOptional(r -> address(r.value1(), r.value2(), r.value3(), r.value4()));
		if (existing.isPresent()) {
			return existing.get();
		}
		Long number = db.nextval(PERSONAL_ADDRESS_NUMBER_SEQ);
		String localPart = number + "-" + handle;
		// The local part is also the Stalwart account name and the withdrawal reservation key.
		if (db.fetchExists(PERSONAL_ADDRESSES, PERSONAL_ADDRESSES.HANDLE.eq(localPart)) ||
				!retiredHandles.retired(List.of(localPart)).isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Address unavailable");
		}
		String accountId = stalwart.createAccount(localPart)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Address unavailable"));
		db.insertInto(PERSONAL_ADDRESSES, PERSONAL_ADDRESSES.USER_ID, PERSONAL_ADDRESSES.HANDLE,
				PERSONAL_ADDRESSES.ADDRESS_NUMBER, PERSONAL_ADDRESSES.USER_HANDLE, PERSONAL_ADDRESSES.DISPLAY_NAME,
				PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID)
			.values(user, localPart, number, handle, name, accountId)
			.execute();
		return address(localPart, handle, number, name);
	}

	Address rename(UUID user, String displayName) {
		users.requireAccountUser(user, GUEST_REFUSED);
		String name = displayName(displayName);
		return db.update(PERSONAL_ADDRESSES)
			.set(PERSONAL_ADDRESSES.DISPLAY_NAME, name)
			.where(PERSONAL_ADDRESSES.USER_ID.eq(user))
			.returningResult(PERSONAL_ADDRESSES.HANDLE, PERSONAL_ADDRESSES.USER_HANDLE,
					PERSONAL_ADDRESSES.ADDRESS_NUMBER)
			.fetchOptional(r -> address(r.value1(), r.value2(), r.value3(), name))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No address issued"));
	}

	private Address address(String localPart, String userHandle, Long addressNumber, String displayName) {
		String chosenHandle = userHandle == null ? legacyHandle(localPart) : userHandle;
		return new Address(chosenHandle, localPart + "@" + stalwart.domain(), addressNumber, displayName);
	}

	private static String legacyHandle(String localPart) {
		return localPart.replaceFirst("-[a-z2-7]{6}$", "");
	}

	private static void requireHandle(String handle) {
		if (handle == null || !HANDLE.matcher(handle).matches()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid handle");
		}
	}

	/** Blank clears the name; it goes into newsletter signup forms, so control characters are refused. */
	private static String displayName(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String name = value.strip();
		if (name.length() > DISPLAY_NAME_MAX || name.chars().anyMatch(Character::isISOControl)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid displayName");
		}
		return name;
	}

	@Schema(requiredProperties = { "handle", "address" })
	record Address(String handle, String address, Long addressNumber, String displayName) {
	}

	@Schema(requiredProperties = { "displayName" })
	record Suggestion(String displayName) {
	}

}

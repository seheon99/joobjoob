package kr.seheon.joobjoob.mail.internal;

import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Optional;
import java.util.regex.Pattern;
import kr.seheon.joobjoob.identity.Users;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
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

	private final AddressIssuance issuance;

	PersonalAddresses(DSLContext db, Users users, Stalwart stalwart, AddressIssuance issuance) {
		this.db = db;
		this.users = users;
		this.stalwart = stalwart;
		this.issuance = issuance;
	}

	Optional<Address> find(Long user) {
		users.requireAccountUser(user, GUEST_REFUSED);
		return find(db, user, stalwart);
	}

	static Optional<Address> find(DSLContext db, Long user, Stalwart stalwart) {
		return db.select(PERSONAL_ADDRESSES.HANDLE, PERSONAL_ADDRESSES.DISPLAY_NAME)
			.from(PERSONAL_ADDRESSES)
			.where(PERSONAL_ADDRESSES.USER_ID.eq(user))
			.fetchOptional(r -> address(r.value1(), r.value2(), stalwart));
	}

	/** Suggests the provider profile name, falling back to the chosen handle. */
	Suggestion suggestion(Long user, String handle) {
		users.requireAccountUser(user, GUEST_REFUSED);
		requireHandle(handle);
		return new Suggestion(users.profileName(user).orElse(handle), user + "+" + handle + "@" + stalwart.domain());
	}

	/** Issues an address once; retries return the address already issued to this user. */
	Address issue(Long user, String handle, String displayName) {
		users.requireAccountUser(user, GUEST_REFUSED);
		requireHandle(handle);
		String name = displayName(displayName);
		AddressIssuance.Reservation reservation = issuance.reserve(user, handle, name);
		return issuance.provision(user, reservation);
	}

	Address rename(Long user, String displayName) {
		users.requireAccountUser(user, GUEST_REFUSED);
		String name = displayName(displayName);
		return db.update(PERSONAL_ADDRESSES)
			.set(PERSONAL_ADDRESSES.DISPLAY_NAME, name)
			.where(PERSONAL_ADDRESSES.USER_ID.eq(user))
			.returningResult(PERSONAL_ADDRESSES.HANDLE)
			.fetchOptional(r -> address(r.value1(), name, stalwart))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No address issued"));
	}

	static Address address(String localPart, String displayName, Stalwart stalwart) {
		return new Address(localPart.substring(localPart.indexOf('+') + 1), localPart + "@" + stalwart.domain(), displayName);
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
	record Address(String handle, String address, String displayName) {
	}

	@Schema(requiredProperties = { "displayName", "address" })
	record Suggestion(String displayName, String address) {
	}

}

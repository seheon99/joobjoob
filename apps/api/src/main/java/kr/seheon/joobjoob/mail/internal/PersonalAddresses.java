package kr.seheon.joobjoob.mail.internal;

import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;
import static kr.seheon.joobjoob.db.Tables.USERS;

import io.swagger.v3.oas.annotations.media.Schema;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import kr.seheon.joobjoob.identity.Users;
import org.jooq.DSLContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Issues each Account User one personal address, backed by its own Stalwart account, and keeps its display name. */
@Component
class PersonalAddresses {

	static final Pattern FRONT = Pattern.compile("[a-z0-9]{3,20}");

	static final Pattern BACK = Pattern.compile("[a-z2-7]{6}");

	private static final String GUEST_REFUSED = "Link Google or Apple to get an address";

	private static final String HANDLE_TAKEN = "Handle taken, pick another option";

	private static final String BASE32 = "abcdefghijklmnopqrstuvwxyz234567";

	private static final int OPTIONS = 5;

	private static final int DISPLAY_NAME_MAX = 100;

	private static final SecureRandom RANDOM = new SecureRandom();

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
		return db.select(PERSONAL_ADDRESSES.HANDLE, PERSONAL_ADDRESSES.DISPLAY_NAME)
			.from(PERSONAL_ADDRESSES)
			.where(PERSONAL_ADDRESSES.USER_ID.eq(user))
			.fetchOptional(r -> address(r.value1(), r.value2()));
	}

	/** Random back parts for {@code front} whose handles are still free, and a display name to suggest. */
	Options options(UUID user, String front) {
		users.requireAccountUser(user, GUEST_REFUSED);
		requireFormat(FRONT, front, "front");
		List<String> backs = new ArrayList<>();
		for (int i = 0; i < OPTIONS; i++) {
			StringBuilder back = new StringBuilder();
			for (int j = 0; j < 6; j++) {
				back.append(BASE32.charAt(RANDOM.nextInt(BASE32.length())));
			}
			backs.add(back.toString());
		}
		// Stalwart holds every live handle, including a withdrawn user's until the operator deletes their account;
		// retired handles stay taken after that.
		List<String> handles = backs.stream().map(back -> front + "-" + back).toList();
		Set<String> taken = new HashSet<>(stalwart.taken(handles));
		taken.addAll(retiredHandles.retired(handles));
		return new Options(backs.stream().filter(back -> !taken.contains(front + "-" + back)).toList(),
				users.profileName(user).orElse(front));
	}

	@Transactional
	Address issue(UUID user, String front, String back, String displayName) {
		users.requireAccountUser(user, GUEST_REFUSED);
		requireFormat(FRONT, front, "front");
		requireFormat(BACK, back, "back");
		String name = displayName(displayName);
		// Serializes issuing per user, so a second request waits and is then refused.
		db.select(USERS.ID).from(USERS).where(USERS.ID.eq(user)).forUpdate().fetchSingle();
		if (db.fetchExists(PERSONAL_ADDRESSES, PERSONAL_ADDRESSES.USER_ID.eq(user))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Address already issued");
		}
		String handle = front + "-" + back;
		if (!retiredHandles.retired(List.of(handle)).isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, HANDLE_TAKEN);
		}
		// shortcut: if this transaction fails after Stalwart created the account, the handle stays taken in Stalwart
		// and the user picks another option; add a cleanup job if that ever happens in practice.
		String accountId = stalwart.createAccount(handle)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, HANDLE_TAKEN));
		db.insertInto(PERSONAL_ADDRESSES, PERSONAL_ADDRESSES.USER_ID, PERSONAL_ADDRESSES.HANDLE,
				PERSONAL_ADDRESSES.DISPLAY_NAME, PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID)
			.values(user, handle, name, accountId)
			.execute();
		return address(handle, name);
	}

	Address rename(UUID user, String displayName) {
		users.requireAccountUser(user, GUEST_REFUSED);
		String name = displayName(displayName);
		return db.update(PERSONAL_ADDRESSES)
			.set(PERSONAL_ADDRESSES.DISPLAY_NAME, name)
			.where(PERSONAL_ADDRESSES.USER_ID.eq(user))
			.returningResult(PERSONAL_ADDRESSES.HANDLE)
			.fetchOptional(PERSONAL_ADDRESSES.HANDLE)
			.map(handle -> address(handle, name))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No address issued"));
	}

	private static void requireFormat(Pattern pattern, String value, String field) {
		if (value == null || !pattern.matcher(value).matches()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + field);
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

	private Address address(String handle, String displayName) {
		return new Address(handle, handle + "@" + stalwart.domain(), displayName);
	}

	@Schema(requiredProperties = { "handle", "address" })
	record Address(String handle, String address, String displayName) {
	}

	@Schema(requiredProperties = { "backs" })
	record Options(List<String> backs, String displayName) {
	}

}

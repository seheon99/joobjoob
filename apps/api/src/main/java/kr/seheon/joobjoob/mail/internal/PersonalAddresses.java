package kr.seheon.joobjoob.mail.internal;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import kr.seheon.joobjoob.identity.Users;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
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

	private final JdbcClient jdbc;

	private final Users users;

	private final Stalwart stalwart;

	private final RetiredHandles retiredHandles;

	PersonalAddresses(JdbcClient jdbc, Users users, Stalwart stalwart, RetiredHandles retiredHandles) {
		this.jdbc = jdbc;
		this.users = users;
		this.stalwart = stalwart;
		this.retiredHandles = retiredHandles;
	}

	Optional<Address> find(UUID user) {
		users.requireAccountUser(user, GUEST_REFUSED);
		return jdbc.sql("select handle, display_name from personal_addresses where user_id = ?")
			.param(user)
			.query((rs, i) -> address(rs.getString("handle"), rs.getString("display_name")))
			.optional();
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
		jdbc.sql("select id from users where id = ? for update").param(user).query(UUID.class).single();
		if (jdbc.sql("select count(*) from personal_addresses where user_id = ?").param(user).query(Integer.class)
			.single() > 0) {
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
		jdbc.sql("""
				insert into personal_addresses (user_id, handle, display_name, stalwart_account_id) values (?, ?, ?, ?)
				""")
			.params(user, handle, name, accountId)
			.update();
		return address(handle, name);
	}

	Address rename(UUID user, String displayName) {
		users.requireAccountUser(user, GUEST_REFUSED);
		String name = displayName(displayName);
		return jdbc.sql("update personal_addresses set display_name = ? where user_id = ? returning handle")
			.params(name, user)
			.query(String.class)
			.optional()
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

	record Address(String handle, String address, String displayName) {
	}

	record Options(List<String> backs, String displayName) {
	}

}

package kr.seheon.joobjoob.identity;

import static kr.seheon.joobjoob.db.Tables.USERS;
import static kr.seheon.joobjoob.db.Tables.USER_IDENTITIES;
import static org.jooq.impl.DSL.field;

import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** What other modules may ask about a user. */
@Component
public class Users {

	private final DSLContext sql;

	Users(DSLContext sql) {
		this.sql = sql;
	}

	/** True for an Account User (signed in with Google, Apple or a sign-in link), false for a Guest User. */
	public boolean isAccountUser(UUID user) {
		return sql.select(field(USERS.LINKED_AT.isNotNull()))
			.from(USERS)
			.where(USERS.ID.eq(user))
			.fetchSingle()
			.value1();
	}

	/** Refuses a Guest User with 403 and {@code message}, for what only an Account User may do. */
	public void requireAccountUser(UUID user, String message) {
		if (!isAccountUser(user)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
		}
	}

	/** The name from the user's Google or Apple profile, if a provider gave one. */
	public Optional<String> profileName(UUID user) {
		return sql.select(USER_IDENTITIES.NAME)
			.from(USER_IDENTITIES)
			.where(USER_IDENTITIES.USER_ID.eq(user).and(USER_IDENTITIES.NAME.isNotNull()))
			.orderBy(USER_IDENTITIES.CREATED_AT)
			.limit(1)
			.fetchOptional(USER_IDENTITIES.NAME);
	}

}

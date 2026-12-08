package kr.seheon.joobjoob.identity;

import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** What other modules may ask about a user. */
@Component
public class Users {

	private final JdbcClient jdbc;

	Users(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** True for an Account User (signed in with Google or Apple), false for a Guest User. */
	public boolean isAccountUser(UUID user) {
		return jdbc.sql("select linked_at is not null from users where id = ?").param(user).query(Boolean.class).single();
	}

	/** Refuses a Guest User with 403 and {@code message}, for what only an Account User may do. */
	public void requireAccountUser(UUID user, String message) {
		if (!isAccountUser(user)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
		}
	}

	/** The name from the user's Google or Apple profile, if a provider gave one. */
	public Optional<String> profileName(UUID user) {
		return jdbc.sql("""
				select name from user_identities where user_id = ? and name is not null order by created_at limit 1
				""")
			.param(user)
			.query(String.class)
			.optional();
	}

}

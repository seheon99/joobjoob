package kr.seheon.joobjoob.identity.internal;

import static kr.seheon.joobjoob.db.Tables.USER_IDENTITIES;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Records;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Session tokens: only their SHA-256 hash is stored, and each use pushes expiry forward. */
@Component
class Sessions {

	private static final SecureRandom RANDOM = new SecureRandom();

	private final JdbcClient jdbc;

	private final DSLContext db;

	Sessions(JdbcClient jdbc, DSLContext db) {
		this.jdbc = jdbc;
		this.db = db;
	}

	@Transactional
	String openGuest() {
		return open(jdbc.sql("insert into users default values returning id").query(UUID.class).single());
	}

	/**
	 * Signs the bearer of {@code token} in as the owner of the verified identity. A guest presenting a new identity
	 * becomes its owner, keeping the same user and its data. The presented token is always replaced, so a guest
	 * token never turns into an account credential.
	 */
	@Transactional
	String signIn(UUID user, String token, String provider, Jwt idToken) {
		UUID owner = jdbc.sql("select user_id from user_identities where provider = ? and subject = ?")
			.params(provider, idToken.getSubject())
			.query(UUID.class)
			.optional()
			.orElseGet(() -> link(user, provider, idToken));
		revoke(token);
		return open(owner);
	}

	@Transactional
	void logout(UUID user, String token) {
		if (!linked(user)) {
			// Revoking a guest token would strand the guest's data with no way back in.
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Guests cannot log out");
		}
		revoke(token);
	}

	/** Signs the user out on every device; the account and its identities stay. */
	void revokeAll(UUID user) {
		jdbc.sql("update sessions set revoked_at = now() where user_id = ? and revoked_at is null").param(user).update();
	}

	boolean linked(UUID user) {
		return jdbc.sql("select linked_at is not null from users where id = ?").param(user).query(Boolean.class).single();
	}

	/** The identity the user signed in with, the first one if there were several; empty for a Guest User. */
	Optional<Identity> identity(UUID user) {
		return db.select(USER_IDENTITIES.PROVIDER, USER_IDENTITIES.NAME)
			.from(USER_IDENTITIES)
			.where(USER_IDENTITIES.USER_ID.eq(user))
			.orderBy(USER_IDENTITIES.CREATED_AT)
			.limit(1)
			.fetchOptional(Records.mapping(Identity::new));
	}

	record Identity(String provider, String name) {
	}

	Optional<UUID> resolve(String token) {
		return jdbc.sql("""
				update sessions set last_seen_at = now(), expires_at = now() + interval '1 year'
				where token_hash = ? and revoked_at is null and expires_at > now()
				returning user_id
				""")
			.param(hash(token))
			.query(UUID.class)
			.optional();
	}

	private UUID link(UUID user, String provider, Jwt idToken) {
		if (linked(user)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Already signed in to another account");
		}
		jdbc.sql("insert into user_identities (user_id, provider, subject, name) values (?, ?, ?, ?)")
			.params(user, provider, idToken.getSubject(), idToken.getClaimAsString("name"))
			.update();
		jdbc.sql("update users set linked_at = now() where id = ?").param(user).update();
		return user;
	}

	private String open(UUID user) {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		jdbc.sql("""
				insert into sessions (user_id, token_hash, platform, expires_at)
				values (?, ?, 'web', now() + interval '1 year')
				""")
			.params(user, hash(token))
			.update();
		return token;
	}

	private void revoke(String token) {
		jdbc.sql("update sessions set revoked_at = now() where token_hash = ?").param(hash(token)).update();
	}

	private static byte[] hash(String token) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}

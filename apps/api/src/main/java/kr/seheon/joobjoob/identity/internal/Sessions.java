package kr.seheon.joobjoob.identity.internal;

import static kr.seheon.joobjoob.db.Tables.SESSIONS;
import static kr.seheon.joobjoob.db.Tables.USERS;
import static kr.seheon.joobjoob.db.Tables.USER_IDENTITIES;
import static org.jooq.impl.DSL.currentOffsetDateTime;
import static org.jooq.impl.DSL.field;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import kr.seheon.joobjoob.identity.Users;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Records;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Session tokens: only their SHA-256 hash is stored, and each use pushes expiry forward. */
@Component
class Sessions {

	private static final SecureRandom RANDOM = new SecureRandom();

	private static final Field<OffsetDateTime> SESSION_EXPIRY =
		field("now() + interval '1 year'", SESSIONS.EXPIRES_AT.getDataType());

	private final DSLContext sql;

	private final Users users;

	private final SignInEmails emails;

	Sessions(DSLContext sql, Users users, SignInEmails emails) {
		this.sql = sql;
		this.users = users;
		this.emails = emails;
	}

	@Transactional
	String openGuest() {
		UUID user = sql.insertInto(USERS)
			.defaultValues()
			.returningResult(USERS.ID)
			.fetchSingle()
			.value1();
		return open(user);
	}

	/**
	 * Signs the bearer of {@code token} in as the owner of the verified identity. A guest presenting a new identity
	 * becomes its owner, keeping the same user and its data. The presented token is always replaced, so a guest
	 * token never turns into an account credential.
	 */
	@Transactional
	String signIn(UUID user, String token, String provider, Jwt idToken) {
		return signIn(user, token, provider, idToken.getSubject(), idToken.getClaimAsString("name"));
	}

	/** {@link #signIn(UUID, String, String, Jwt)} for the address of a sign-in link or code, which is spent. */
	@Transactional
	String signInByEmail(UUID user, String token, SignInEmails.Proof proof) {
		if (!emails.consume(proof.id())) {
			throw new ResponseStatusException(HttpStatus.GONE);
		}
		// A refusal from here on rolls the spending back.
		return signIn(user, token, "email", proof.email(), null);
	}

	private String signIn(UUID user, String token, String provider, String subject, String name) {
		UUID owner = sql.select(USER_IDENTITIES.USER_ID)
			.from(USER_IDENTITIES)
			.where(USER_IDENTITIES.PROVIDER.eq(provider).and(USER_IDENTITIES.SUBJECT.eq(subject)))
			.fetchOptional(USER_IDENTITIES.USER_ID)
			.orElseGet(() -> link(user, provider, subject, name));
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
		sql.update(SESSIONS)
			.set(SESSIONS.REVOKED_AT, currentOffsetDateTime())
			.where(SESSIONS.USER_ID.eq(user).and(SESSIONS.REVOKED_AT.isNull()))
			.execute();
	}

	boolean linked(UUID user) {
		return users.isAccountUser(user);
	}

	/** The identity the user signed in with, the first one if there were several; empty for a Guest User. */
	Optional<Identity> identity(UUID user) {
		return sql.select(USER_IDENTITIES.PROVIDER, USER_IDENTITIES.NAME)
			.from(USER_IDENTITIES)
			.where(USER_IDENTITIES.USER_ID.eq(user))
			.orderBy(USER_IDENTITIES.CREATED_AT)
			.limit(1)
			.fetchOptional(Records.mapping(Identity::new));
	}

	record Identity(String provider, String name) {
	}

	Optional<UUID> resolve(String token) {
		return sql.update(SESSIONS)
			.set(SESSIONS.LAST_SEEN_AT, currentOffsetDateTime())
			.set(SESSIONS.EXPIRES_AT, SESSION_EXPIRY)
			.where(SESSIONS.TOKEN_HASH.eq(hash(token))
				.and(SESSIONS.REVOKED_AT.isNull())
				.and(SESSIONS.EXPIRES_AT.gt(currentOffsetDateTime())))
			.returningResult(SESSIONS.USER_ID)
			.fetchOptional(SESSIONS.USER_ID);
	}

	private UUID link(UUID user, String provider, String subject, String name) {
		if (linked(user)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Already signed in to another account");
		}
		sql.insertInto(USER_IDENTITIES, USER_IDENTITIES.USER_ID, USER_IDENTITIES.PROVIDER,
				USER_IDENTITIES.SUBJECT, USER_IDENTITIES.NAME)
			.values(user, provider, subject, name)
			.execute();
		sql.update(USERS)
			.set(USERS.LINKED_AT, currentOffsetDateTime())
			.where(USERS.ID.eq(user))
			.execute();
		return user;
	}

	private String open(UUID user) {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		sql.insertInto(SESSIONS)
			.set(SESSIONS.USER_ID, user)
			.set(SESSIONS.TOKEN_HASH, hash(token))
			.set(SESSIONS.PLATFORM, "web")
			.set(SESSIONS.EXPIRES_AT, SESSION_EXPIRY)
			.execute();
		return token;
	}

	private void revoke(String token) {
		sql.update(SESSIONS)
			.set(SESSIONS.REVOKED_AT, currentOffsetDateTime())
			.where(SESSIONS.TOKEN_HASH.eq(hash(token)))
			.execute();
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

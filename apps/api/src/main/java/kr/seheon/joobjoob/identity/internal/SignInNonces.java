package kr.seheon.joobjoob.identity.internal;

import static kr.seheon.joobjoob.db.Tables.SIGN_IN_NONCES;
import static org.jooq.impl.DSL.currentOffsetDateTime;
import static org.jooq.impl.DSL.field;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.stereotype.Component;

/**
 * Single-use nonces for Google and Apple sign-in, bound to the user who asked for one. The provider copies the nonce
 * into the ID token, so a token captured elsewhere can't be replayed by a user it wasn't issued for.
 */
@Component
class SignInNonces {

	private static final SecureRandom RANDOM = new SecureRandom();

	private static final int LIVE_PER_USER = 4;

	private final DSLContext sql;

	SignInNonces(DSLContext sql) {
		this.sql = sql;
	}

	String issue(UUID user) {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		sql.deleteFrom(SIGN_IN_NONCES)
			.where(SIGN_IN_NONCES.EXPIRES_AT.le(currentOffsetDateTime()))
			.execute();
		// A page prepares one nonce per provider; keeping only the newest few stops one user from growing the table.
		sql.deleteFrom(SIGN_IN_NONCES)
			.where(SIGN_IN_NONCES.USER_ID.eq(user)
				.and(SIGN_IN_NONCES.NONCE_HASH.notIn(sql.select(SIGN_IN_NONCES.NONCE_HASH)
					.from(SIGN_IN_NONCES)
					.where(SIGN_IN_NONCES.USER_ID.eq(user))
					.orderBy(SIGN_IN_NONCES.EXPIRES_AT.desc())
					.limit(LIVE_PER_USER - 1))))
			.execute();
		// Long enough for a page left open before the user clicks; the nonce is bound to the user either way.
		sql.insertInto(SIGN_IN_NONCES)
			.set(SIGN_IN_NONCES.NONCE_HASH, sha256(nonce))
			.set(SIGN_IN_NONCES.USER_ID, user)
			.set(SIGN_IN_NONCES.EXPIRES_AT, field("now() + interval '1 hour'", SIGN_IN_NONCES.EXPIRES_AT.getDataType()))
			.execute();
		return nonce;
	}

	/**
	 * Deletes the nonce an ID token carries and says whether it was a live one issued to {@code user}. The claim is
	 * the nonce itself on the web, or its SHA-256 in hex from Sign in with Apple on iOS, which hashes the nonce it's
	 * given. Runs outside the sign-in transaction so a refused sign-in still spends the nonce.
	 */
	boolean consume(UUID user, String claim) {
		if (claim == null) {
			return false;
		}
		byte[] hash = sha256(claim);
		byte[] hexHash = parseHex(claim);
		return sql.deleteFrom(SIGN_IN_NONCES)
			.where(SIGN_IN_NONCES.NONCE_HASH.eq(hash).or(SIGN_IN_NONCES.NONCE_HASH.eq(hexHash)))
			.and(SIGN_IN_NONCES.USER_ID.eq(user))
			.returningResult(field(SIGN_IN_NONCES.EXPIRES_AT.gt(currentOffsetDateTime())))
			.fetchOptional()
			.map(record -> record.value1())
			.orElse(false);
	}

	private static byte[] parseHex(String claim) {
		// Only a 64-character hex string can be a SHA-256; anything else matches nothing.
		if (claim.length() != 64) {
			return new byte[0];
		}
		try {
			return HexFormat.of().parseHex(claim);
		}
		catch (IllegalArgumentException e) {
			return new byte[0];
		}
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}

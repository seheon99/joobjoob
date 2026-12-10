package kr.seheon.joobjoob.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Single-use nonces for Google and Apple sign-in, bound to the user who asked for one. The provider copies the nonce
 * into the ID token, so a token captured elsewhere can't be replayed by a user it wasn't issued for.
 */
@Component
class SignInNonces {

	private static final SecureRandom RANDOM = new SecureRandom();

	private static final int LIVE_PER_USER = 4;

	private final JdbcClient jdbc;

	SignInNonces(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	String issue(UUID user) {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		jdbc.sql("delete from sign_in_nonces where expires_at <= now()").update();
		// A page prepares one nonce per provider; keeping only the newest few stops one user from growing the table.
		jdbc.sql("""
				delete from sign_in_nonces where user_id = ? and nonce_hash not in (
					select nonce_hash from sign_in_nonces where user_id = ? order by expires_at desc limit ?
				)
				""")
			.params(user, user, LIVE_PER_USER - 1)
			.update();
		// Long enough for a page left open before the user clicks; the nonce is bound to the user either way.
		jdbc.sql("""
				insert into sign_in_nonces (nonce_hash, user_id, expires_at) values (?, ?, now() + interval '1 hour')
				""")
			.params(sha256(nonce), user)
			.update();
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
		return jdbc.sql("""
				delete from sign_in_nonces
				where (nonce_hash = ? or nonce_hash = ?) and user_id = ?
				returning expires_at > now()
				""")
			.params(hash, hexHash, user)
			.query(Boolean.class)
			.optional()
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

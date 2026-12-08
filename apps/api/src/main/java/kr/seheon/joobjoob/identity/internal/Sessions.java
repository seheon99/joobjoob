package kr.seheon.joobjoob.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Session tokens: only their SHA-256 hash is stored, and each use pushes expiry forward. */
@Component
class Sessions {

	private static final SecureRandom RANDOM = new SecureRandom();

	private final JdbcClient jdbc;

	Sessions(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Transactional
	String openGuest() {
		UUID user = jdbc.sql("insert into users default values returning id").query(UUID.class).single();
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

	private static byte[] hash(String token) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}

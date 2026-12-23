package kr.seheon.joobjoob.identity.internal;

import static kr.seheon.joobjoob.db.Tables.SIGN_IN_EMAILS;
import static org.jooq.impl.DSL.currentOffsetDateTime;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.val;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The mailed sign-in links and codes. One row backs both, so using either spends both. Each lasts 15 minutes. Only
 * SHA-256 hashes are stored.
 *
 * <p>Sending is limited per address (one a minute, five an hour, ten a day), per requester (five an hour) and over all
 * addresses (configurable). The code of an address is its newest mail's, and takes five guesses; with the sending
 * limits that is at most 50 guesses a day against one address.
 */
@Component
class SignInEmails {

	private static final SecureRandom RANDOM = new SecureRandom();

	private static final Duration RESEND_AFTER = Duration.ofSeconds(60);

	private static final int PER_ADDRESS_HOURLY = 5;

	private static final int PER_ADDRESS_DAILY = 10;

	private static final int PER_REQUESTER_HOURLY = 5;

	private static final int CODE_ATTEMPTS = 5;

	private final DSLContext sql;

	private final int hourlyLimit;

	SignInEmails(DSLContext sql, EmailSignInProperties properties) {
		this.sql = sql;
		this.hourlyLimit = properties.hourlyLimit();
	}

	/** A stored mail and the secrets to put in it. */
	record Issued(UUID id, String linkToken, String code) {
	}

	/** A link or code that was presented and is still usable; {@link #consume} spends it. */
	record Proof(UUID id, String email, SignInPurpose purpose) {
	}

	/** Records a mail about to be sent to {@code email}, or refuses it with 429. */
	@Transactional
	Issued issue(String email, SignInPurpose purpose, UUID requester) {
		// Serializes requests for one address, so two at once can't both pass the limits.
		sql.select(field("pg_advisory_xact_lock(hashtextextended({0}, 0))", Object.class, val(email)))
			.fetch();
		purge();
		Condition toAddress = SIGN_IN_EMAILS.EMAIL.eq(email);
		limit(toAddress, 1, RESEND_AFTER);
		limit(toAddress, PER_ADDRESS_HOURLY, Duration.ofHours(1));
		limit(toAddress, PER_ADDRESS_DAILY, Duration.ofDays(1));
		limit(SIGN_IN_EMAILS.REQUESTER_ID.eq(requester), PER_REQUESTER_HOURLY, Duration.ofHours(1));
		limit(noCondition(), hourlyLimit, Duration.ofHours(1));

		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String linkToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
		byte[] tokenHash = sha256(linkToken);
		UUID id = sql.insertInto(SIGN_IN_EMAILS)
			.set(SIGN_IN_EMAILS.EMAIL, email)
			.set(SIGN_IN_EMAILS.PURPOSE, purpose.stored())
			.set(SIGN_IN_EMAILS.REQUESTER_ID, requester)
			.set(SIGN_IN_EMAILS.TOKEN_HASH, tokenHash)
			.set(SIGN_IN_EMAILS.CODE_HASH, codeHash(tokenHash, code))
			.set(SIGN_IN_EMAILS.EXPIRES_AT,
					field("now() + interval '15 minutes'", SIGN_IN_EMAILS.EXPIRES_AT.getDataType()))
			.returningResult(SIGN_IN_EMAILS.ID)
			.fetchSingle()
			.value1();
		return new Issued(id, linkToken, code);
	}

	/** Drops a mail that couldn't be sent, so it doesn't count against the limits. */
	void forget(UUID id) {
		sql.deleteFrom(SIGN_IN_EMAILS).where(SIGN_IN_EMAILS.ID.eq(id)).execute();
	}

	/** The live mail a link belongs to, if {@code user} may use it. */
	Optional<Proof> byLink(String linkToken, UUID user) {
		return sql.select(SIGN_IN_EMAILS.ID, SIGN_IN_EMAILS.EMAIL, SIGN_IN_EMAILS.PURPOSE, SIGN_IN_EMAILS.REQUESTER_ID)
			.from(SIGN_IN_EMAILS)
			.where(SIGN_IN_EMAILS.TOKEN_HASH.eq(sha256(linkToken)).and(live()))
			.fetchOptional()
			.filter(row -> !SignInPurpose.LINK.stored().equals(row.get(SIGN_IN_EMAILS.PURPOSE))
					|| user.equals(row.get(SIGN_IN_EMAILS.REQUESTER_ID)))
			.map(row -> new Proof(row.get(SIGN_IN_EMAILS.ID), row.get(SIGN_IN_EMAILS.EMAIL),
					SignInPurpose.valueOf(row.get(SIGN_IN_EMAILS.PURPOSE).toUpperCase(Locale.ROOT))));
	}

	/**
	 * The live mail {@code code} belongs to. Every call counts as a guess, right or wrong. Call it outside any
	 * transaction, so a refusal doesn't roll the count back.
	 */
	Optional<Proof> byCode(String email, String code, SignInPurpose purpose, UUID user) {
		Condition mails = SIGN_IN_EMAILS.EMAIL.eq(email).and(SIGN_IN_EMAILS.PURPOSE.eq(purpose.stored()));
		if (purpose == SignInPurpose.LINK) {
			mails = mails.and(SIGN_IN_EMAILS.REQUESTER_ID.eq(user));
		}
		var newest = sql.select(SIGN_IN_EMAILS.ID)
			.from(SIGN_IN_EMAILS)
			.where(mails)
			.orderBy(SIGN_IN_EMAILS.ID.desc())
			.limit(1);
		return sql.update(SIGN_IN_EMAILS)
			.set(SIGN_IN_EMAILS.CODE_ATTEMPTS, SIGN_IN_EMAILS.CODE_ATTEMPTS.plus(1))
			.where(SIGN_IN_EMAILS.ID.eq(newest)
				.and(SIGN_IN_EMAILS.CODE_ATTEMPTS.lt(CODE_ATTEMPTS))
				.and(live()))
			.returningResult(SIGN_IN_EMAILS.ID, SIGN_IN_EMAILS.TOKEN_HASH, SIGN_IN_EMAILS.CODE_HASH)
			.fetchOptional()
			.filter(row -> MessageDigest.isEqual(row.value3(), codeHash(row.value2(), code)))
			.map(row -> new Proof(row.value1(), email, purpose));
	}

	/** Spends a mail; false if something else spent it first or it has expired since. */
	boolean consume(UUID id) {
		return sql.update(SIGN_IN_EMAILS)
			.set(SIGN_IN_EMAILS.CONSUMED_AT, currentOffsetDateTime())
			.where(SIGN_IN_EMAILS.ID.eq(id).and(live()))
			.execute() == 1;
	}

	/** Deletes mails older than the longest sending limit, so addresses aren't kept longer than they're needed. */
	@Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
	void purge() {
		sql.deleteFrom(SIGN_IN_EMAILS).where(SIGN_IN_EMAILS.CREATED_AT.le(ago(Duration.ofDays(1)))).execute();
	}

	// Refuses when the mails matching {@code which} within {@code window} already number {@code max}.
	private void limit(Condition which, int max, Duration window) {
		List<OffsetDateTime> recent = sql.select(SIGN_IN_EMAILS.CREATED_AT)
			.from(SIGN_IN_EMAILS)
			.where(which.and(SIGN_IN_EMAILS.CREATED_AT.gt(ago(window))))
			.orderBy(SIGN_IN_EMAILS.CREATED_AT.desc())
			.limit(max)
			.fetch(SIGN_IN_EMAILS.CREATED_AT);
		if (recent.size() >= max) {
			OffsetDateTime free = recent.getLast().plus(window);
			throw new TooManySignInMails(Duration.between(OffsetDateTime.now(), free));
		}
	}

	private static Field<OffsetDateTime> ago(Duration window) {
		return field("now() - make_interval(secs => {0})", SIGN_IN_EMAILS.CREATED_AT.getDataType(),
				inline((double) window.toSeconds()));
	}

	private static Condition live() {
		return SIGN_IN_EMAILS.CONSUMED_AT.isNull().and(SIGN_IN_EMAILS.EXPIRES_AT.gt(currentOffsetDateTime()));
	}

	// Salted with the mail's link token hash, so equal codes don't share a hash.
	private static byte[] codeHash(byte[] tokenHash, String code) {
		return sha256(HexFormat.of().formatHex(tokenHash) + code);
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

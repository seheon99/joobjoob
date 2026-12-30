package kr.seheon.joobjoob.identity.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import static kr.seheon.joobjoob.db.Tables.USERS;
import static kr.seheon.joobjoob.db.Tables.USER_IDENTITIES;
import static org.jooq.impl.DSL.when;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Records;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The ways into one Account User's account. Accounts are never merged: a sign-in method that already reaches another
 * account can't be added, and only the signed-in user adds one.
 */
@Component
class Identities {

	private final DSLContext sql;

	private final SignInEmails emails;

	Identities(DSLContext sql, SignInEmails emails) {
		this.sql = sql;
		this.emails = emails;
	}

	/** {@code email} is set only for the email provider; Apple gives no {@code name}, and nor does a link. */
	@Schema(requiredProperties = { "id", "provider" })
	record Identity(UUID id, String provider, String email, String name) {
	}

	List<Identity> of(UUID user) {
		return sql.select(USER_IDENTITIES.ID, USER_IDENTITIES.PROVIDER,
				when(USER_IDENTITIES.PROVIDER.eq("email"), USER_IDENTITIES.SUBJECT),
				USER_IDENTITIES.NAME)
			.from(USER_IDENTITIES)
			.where(USER_IDENTITIES.USER_ID.eq(user))
			.orderBy(USER_IDENTITIES.CREATED_AT, USER_IDENTITIES.ID)
			.fetch(Records.mapping(Identity::new));
	}

	/** Adds the address of a mail this user asked for, spending it. */
	@Transactional
	void addEmail(UUID user, SignInEmails.Proof proof) {
		if (!emails.consume(proof.id())) {
			throw new ResponseStatusException(HttpStatus.GONE);
		}
		add(user, "email", proof.email(), null);
	}

	/** Adds a verified Google or Apple account. */
	@Transactional
	void add(UUID user, String provider, String subject, String name) {
		lock(user);
		UUID owner = sql.select(USER_IDENTITIES.USER_ID)
			.from(USER_IDENTITIES)
			.where(USER_IDENTITIES.PROVIDER.eq(provider).and(USER_IDENTITIES.SUBJECT.eq(subject)))
			.fetchOne(USER_IDENTITIES.USER_ID);
		if (Objects.equals(owner, user)) {
			return;
		}
		// Nothing is inserted if another account holds it, or this one already has a Google or Apple account.
		int added = owner != null ? 0
				: sql.insertInto(USER_IDENTITIES, USER_IDENTITIES.USER_ID, USER_IDENTITIES.PROVIDER,
						USER_IDENTITIES.SUBJECT, USER_IDENTITIES.NAME)
					.values(user, provider, subject, name)
					.onConflictDoNothing()
					.execute();
		if (added == 0) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					owner != null ? "이미 다른 계정에서 쓰고 있는 로그인 방법이에요." : "이미 연결한 계정이 있어요. 먼저 해제해 주세요.");
		}
	}

	/** Removes one way in, but never the last one. */
	@Transactional
	void remove(UUID user, UUID identity) {
		lock(user);
		List<UUID> own = of(user).stream().map(Identity::id).toList();
		if (!own.contains(identity)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		if (own.size() == 1) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "마지막 로그인 방법은 해제할 수 없어요.");
		}
		sql.deleteFrom(USER_IDENTITIES).where(USER_IDENTITIES.ID.eq(identity)).execute();
	}

	/**
	 * Removes the Apple sign-in method if the account has another one, and reports whether it did. Apple was the last
	 * method when it returns false, and nothing changes.
	 */
	@Transactional
	boolean removeAppleIfAnotherRemains(UUID user) {
		lock(user);
		List<Identity> own = of(user);
		if (own.stream().allMatch(identity -> "apple".equals(identity.provider()))) {
			return false;
		}
		sql.deleteFrom(USER_IDENTITIES)
			.where(USER_IDENTITIES.USER_ID.eq(user).and(USER_IDENTITIES.PROVIDER.eq("apple")))
			.execute();
		return true;
	}

	// One change at a time per user, so two removals can't both leave "the other one".
	private void lock(UUID user) {
		sql.select(USERS.ID).from(USERS).where(USERS.ID.eq(user)).forUpdate().fetch();
	}

}

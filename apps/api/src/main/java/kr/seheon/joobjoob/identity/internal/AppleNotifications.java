package kr.seheon.joobjoob.identity.internal;

import static kr.seheon.joobjoob.db.Tables.USER_IDENTITIES;

import com.nimbusds.jose.util.JSONObjectUtils;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/**
 * Sign in with Apple server-to-server notifications: a JWT signed with Apple's keys, issued to one of our Apple
 * client IDs, whose {@code events} claim names what happened to which Apple account ({@code sub}). A deleted Apple
 * account removes its Apple sign-in, and withdraws the user if Apple was their last one; revoked consent signs the
 * user out everywhere but keeps the account, so signing in with Apple again reaches it. Email forwarding changes need
 * nothing: no Apple email is stored. Apple may deliver a notice more than once, so every action is idempotent.
 */
@Component
class AppleNotifications {

	private static final Duration MAX_AGE = Duration.ofDays(7);

	private static final Logger log = LoggerFactory.getLogger(AppleNotifications.class);

	private final JwtDecoder decoder;

	private final DSLContext sql;

	private final Sessions sessions;

	private final Identities identities;

	private final Withdrawals withdrawals;

	AppleNotifications(IdentityProperties properties, DSLContext sql, Sessions sessions, Identities identities,
			Withdrawals withdrawals) {
		this.decoder = decoder(properties.providers().get("apple"));
		this.sql = sql;
		this.sessions = sessions;
		this.identities = identities;
		this.withdrawals = withdrawals;
	}

	/** Throws {@link org.springframework.security.oauth2.jwt.JwtException} for a payload that isn't a valid notice from Apple. */
	void handle(String payload) {
		Jwt jwt = decoder.decode(payload);
		Map<String, Object> event = events(jwt);
		String type = String.valueOf(event.get("type"));
		log.info("event=apple_notification type={}", type);
		owner(event.get("sub")).ifPresent(user -> {
			switch (type) {
				// Apple documents account-delete; delivered notices have been seen to say account-deleted. The account
				// stays if it has another sign-in method; only Apple's last method withdraws it.
				case "account-delete", "account-deleted" -> {
					if (!identities.removeAppleIfAnotherRemains(user)) {
						withdrawals.withdraw(user);
					}
				}
				case "consent-revoked" -> sessions.revokeAll(user);
				default -> {
				}
			}
		});
	}

	private Optional<Long> owner(Object subject) {
		if (!(subject instanceof String sub)) {
			return Optional.empty();
		}
		return sql.select(USER_IDENTITIES.USER_ID)
			.from(USER_IDENTITIES)
			.where(USER_IDENTITIES.PROVIDER.eq("apple").and(USER_IDENTITIES.SUBJECT.eq(sub)))
			.fetchOptional(USER_IDENTITIES.USER_ID);
	}

	/** The {@code events} claim arrives as a JSON string; an object is accepted too. */
	@SuppressWarnings("unchecked")
	private static Map<String, Object> events(Jwt jwt) {
		Object events = jwt.getClaims().get("events");
		if (events instanceof Map<?, ?> map) {
			return (Map<String, Object>) map;
		}
		if (events instanceof String json) {
			try {
				return JSONObjectUtils.parse(json);
			}
			catch (ParseException e) {
				throw new BadJwtException("Malformed events claim", e);
			}
		}
		throw new BadJwtException("Missing events claim");
	}

	private static JwtDecoder decoder(IdentityProperties.Provider apple) {
		List<String> issuers = Objects.requireNonNullElse(apple.issuers(), List.of());
		List<String> audiences = Objects.requireNonNullElse(apple.audiences(), List.of());
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(apple.jwkSetUri()).build();
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(),
				// Notices may carry no exp, so a captured one is refused once it's older than Apple's retries.
				new JwtClaimValidator<Instant>(JwtClaimNames.IAT,
						iat -> iat != null && iat.isAfter(Instant.now().minus(MAX_AGE))),
				new JwtClaimValidator<String>(JwtClaimNames.ISS, issuers::contains),
				new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
						aud -> aud != null && aud.stream().anyMatch(audiences::contains))));
		return decoder;
	}

}

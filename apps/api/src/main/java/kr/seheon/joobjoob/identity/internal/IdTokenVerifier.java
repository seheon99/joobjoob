package kr.seheon.joobjoob.identity.internal;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/** Verifies Google and Apple ID tokens against the provider's JWKS, its issuer and our client IDs. */
@Component
class IdTokenVerifier {

	private final Map<String, JwtDecoder> decoders;

	IdTokenVerifier(IdentityProperties properties) {
		this.decoders = properties.providers()
			.entrySet()
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey, entry -> decoder(entry.getValue())));
	}

	/** Empty for an unknown provider; throws {@link org.springframework.security.oauth2.jwt.JwtException} for a bad token. */
	Optional<Jwt> verify(String provider, String idToken) {
		return Optional.ofNullable(decoders.get(provider)).map(decoder -> decoder.decode(idToken));
	}

	private static JwtDecoder decoder(IdentityProperties.Provider provider) {
		List<String> issuers = Objects.requireNonNullElse(provider.issuers(), List.of());
		List<String> audiences = Objects.requireNonNullElse(provider.audiences(), List.of());
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(provider.jwkSetUri()).build();
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(),
				new JwtClaimValidator<Object>(JwtClaimNames.EXP, Objects::nonNull),
				new JwtClaimValidator<String>(JwtClaimNames.SUB, Objects::nonNull),
				new JwtClaimValidator<String>(JwtClaimNames.ISS, issuers::contains),
				new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
						aud -> aud != null && aud.stream().anyMatch(audiences::contains))));
		return decoder;
	}

}

package kr.seheon.joobjoob.identity.internal;

import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Where each sign-in provider's ID tokens come from and which client IDs they must be issued to. */
@ConfigurationProperties("joobjoob.identity")
record IdentityProperties(Map<String, Provider> providers) {

	record Provider(List<String> issuers, List<String> audiences, String jwkSetUri) {
	}

}

package kr.seheon.joobjoob.identity.internal;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where each sign-in provider's ID tokens come from and which client IDs they must be issued to, and where withdrawn
 * users are recorded so a backup restore can't bring them back.
 */
@ConfigurationProperties("joobjoob.identity")
record IdentityProperties(Map<String, Provider> providers, WithdrawalLedger withdrawalLedger) {

	record Provider(List<String> issuers, List<String> audiences, String jwkSetUri) {
	}

	/**
	 * @param path a file outside the database and its backups (its own volume), so restoring the database never
	 * restores an older ledger
	 * @param retention how long an entry is kept; at least the longest database backup retention
	 */
	record WithdrawalLedger(Path path, Duration retention) {
	}

}

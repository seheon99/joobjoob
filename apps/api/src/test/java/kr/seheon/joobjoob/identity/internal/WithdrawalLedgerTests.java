package kr.seheon.joobjoob.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "joobjoob.identity.withdrawal-ledger.retention=P30D")
class WithdrawalLedgerTests {

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Withdrawals withdrawals;

	@Autowired
	WithdrawalLedger ledger;

	@Autowired
	WithdrawalReplay replay;

	@Value("${joobjoob.identity.withdrawal-ledger.path}")
	Path path;

	@BeforeEach
	void clearLedgerForThisDatabase() throws IOException {
		Files.deleteIfExists(path);
	}

	@Test
	void aWithdrawnUserRestoredFromABackupIsWithdrawnAgain() {
		Long user = jdbc.queryForObject("insert into users default values returning id", Long.class);
		withdrawals.withdraw(user);

		// A database backup taken before the withdrawal is restored; the ledger, on its own volume, is not.
		jdbc.update("insert into users (id) values (?)", user);
		jdbc.update("insert into user_preferences (user_id) values (?)", user);
		replay.replay();

		assertThat(jdbc.queryForObject("select count(*) from users where id = ?", Integer.class, user)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from user_preferences where user_id = ?", Integer.class, user))
			.isZero();
	}

	@Test
	void withdrawingAUserWhoIsAlreadyGoneDoesNothing() throws IOException {
		Long user = jdbc.queryForObject("insert into users default values returning id", Long.class);
		withdrawals.withdraw(user);

		withdrawals.withdraw(user);
		replay.replay();

		assertThat(Files.readAllLines(path).stream().filter(line -> line.startsWith(user.toString()))).hasSize(1);
	}

	@Test
	void entriesAreDroppedOnceNoBackupCanStillHoldTheUser() throws IOException {
		Long old = 91L;
		Long recent = 112L;
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		Files.writeString(path, old + " " + today.minusDays(31) + "\n" + recent + " " + today.minusDays(29) + "\n",
				StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE,
				java.nio.file.StandardOpenOption.APPEND);

		ledger.prune();

		assertThat(ledger.users()).contains(recent).doesNotContain(old);
	}

	@Test
	void theLedgerHoldsNothingButIdsAndDays() throws IOException {
		Long user = jdbc.queryForObject("insert into users default values returning id", Long.class);
		withdrawals.withdraw(user);

		assertThat(Files.readAllLines(path)).allMatch(line -> line.matches("[1-9][0-9]* \\d{4}-\\d{2}-\\d{2}"));
	}

	@Test
	void oldUuidEntriesAreDroppedWhenTheNumericLedgerIsReconciled() throws IOException {
		Files.writeString(path, "018f63a0-1234-7abc-8def-0123456789ab 2026-12-30\n",
				StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE,
				java.nio.file.StandardOpenOption.APPEND);

		ledger.prune();

		assertThat(ledger.users()).isEmpty();
		assertThat(Files.readAllLines(path)).isEmpty();
	}

}

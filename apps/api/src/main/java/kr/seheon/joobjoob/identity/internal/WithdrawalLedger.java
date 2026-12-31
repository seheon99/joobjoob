package kr.seheon.joobjoob.identity.internal;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
	 * Withdrawn users' ids with the day of withdrawal, one {@code <user-id> <yyyy-mm-dd>} line each, in a file kept outside
 * the database so a database restore can't roll it back. Entries live only while a database backup may still hold
 * the user; nothing else about the user is written.
 */
@Component
class WithdrawalLedger {

	private final Path path;

	private final Duration retention;

	WithdrawalLedger(IdentityProperties properties) {
		IdentityProperties.WithdrawalLedger ledger = properties.withdrawalLedger();
		if (ledger == null || ledger.path() == null || ledger.retention() == null) {
			throw new IllegalStateException("joobjoob.identity.withdrawal-ledger.path and .retention must be set");
		}
		this.path = ledger.path();
		this.retention = ledger.retention();
	}

	/** Appends {@code user} and forces it to disk before the withdrawal commits. */
	synchronized void record(Long user) {
		try {
			Files.createDirectories(path.toAbsolutePath().getParent());
			try (FileChannel file = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
					StandardOpenOption.APPEND)) {
				file.write(ByteBuffer.wrap((user + " " + today() + "\n").getBytes(StandardCharsets.UTF_8)));
				file.force(true);
			}
		}
		catch (IOException e) {
			throw new UncheckedIOException("Could not record withdrawal", e);
		}
	}

	synchronized List<Long> users() {
		return entries().stream().map(Entry::user).distinct().toList();
	}

	/** Drops entries older than the retention, which no database backup can still hold. */
	@Scheduled(fixedDelayString = "P1D", initialDelayString = "PT1M")
	synchronized void prune() {
		LocalDate oldest = today().minusDays(retention.toDays());
		List<String> kept = entries().stream()
			.filter(entry -> !entry.day().isBefore(oldest))
			.map(entry -> entry.user() + " " + entry.day())
			.toList();
		try {
			Files.createDirectories(path.toAbsolutePath().getParent());
			Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
			Files.write(temporary, kept, StandardCharsets.UTF_8);
			Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		}
		catch (IOException e) {
			throw new UncheckedIOException("Could not prune the withdrawal ledger", e);
		}
	}

	private List<Entry> entries() {
		if (!Files.exists(path)) {
			return List.of();
		}
		try {
			return Files.readAllLines(path, StandardCharsets.UTF_8)
				.stream()
				.filter(line -> !line.isBlank())
				.map(line -> line.split(" "))
			.filter(parts -> parts.length == 2 && parts[0].matches("[1-9][0-9]*"))
			.map(parts -> new Entry(Long.parseLong(parts[0]), LocalDate.parse(parts[1])))
				.toList();
		}
		catch (IOException e) {
			throw new UncheckedIOException("Could not read the withdrawal ledger", e);
		}
	}

	private static LocalDate today() {
		return LocalDate.now(ZoneOffset.UTC);
	}

	private record Entry(Long user, LocalDate day) {
	}

}

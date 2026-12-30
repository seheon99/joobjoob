package kr.seheon.joobjoob.mail.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.seheon.joobjoob.StalwartAdmin;
import kr.seheon.joobjoob.StalwartTestConfiguration;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import kr.seheon.joobjoob.mail.Mails;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
@Import({ TestcontainersConfiguration.class, StalwartTestConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MailRetentionTests {

	private static final Duration WAIT = Duration.ofSeconds(20);

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StalwartAdmin stalwart;

	@Autowired
	Stalwart mailServer;

	@Autowired
	MailRetention retention;

	@Autowired
	Mails mails;

	@Autowired
	TransactionTemplate transactions;

	@Test
	void aMailOlderThanAYearIsDeletedFromStalwartAndTheDatabase() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliver(user.address(), "news@weekly.test", "retention-1@weekly.test", null, "Old");
		Mail mail = await().atMost(WAIT).until(() -> mailOf("retention-1@weekly.test"), Mail::present);
		assertThat(eventsOf(mail.id())).isPositive();

		String blob = jdbc.queryForObject("select blob_id from mails where id = ?::uuid", String.class,
				mail.id().toString());
		jdbc.update("update mails set received_at = now() - interval '366 days' where id = ?::uuid", mail.id());
		retention.purge();

		assertThat(rowsOf(mail.id())).isZero();
		assertThat(eventsOf(mail.id())).isZero();
		assertThat(emailExists(mail.account(), mail.email())).isFalse();
		// Stalwart drops a blob once no email refers to it, a moment after the email is destroyed.
		await().atMost(WAIT).until(() -> blobGone(mail.account(), blob));
	}

	@Test
	void aMailReceivedWithinAYearIsKept() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliver(user.address(), "news@weekly.test", "retention-2@weekly.test", null, "Recent");
		Mail mail = await().atMost(WAIT).until(() -> mailOf("retention-2@weekly.test"), Mail::present);

		jdbc.update("update mails set received_at = now() - interval '364 days' where id = ?::uuid", mail.id());
		retention.purge();

		assertThat(rowsOf(mail.id())).isEqualTo(1);
		assertThat(emailExists(mail.account(), mail.email())).isTrue();
	}

	@Test
	void aFailedMailFollowsTheSameOneYearClock() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliver(user.address(), "news@weekly.test", "retention-3@weekly.test", null, "Broken");
		Mail mail = await().atMost(WAIT).until(() -> mailOf("retention-3@weekly.test"), Mail::present);
		mails.markFailed(mail.id(), "weekly-news");
		assertThat(inMailbox(mail.account(), mail.email())).isEqualTo("Failed");

		jdbc.update("update mails set received_at = now() - interval '366 days' where id = ?::uuid", mail.id());
		retention.purge();

		assertThat(rowsOf(mail.id())).isZero();
		assertThat(emailExists(mail.account(), mail.email())).isFalse();
	}

	@Test
	void aMailAlreadyGoneFromStalwartIsStillDeletedFromTheDatabase(CapturedOutput output) {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliver(user.address(), "news@weekly.test", "retention-4@weekly.test", null, "Removed");
		Mail mail = await().atMost(WAIT).until(() -> mailOf("retention-4@weekly.test"), Mail::present);
		mailServer.destroy(mail.account(), mail.email());

		jdbc.update("update mails set received_at = now() - interval '366 days' where id = ?::uuid", mail.id());
		retention.purge();

		assertThat(rowsOf(mail.id())).isZero();
		assertThat(output).doesNotContain("event=mail_purge_failed");
	}

	@Test
	void aMailThatStalwartCannotDeleteIsKeptForTomorrowsRun(CapturedOutput output) {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliver(user.address(), "news@weekly.test", "retention-5@weekly.test", null, "Stuck");
		Mail mail = await().atMost(WAIT).until(() -> mailOf("retention-5@weekly.test"), Mail::present);
		jdbc.update("update personal_addresses set stalwart_account_id = 'no-such-account' where handle = ?",
				user.handle());
		jdbc.update("update mails set received_at = now() - interval '366 days' where id = ?::uuid", mail.id());

		retention.purge();

		assertThat(rowsOf(mail.id())).isEqualTo(1);
		assertThat(output).contains("event=mail_purge_failed mail=" + mail.id());

		// Leaves no aged row behind for the other tests' purges to retry.
		jdbc.update("update personal_addresses set stalwart_account_id = ? where handle = ?", mail.account(),
				user.handle());
		retention.purge();
		assertThat(rowsOf(mail.id())).isZero();
	}

	@Test
	void aPurgedMailCannotBeReprocessed() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliver(user.address(), "news@weekly.test", "retention-6@weekly.test", null, "Reprocessed");
		Mail mail = await().atMost(WAIT).until(() -> mailOf("retention-6@weekly.test"), Mail::present);

		jdbc.update("update mails set received_at = now() - interval '366 days' where id = ?::uuid", mail.id());
		retention.purge();

		Map<String, List<String>> response = client().post()
			.uri("/internal/reprocess")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("mails", List.of(mail.id().toString())))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		assertThat(response).containsEntry("missing", List.of(mail.id().toString()));
		assertThat(rowsOf(mail.id())).isZero();
	}

	@Test
	void aPurgeWaitsForAListenerThatHoldsTheMailRow() throws Exception {
		// A listener finishing the mail's event locks the mails row, then its event row. Holding the mails row here
		// while the purge waits, then taking the event row, reproduces that order; the purge must not deadlock on it.
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliver(user.address(), "news@weekly.test", "retention-7@weekly.test", null, "Listener");
		Mail mail = await().atMost(WAIT).until(() -> mailOf("retention-7@weekly.test"), Mail::present);
		await().atMost(WAIT).until(() -> eventsOf(mail.id()) > 0);
		String event = jdbc.queryForObject("select id::text from event_publication where serialized_event like ? limit 1",
				String.class, "%" + mail.id() + "%");
		jdbc.update("update mails set received_at = now() - interval '366 days' where id = ?::uuid", mail.id());

		var executor = Executors.newSingleThreadExecutor();
		try {
			Future<?> purge = transactions.execute(status -> {
				jdbc.update("update mails set in_mail_list = in_mail_list where id = ?::uuid", mail.id());
				Future<?> started = executor.submit(retention::purge);
				await().atMost(WAIT).until(() -> jdbc.queryForObject("select count(*) from pg_stat_activity"
						+ " where wait_event_type = 'Lock' and query ilike '%delete from%'", Integer.class) > 0);
				jdbc.update("update event_publication set status = status where id = ?::uuid", UUID.fromString(event));
				return started;
			});
			purge.get(WAIT.toSeconds(), TimeUnit.SECONDS);
		}
		finally {
			executor.shutdownNow();
		}

		assertThat(rowsOf(mail.id())).isZero();
		assertThat(eventsOf(mail.id())).isZero();
	}

	private record Mail(UUID id, String account, String email) {

		boolean present() {
			return id != null;
		}

	}

	private Mail mailOf(String messageId) {
		var rows = jdbc.queryForList(
				"select m.id::text as id, p.stalwart_account_id as account, m.jmap_email_id as email"
						+ " from mails m join personal_addresses p on p.id = m.personal_address_id"
						+ " where m.message_id = ?",
				messageId);
		if (rows.isEmpty()) {
			return new Mail(null, null, null);
		}
		Map<String, Object> row = rows.getFirst();
		return new Mail(UUID.fromString((String) row.get("id")), (String) row.get("account"),
				(String) row.get("email"));
	}

	private int rowsOf(UUID mail) {
		return jdbc.queryForObject("select count(*) from mails where id = ?::uuid", Integer.class, mail.toString());
	}

	private int eventsOf(UUID mail) {
		return jdbc.queryForObject("select count(*) from event_publication where serialized_event like ?", Integer.class,
				"%" + mail + "%");
	}

	private boolean blobGone(String account, String blob) {
		try {
			mailServer.download(account, blob);
			return false;
		}
		catch (HttpClientErrorException.NotFound e) {
			return true;
		}
	}

	private boolean emailExists(String account, String email) {
		return stalwart.jmap("""
				[["Email/get",{"accountId":"%s","ids":["%s"],"properties":["id"]},"0"]]""".formatted(account, email))
			.at("/0/1/list")
			.size() == 1;
	}

	private String inMailbox(String account, String email) {
		String mailboxId = stalwart.jmap("""
				[["Email/get",{"accountId":"%s","ids":["%s"],"properties":["mailboxIds"]},"0"]]""".formatted(account, email))
			.at("/0/1/list/0/mailboxIds")
			.propertyNames()
			.iterator()
			.next();
		return stalwart.jmap("""
				[["Mailbox/get",{"accountId":"%s","ids":["%s"],"properties":["name"]},"0"]]""".formatted(account, mailboxId))
			.at("/0/1/list/0/name")
			.asString();
	}

	private record User(String token, String address) {

		String handle() {
			return address.substring(0, address.indexOf('@'));
		}

	}

	private User userWithAddress() {
		String token = client().post()
			.uri("/v1/guest-tokens")
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {})
			.get("token");
		Object id = client().get()
			.uri("/v1/me")
			.header("Authorization", "Bearer " + token)
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {})
			.get("id");
		jdbc.update("update users set linked_at = now() where id = ?::uuid", id);
		String front = "r" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).replaceAll("[^a-z0-9]", "0");
		Map<String, Object> issued = client().post()
			.uri("/v1/address")
			.header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("front", front, "back", "aaaaaa"))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return new User(token, (String) issued.get("address"));
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

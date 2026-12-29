package kr.seheon.joobjoob.mail.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.seheon.joobjoob.StalwartAdmin;
import kr.seheon.joobjoob.StalwartTestConfiguration;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
@Import({ TestcontainersConfiguration.class, StalwartTestConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MailSyncTests {

	private static final Duration WAIT = Duration.ofSeconds(20);

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StalwartAdmin stalwart;

	@Autowired
	MailSyncConfiguration.Reconciliation reconciliation;

	@Autowired
	MailSync sync;

	@Test
	void mailSentOverSmtpAppearsInTheMailList() {
		stalwart.spamScore(100);
		var user = userWithAddress();

		stalwart.deliver(user.address(), "news@weekly.test", "weekly-1@weekly.test", "Weekly <weekly.test>",
				"Weekly #1");

		await().atMost(WAIT).until(() -> mails(user).size() == 1);
		assertThat(mails(user).getFirst()).containsEntry("from", "news@weekly.test")
			.containsEntry("subject", "Weekly #1")
			.containsKey("receivedAt");
	}

	@Test
	void mailSentOverSmtpToANumberedAddressAppearsInTheMailList() {
		stalwart.spamScore(100);
		var user = numberedUserWithAddress();

		stalwart.deliver(user.address(), "news@weekly.test", "numbered-1@weekly.test", null, "Numbered mail");

		await().atMost(WAIT).until(() -> mails(user).size() == 1);
		assertThat(mails(user).getFirst()).containsEntry("from", "news@weekly.test")
			.containsEntry("subject", "Numbered mail");
	}

	@Test
	void laterMailIsAddedAndTheSameMessageIsListedOnce(CapturedOutput output) {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliver(user.address(), "news@weekly.test", "weekly-2@weekly.test", null, "First");
		await().atMost(WAIT).until(() -> mails(user).size() == 1);

		stalwart.deliver(user.address(), "news@weekly.test", "weekly-2@weekly.test", null, "First again");
		stalwart.deliver(user.address(), "other@daily.test", "daily-1@daily.test", "Daily <daily.test>", "Second");

		await().atMost(WAIT).until(() -> mails(user).size() == 2);
		await().during(Duration.ofSeconds(3)).atMost(WAIT).until(() -> mails(user).size() == 2);
		assertThat(mails(user)).extracting(mail -> mail.get("subject")).containsExactly("Second", "First");
		assertThat(output).contains("event=newsletter_unknown_sender list_id=daily.test")
			.doesNotContain("other@daily.test");
	}

	@Test
	void aUserReadsTheirOwnMailButNotAnotherUsers() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		var other = userWithAddress();
		stalwart.deliverRaw(user.address(), "news@weekly.test", """
				From: news@weekly.test
				To: %s
				Subject: Please confirm
				Message-ID: <read-1@weekly.test>
				MIME-Version: 1.0
				Content-Type: multipart/alternative; boundary="b"

				--b
				Content-Type: text/plain; charset=utf-8

				Confirm at https://weekly.test/confirm
				--b
				Content-Type: text/html; charset=utf-8

				<p><a href="https://weekly.test/confirm">Confirm</a></p>
				--b--
				""".formatted(user.address()));
		await().atMost(WAIT).until(() -> mails(user).size() == 1);
		String id = (String) mails(user).getFirst().get("id");

		Map<String, Object> mail = client().get()
			.uri("/v1/mail/{id}", id)
			.header("Authorization", "Bearer " + user.token())
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});

		assertThat(mail).containsEntry("id", id)
			.containsEntry("from", "news@weekly.test")
			.containsEntry("subject", "Please confirm")
			.containsKey("receivedAt");
		assertThat((String) mail.get("html")).contains("<a href=\"https://weekly.test/confirm\">Confirm</a>");
		assertThat((String) mail.get("text")).contains("Confirm at https://weekly.test/confirm");
		for (String path : List.of("/v1/mail/" + id, "/v1/mail/" + UUID.randomUUID())) {
			int status = client().get()
				.uri(path)
				.header("Authorization", "Bearer " + other.token())
				.exchange((req, res) -> res.getStatusCode().value());
			assertThat(status).isEqualTo(404);
		}
	}

	@Test
	void junkMailIsSyncedToo() {
		stalwart.spamScore(-100);
		var user = userWithAddress();

		stalwart.deliver(user.address(), "promo@spammy.test", "spam-1@spammy.test", null, "Junk");

		await().atMost(WAIT).until(() -> mails(user).size() == 1);
		assertThat(mails(user).getFirst()).containsEntry("subject", "Junk");
	}

	@Test
	void aLostStateTokenFallsBackToAFullResyncWithoutDuplicates() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		stalwart.deliver(user.address(), "news@weekly.test", "resync-1@weekly.test", null, "Before");
		await().atMost(WAIT).until(() -> mails(user).size() == 1);

		// A state Stalwart never issued: it answers cannotCalculateChanges.
		jdbc.update("update personal_addresses set jmap_email_state = 'sffffff' where handle = ?", user.handle());
		stalwart.deliver(user.address(), "news@weekly.test", "resync-2@weekly.test", null, "After");

		await().atMost(WAIT).until(() -> mails(user).size() == 2);
		assertThat(jdbc.queryForObject("select jmap_email_state from personal_addresses where handle = ?", String.class,
				user.handle()))
			.isNotEqualTo("sffffff");
	}

	@Test
	void anyOtherChangesErrorFailsTheSyncWithoutAdvancingTheState() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		jdbc.update("update personal_addresses set jmap_email_state = 'zzzz' where handle = ?", user.handle());
		String account = stalwart.account(user.handle()).path("id").asString();

		assertThatThrownBy(() -> sync.sync(account)).isInstanceOf(IllegalStateException.class);

		assertThat(jdbc.queryForObject("select jmap_email_state from personal_addresses where handle = ?", String.class,
				user.handle()))
			.isEqualTo("zzzz");
	}

	@Test
	void reconciliationPicksUpMailWhoseWebhookWasDropped() {
		var user = userWithAddress();
		String account = stalwart.account(user.handle()).path("id").asString();
		String inbox = stalwart.jmap("""
				[["Mailbox/query",{"accountId":"%s","filter":{"role":"inbox"}},"0"]]""".formatted(account))
			.at("/0/1/ids/0")
			.asString();
		// Created over JMAP rather than delivered, so no ingest webhook fires.
		stalwart.jmap("""
				[["Email/set",{"accountId":"%s","create":{"m":{"mailboxIds":{"%s":true},
				  "from":[{"email":"news@dropped.test"}],"subject":"Dropped","messageId":["dropped-1@dropped.test"],
				  "bodyValues":{"1":{"value":"Hello."}},"textBody":[{"partId":"1","type":"text/plain"}]}}},"0"]]"""
			.formatted(account, inbox));
		await().during(Duration.ofSeconds(3)).atMost(WAIT).until(() -> mails(user).isEmpty());

		reconciliation.run();

		await().atMost(WAIT).until(() -> mails(user).size() == 1);
		assertThat(mails(user).getFirst()).containsEntry("from", "news@dropped.test");
	}

	@Test
	void theWebhookIsNotReachableThroughThePublicRoute() {
		var response = client().post()
			.uri("/internal/stalwart/events")
			.header("X-Forwarded-For", "203.0.113.7")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"events\":[]}")
			.exchange((req, res) -> res.getStatusCode().value());

		assertThat(response).isEqualTo(404);
	}

	@Test
	void eventsForAccountsWithoutAnActiveUserAreIgnored() {
		var response = client().post()
			.uri("/internal/stalwart/events")
			.contentType(MediaType.APPLICATION_JSON)
			.body("""
					{"events":[{"type":"message-ingest.ham","data":{"accountId":999999}},
					           {"type":"other.event","data":{}}]}""")
			.exchange((req, res) -> res.getStatusCode().value());

		assertThat(response).isEqualTo(204);
	}

	@Test
	void mailOfAWithdrawnUserIsNeverRecorded() {
		stalwart.spamScore(100);
		var user = userWithAddress();
		client().delete().uri("/v1/me").header("Authorization", "Bearer " + user.token()).retrieve().toBodilessEntity();

		stalwart.deliver(user.address(), "news@weekly.test", "withdrawn-1@weekly.test", null, "Gone");
		reconciliation.run();

		await().during(Duration.ofSeconds(3)).atMost(WAIT)
			.until(() -> jdbc.queryForObject("select count(*) from mails where message_id = 'withdrawn-1@weekly.test'",
					Integer.class) == 0
					&& jdbc.queryForObject("select count(*) from articles where title = 'Gone'", Integer.class) == 0);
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
		String front = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).replaceAll("[^a-z0-9]", "0");
		Map<String, Object> issued = client().post()
			.uri("/v1/address")
			.header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("handle", front))
			.retrieve()
			.body(new ParameterizedTypeReference<>() {});
		return new User(token, (String) issued.get("address"));
	}

	private User numberedUserWithAddress() {
		String token = client().post().uri("/v1/guest-tokens").retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {}).get("token");
		Object id = client().get().uri("/v1/me").header("Authorization", "Bearer " + token)
			.retrieve().body(new ParameterizedTypeReference<Map<String, Object>>() {}).get("id");
		jdbc.update("update users set linked_at = now() where id = ?::uuid", id);
		String handle = "numbered";
		Map<String, Object> issued = client().post().uri("/v1/address").header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON).body(Map.of("handle", handle)).retrieve()
			.body(new ParameterizedTypeReference<>() {});
		assertThat(issued.get("address")).asString().matches("[1-9][0-9]*-numbered@mail\\.example\\.test");
		return new User(token, (String) issued.get("address"));
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> mails(User user) {
		return (List<Map<String, Object>>) client().get()
			.uri("/v1/mail")
			.header("Authorization", "Bearer " + user.token())
			.retrieve()
			.body(new ParameterizedTypeReference<Map<String, Object>>() {})
			.get("mails");
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

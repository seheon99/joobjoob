package kr.seheon.joobjoob.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.config.Task;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Signing in with a sign-in link or its 6-digit code (docs/adr/0005-email-sign-in-link.md). */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EmailSignInTests {

	static final FakeSmtpServer SMTP = new FakeSmtpServer();

	@DynamicPropertySource
	static void configure(DynamicPropertyRegistry registry) {
		StubIdentityProvider.register(registry);
		registry.add("joobjoob.identity.email.smtp.host", () -> "127.0.0.1");
		registry.add("joobjoob.identity.email.smtp.port", SMTP::port);
		registry.add("joobjoob.identity.email.smtp.security", () -> "none");
		registry.add("joobjoob.identity.email.from", () -> "sign-in@joobjoob.test");
		registry.add("joobjoob.identity.email.web-origin", () -> "https://web.joobjoob.test");
		registry.add("joobjoob.identity.email.blocked-domains", () -> "blocked.test,Own.Example.");
	}

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	ScheduledTaskHolder scheduled;

	ApiClient api;

	@BeforeEach
	void start() {
		api = new ApiClient(port);
		jdbc.update("delete from sign_in_emails");
		SMTP.refuse(false);
	}

	@Test
	void theMailedLinkSignsTheOpeningDeviceInAndKeepsItsGuestData() {
		String requester = api.guestToken();
		String email = address();
		assertThat(api.requestMail(requester, email.toUpperCase()).status()).isEqualTo(204);

		FakeSmtpServer.Mail mail = SMTP.to(email).getLast();
		assertThat(mail.from()).isEqualTo("sign-in@joobjoob.test");
		assertThat(mail.body()).contains("https://web.joobjoob.test/sign-in/email#token=");

		String opener = api.guestToken();
		Object openerId = api.me(opener).get("id");
		assertThat(api.post(opener, "/v1/sign-in-emails/preview", Map.of("linkToken", linkToken(mail))).body())
			.containsEntry("email", email)
			.containsEntry("purpose", "SIGN_IN");

		ApiClient.Response signedIn = api.signIn(opener, Map.of("linkToken", linkToken(mail)));

		assertThat(signedIn.status()).isEqualTo(200);
		assertThat(api.me(signedIn.token())).containsEntry("id", openerId)
			.containsEntry("linked", true)
			.containsEntry("provider", "email");
		assertThat(api.status(opener)).as("the guest token is replaced").isEqualTo(401);
		assertThat(api.status(requester)).isEqualTo(200);
	}

	@Test
	void theLinkAndTheCodeWorkOnceBetweenThem() {
		String email = address();
		FakeSmtpServer.Mail mail = mailed(api.guestToken(), email);
		assertThat(api.signIn(api.guestToken(), Map.of("linkToken", linkToken(mail))).status()).isEqualTo(200);

		assertThat(api.signIn(api.guestToken(), Map.of("linkToken", linkToken(mail))).status()).isEqualTo(410);
		assertThat(api.signIn(api.guestToken(), Map.of("email", email, "code", code(mail))).status()).isEqualTo(400);
		assertThat(api.post(api.guestToken(), "/v1/sign-in-emails/preview", Map.of("linkToken", linkToken(mail)))
			.status()).isEqualTo(410);
	}

	@Test
	void theCodeSignsInOnTheDeviceThatTypesItAndReachesTheSameAccountLater() {
		String guest = api.guestToken();
		Object id = api.me(guest).get("id");
		String email = address();
		FakeSmtpServer.Mail mail = mailed(guest, email);

		ApiClient.Response first = api.signIn(guest, Map.of("email", " " + email.toUpperCase(), "code", code(mail)));

		assertThat(first.status()).isEqualTo(200);
		assertThat(api.me(first.token())).containsEntry("id", id);
		jdbc.update("delete from sign_in_emails");
		String another = api.guestToken();
		ApiClient.Response again = api.signIn(another, Map.of("email", email, "code", code(mailed(another, email))));
		assertThat(api.me(again.token())).containsEntry("id", id);
	}

	@Test
	void linksAndCodesExpireAfterFifteenMinutes() {
		String guest = api.guestToken();
		String email = address();
		FakeSmtpServer.Mail mail = mailed(guest, email);
		assertThat(jdbc.queryForObject("select extract(epoch from expires_at - created_at)::int from sign_in_emails",
				Integer.class)).isEqualTo(900);
		jdbc.update("update sign_in_emails set expires_at = now() - interval '1 second'");

		assertThat(api.signIn(guest, Map.of("linkToken", linkToken(mail))).status()).isEqualTo(410);
		assertThat(api.signIn(guest, Map.of("email", email, "code", code(mail))).status()).isEqualTo(400);
		assertThat(api.me(guest)).containsEntry("linked", false);
	}

	@Test
	void fiveWrongCodesKillTheCodeButNotTheLink() {
		String guest = api.guestToken();
		String email = address();
		FakeSmtpServer.Mail mail = mailed(guest, email);
		String wrong = code(mail).equals("000000") ? "000001" : "000000";
		for (int i = 0; i < 5; i++) {
			assertThat(api.signIn(guest, Map.of("email", email, "code", wrong)).status()).isEqualTo(400);
		}

		assertThat(api.signIn(guest, Map.of("email", email, "code", code(mail))).status()).isEqualTo(400);
		assertThat(api.signIn(guest, Map.of("linkToken", linkToken(mail))).status()).isEqualTo(200);
	}

	@Test
	void anotherMailToTheSameAddressWaitsSixtySeconds() {
		String email = address();
		assertThat(api.requestMail(api.guestToken(), email).status()).isEqualTo(204);

		ApiClient.Response again = api.requestMail(api.guestToken(), email);
		assertThat(again.status()).isEqualTo(429);
		assertThat(again.retryAfter()).isBetween(1, 60);
		assertThat(SMTP.to(email)).hasSize(1);

		age("61 seconds");
		assertThat(api.requestMail(api.guestToken(), email).status()).isEqualTo(204);
		assertThat(SMTP.to(email)).hasSize(2);
	}

	@Test
	void oneAddressGetsAtMostFiveMailsAnHourAndTenADay() {
		String email = address();
		for (int i = 0; i < 5; i++) {
			assertThat(api.requestMail(api.guestToken(), email).status()).isEqualTo(204);
			age("61 seconds");
		}
		assertThat(api.requestMail(api.guestToken(), email).status()).isEqualTo(429);

		age("1 hour");
		for (int i = 0; i < 5; i++) {
			assertThat(api.requestMail(api.guestToken(), email).status()).isEqualTo(204);
			age("61 seconds");
		}
		age("1 hour");
		assertThat(api.requestMail(api.guestToken(), email).status()).isEqualTo(429);
	}

	@Test
	void oneUserCanMailOnlyFiveTimesAnHourWhateverTheAddress() {
		String guest = api.guestToken();
		for (int i = 0; i < 5; i++) {
			assertThat(api.requestMail(guest, address()).status()).isEqualTo(204);
		}

		assertThat(api.requestMail(guest, address()).status()).isEqualTo(429);
	}

	@Test
	void blockedDomainsAndTheirSubdomainsAreRefused() {
		String guest = api.guestToken();
		for (String email : List.of("a@blocked.test", "a@Mail.BLOCKED.test", "a@blocked.test.", "a@x.y.own.example")) {
			assertThat(api.requestMail(guest, email).status()).as(email).isEqualTo(400);
			assertThat(SMTP.to(email)).isEmpty();
		}

		assertThat(api.requestMail(guest, "a-" + UUID.randomUUID() + "@notblocked.test").status()).isEqualTo(204);
	}

	@Test
	void whatIsNotOneEmailAddressIsRefused() {
		String guest = api.guestToken();
		for (String email : List.of("", "a", "a@b", "a b@c.test", "a@c.test,d@c.test", "A <a@c.test>",
				"a@c.test\r\nBcc: d@c.test", "a@@c.test", "a@-c.test", ".a@c.test", "a..b@c.test")) {
			assertThat(api.requestMail(guest, email).status()).as(email).isEqualTo(400);
		}
		assertThat(api.post(guest, "/v1/sign-in-emails", Map.of()).status()).isEqualTo(400);
		assertThat(api.signIn(guest, Map.of()).status()).isEqualTo(400);
	}

	@Test
	void aMailThatCouldNotBeSentDoesNotCountAgainstTheWait() {
		String guest = api.guestToken();
		String email = address();
		SMTP.refuse(true);
		assertThat(api.requestMail(guest, email).status()).isEqualTo(503);

		SMTP.refuse(false);
		assertThat(api.requestMail(guest, email).status()).isEqualTo(204);
	}

	@Test
	void aGoogleAccountWithTheSameAddressIsNotMerged() {
		String email = address();
		String google = api.googleAccount("g-" + email, email);

		String guest = api.guestToken();
		ApiClient.Response signedIn = api.signIn(guest,
				Map.of("linkToken", linkToken(mailed(guest, email))));

		assertThat(api.me(signedIn.token()).get("id")).isNotEqualTo(api.me(google).get("id"));
	}

	@Test
	void anAccountSigningInWithAnotherAccountsLinkIsRefusedAndTheLinkStays() {
		String google = api.googleAccount("g-" + UUID.randomUUID(), null);
		String guest = api.guestToken();
		FakeSmtpServer.Mail mail = mailed(guest, address());

		assertThat(api.signIn(google, Map.of("linkToken", linkToken(mail))).status()).isEqualTo(409);
		assertThat(api.signIn(guest, Map.of("linkToken", linkToken(mail))).status()).isEqualTo(200);
	}

	@Test
	void anAccountUserAddsAnEmailAddressAndThenSignsInWithIt() {
		String google = api.googleAccount("g-" + UUID.randomUUID(), null);
		Object id = api.me(google).get("id");
		String email = address();
		FakeSmtpServer.Mail mail = mailed(google, email);
		assertThat(mail.subject()).contains("연결");

		assertThat(api.post(google, "/v1/identities/email", Map.of("email", email, "code", code(mail))).status())
			.isEqualTo(204);

		assertThat(api.identities(google)).extracting(identity -> identity.get("provider"), i -> i.get("email"))
			.containsExactly(org.assertj.core.groups.Tuple.tuple("google", null),
					org.assertj.core.groups.Tuple.tuple("email", email));
		jdbc.update("delete from sign_in_emails");
		String guest = api.guestToken();
		ApiClient.Response signedIn = api.signIn(guest, Map.of("linkToken", linkToken(mailed(guest, email))));
		assertThat(api.me(signedIn.token())).containsEntry("id", id);
	}

	@Test
	void aMailThatAddsAnAddressWorksOnlyForTheAccountThatAskedForIt() {
		// Otherwise someone could send their own linking mail to a victim and add their address to the victim's account.
		String owner = api.googleAccount("g-" + UUID.randomUUID(), null);
		String victim = api.googleAccount("g-" + UUID.randomUUID(), null);
		String email = address();
		FakeSmtpServer.Mail mail = mailed(owner, email);
		Map<String, String> link = Map.of("linkToken", linkToken(mail));

		assertThat(api.post(victim, "/v1/identities/email", link).status()).isEqualTo(410);
		assertThat(api.post(victim, "/v1/identities/email", Map.of("email", email, "code", code(mail))).status())
			.isEqualTo(400);
		assertThat(api.signIn(api.guestToken(), link).status()).isEqualTo(410);
		assertThat(api.post(owner, "/v1/sign-in-emails/preview", link).body()).containsEntry("purpose", "LINK");
		assertThat(api.post(victim, "/v1/sign-in-emails/preview", link).status()).isEqualTo(410);
		assertThat(api.post(owner, "/v1/identities/email", link).status()).isEqualTo(204);
	}

	@Test
	void aSignInMailCannotAddAnAddressAndGuestsAddNothing() {
		String guest = api.guestToken();
		FakeSmtpServer.Mail mail = mailed(guest, address());
		Map<String, String> link = Map.of("linkToken", linkToken(mail));

		assertThat(api.post(guest, "/v1/identities/email", link).status()).isEqualTo(403);
		assertThat(api.post(api.googleAccount("g-" + UUID.randomUUID(), null), "/v1/identities/email", link).status())
			.isEqualTo(410);
	}

	@Test
	void changingTheAddressIsAddingTheNewOneAndRemovingTheOld() {
		String guest = api.guestToken();
		String old = address();
		String account = api.signIn(guest, Map.of("linkToken", linkToken(mailed(guest, old)))).token();
		String next = address();
		assertThat(api.post(account, "/v1/identities/email", Map.of("linkToken", linkToken(mailed(account, next))))
			.status()).isEqualTo(204);
		Object oldId = api.identities(account).getFirst().get("id");

		assertThat(api.unlink(account, oldId)).isEqualTo(204);

		assertThat(api.identities(account)).extracting(identity -> identity.get("email")).containsExactly(next);
		assertThat(api.status(account)).isEqualTo(200);
		assertThat(api.unlink(account, api.identities(account).getFirst().get("id")))
			.as("the only way back into the account stays")
			.isEqualTo(409);
		assertThat(api.unlink(account, UUID.randomUUID())).isEqualTo(404);
	}

	@Test
	void identitiesOfOtherAccountsCannotBeRemovedOrTaken() {
		String email = address();
		String guest = api.guestToken();
		String emailAccount = api.signIn(guest, Map.of("linkToken", linkToken(mailed(guest, email)))).token();
		Object identity = api.identities(emailAccount).getFirst().get("id");
		String google = api.googleAccount("g-" + UUID.randomUUID(), null);

		assertThat(api.unlink(google, identity)).isEqualTo(404);
		age("61 seconds");
		assertThat(api.post(google, "/v1/identities/email", Map.of("linkToken", linkToken(mailed(google, email))))
			.status()).isEqualTo(409);
		assertThat(api.identities(google)).hasSize(1);
	}

	@Test
	void anAccountUserLinksAndUnlinksGoogleAndApple() {
		String guest = api.guestToken();
		String account = api.signIn(guest, Map.of("linkToken", linkToken(mailed(guest, address())))).token();
		Object id = api.me(account).get("id");
		String subject = "g-" + UUID.randomUUID();

		assertThat(api.linkGoogle(account, subject)).isEqualTo(204);

		assertThat(api.identities(account)).extracting(identity -> identity.get("provider"))
			.containsExactly("email", "google");
		assertThat(api.me(api.googleAccount(subject, null))).containsEntry("id", id);
		assertThat(api.linkGoogle(account, "g-" + UUID.randomUUID())).as("one Google account each").isEqualTo(409);
		assertThat(api.linkGoogle(api.googleAccount("g-" + UUID.randomUUID(), null), subject)).isEqualTo(409);
		assertThat(api.linkGoogle(api.guestToken(), "g-" + UUID.randomUUID())).isEqualTo(403);
		assertThat(api.unlink(account, api.identities(account).getLast().get("id"))).isEqualTo(204);
	}

	@Test
	void addressesOfOldSignInMailsArePurgedOnASchedule() {
		String old = address();
		mailed(api.guestToken(), old);
		age("24 hours");
		String recent = address();
		mailed(api.guestToken(), recent);

		runScheduledPurge();

		assertThat(jdbc.queryForList("select email from sign_in_emails", String.class)).containsExactly(recent);
	}

	private static String address() {
		return "user-" + UUID.randomUUID() + "@mail.test";
	}

	private FakeSmtpServer.Mail mailed(String bearer, String email) {
		assertThat(api.requestMail(bearer, email).status()).isEqualTo(204);
		return SMTP.to(email).getLast();
	}

	/** Runs what the scheduler runs to purge old sign-in mails, without waiting an hour for it. */
	private void runScheduledPurge() {
		Runnable purge = scheduled.getScheduledTasks()
			.stream()
			.map(ScheduledTask::getTask)
			.filter(task -> task.toString().endsWith("SignInEmails.purge"))
			.map(Task::getRunnable)
			.findFirst()
			.orElseThrow(() -> new AssertionError("The purge of old sign-in mails isn't scheduled"));
		purge.run();
	}

	/** Moves every earlier mail into the past, as if the time had gone by. */
	private void age(String interval) {
		jdbc.update("update sign_in_emails set created_at = created_at - cast(? as interval),"
				+ " expires_at = expires_at - cast(? as interval)", interval, interval);
	}

	private static String linkToken(FakeSmtpServer.Mail mail) {
		return match(mail, "#token=([A-Za-z0-9_-]+)");
	}

	private static String code(FakeSmtpServer.Mail mail) {
		return match(mail, "(?m)^(\\d{6})\\s*$");
	}

	private static String match(FakeSmtpServer.Mail mail, String pattern) {
		Matcher matcher = Pattern.compile(pattern).matcher(mail.body());
		assertThat(matcher.find()).as(pattern).isTrue();
		return matcher.group(1);
	}

}

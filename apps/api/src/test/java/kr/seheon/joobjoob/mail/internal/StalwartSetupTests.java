package kr.seheon.joobjoob.mail.internal;

import static org.assertj.core.api.Assertions.assertThat;

import kr.seheon.joobjoob.StalwartAdmin;
import kr.seheon.joobjoob.StalwartTestConfiguration;
import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** The app sets up a bare Stalwart itself, and setting it up again changes nothing. */
@Import({ TestcontainersConfiguration.class, StalwartTestConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StalwartSetupTests {

	@Autowired
	Stalwart stalwart;

	@Autowired
	StalwartAdmin admin;

	@Test
	void startupCreatesTheDomainAndSettingUpAgainAddsNothing() {
		assertThat(domains()).isEqualTo(1);
		int webhooks = webhooks();
		assertThat(webhooks).isEqualTo(1);

		stalwart.ensureDomain();
		stalwart.ensureWebhook("http://example.invalid/internal/stalwart/events");
		stalwart.ensureWebhook("http://example.invalid/internal/stalwart/events");

		assertThat(domains()).isEqualTo(1);
		assertThat(webhooks()).isEqualTo(webhooks + 1);
	}

	private int domains() {
		return admin.jmap("[[\"x:Domain/query\",{\"filter\":{\"name\":\"%s\"}},\"0\"]]"
			.formatted(StalwartTestConfiguration.DOMAIN)).at("/0/1/ids").size();
	}

	private int webhooks() {
		return admin.jmap("[[\"x:WebHook/query\",{},\"0\"]]").at("/0/1/ids").size();
	}

}

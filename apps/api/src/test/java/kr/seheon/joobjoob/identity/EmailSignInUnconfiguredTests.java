package kr.seheon.joobjoob.identity;

import static org.assertj.core.api.Assertions.assertThat;

import kr.seheon.joobjoob.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** Without SMTP settings the API starts, and only email sign-in is off. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "joobjoob.identity.email.smtp.host=", "joobjoob.identity.email.from=",
				"joobjoob.identity.email.web-origin=" })
class EmailSignInUnconfiguredTests {

	@LocalServerPort
	int port;

	@Test
	void asksForNoMail() {
		ApiClient api = new ApiClient(port);

		assertThat(api.requestMail(api.guestToken(), "someone@mail.test").status()).isEqualTo(503);
	}

}

package kr.seheon.joobjoob;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

/**
 * A real Stalwart mail server for mail tests, bootstrapped the way the operator sets up production: a domain, a
 * service account with the Admin role, and an API key for it that the app gets as its properties. Import it next to
 * {@link TestcontainersConfiguration}; tests that don't import it run without Stalwart.
 */
@TestConfiguration(proxyBeanMethods = false)
public class StalwartTestConfiguration {

	public static final String DOMAIN = "joobjoob.seheon.kr";

	@Bean
	public GenericContainer<?> stalwartContainer() {
		return new GenericContainer<>(DockerImageName.parse("stalwartlabs/stalwart:v1.2.4"))
			.withExposedPorts(StalwartAdmin.SMTP_PORT, StalwartAdmin.HTTP_PORT)
			.withEnv("STALWART_RECOVERY_ADMIN", StalwartAdmin.RECOVERY_ADMIN)
			// With a config file present Stalwart skips its setup wizard and starts the mail services.
			.withCopyToContainer(Transferable.of("{\"@type\":\"RocksDb\",\"path\":\"/var/lib/stalwart/\"}"),
					"/etc/stalwart/config.json")
			// Lets a webhook reach the app on the host (host.testcontainers.internal).
			.withAccessToHost(true)
			.waitingFor(Wait.forHttp("/healthz/ready").forPort(StalwartAdmin.HTTP_PORT));
	}

	@Bean
	public StalwartAdmin stalwartAdmin(GenericContainer<?> stalwartContainer) {
		return new StalwartAdmin(stalwartContainer, DOMAIN);
	}

	/** Once the app listens, points Stalwart's ingest webhook at its {@code /internal} endpoint. */
	@Bean
	ApplicationListener<WebServerInitializedEvent> stalwartWebhook(StalwartAdmin stalwartAdmin) {
		return event -> {
			int port = event.getWebServer().getPort();
			Testcontainers.exposeHostPorts(port);
			stalwartAdmin.registerWebhook("http://host.testcontainers.internal:" + port + "/internal/stalwart/events");
		};
	}

	@Bean
	DynamicPropertyRegistrar stalwartProperties(StalwartAdmin stalwartAdmin) {
		return registry -> {
			registry.add("joobjoob.mail.stalwart.url", stalwartAdmin::baseUrl);
			registry.add("joobjoob.mail.stalwart.domain", () -> DOMAIN);
			registry.add("joobjoob.mail.stalwart.api-key", stalwartAdmin::apiKey);
		};
	}

}

package kr.seheon.joobjoob;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.GenericContainer;

/**
 * A real Stalwart mail server for mail tests, pinned to a recovery admin and set up from {@code apps/mail/plan.ndjson}
 * the way production is. Import it next to {@link TestcontainersConfiguration}; tests that don't import it run without Stalwart.
 */
@TestConfiguration(proxyBeanMethods = false)
public class StalwartTestConfiguration {

	public static final String DOMAIN = "joobjoob.seheon.kr";

	@Bean
	public GenericContainer<?> stalwartContainer() {
		return StalwartAdmin.container();
	}

	/** Sets Stalwart up from {@code apps/mail/plan.ndjson}, the way a deploy does. */
	@Bean
	public StalwartAdmin stalwartAdmin(GenericContainer<?> stalwartContainer) {
		var admin = new StalwartAdmin(stalwartContainer);
		admin.applyPlan();
		return admin;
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
			registry.add("joobjoob.mail.stalwart.admin", () -> StalwartAdmin.RECOVERY_ADMIN);
		};
	}

}

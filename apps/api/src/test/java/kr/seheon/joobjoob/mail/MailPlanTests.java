package kr.seheon.joobjoob.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import kr.seheon.joobjoob.StalwartAdmin;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;

/** {@code apps/mail/plan.ndjson} sets up a bare Stalwart, and applying it again changes nothing. */
class MailPlanTests {

	@Test
	void thePlanCreatesTheDomainAndOnlyItsWebhookAndCanBeAppliedAgain() {
		try (GenericContainer<?> container = StalwartAdmin.container()) {
			container.start();
			var admin = StalwartAdmin.of(container);
			admin.registerWebhook("http://stale.invalid/events");

			admin.applyPlan();
			admin.applyPlan();

			assertThat(names(admin, "Domain", "name")).isEqualTo(List.of("joobjoob.seheon.kr"));
			assertThat(names(admin, "WebHook", "url"))
				.isEqualTo(List.of("http://joobjoob-api:8080/internal/stalwart/events"));
		}
	}

	private static List<String> names(StalwartAdmin admin, String object, String property) {
		JsonNode list = admin.jmap("""
				[["x:%1$s/query",{},"0"],
				 ["x:%1$s/get",{"#ids":{"resultOf":"0","name":"x:%1$s/query","path":"/ids"}},"1"]]""".formatted(object))
			.at("/1/1/list");
		List<String> names = new ArrayList<>();
		for (JsonNode item : list) {
			names.add(item.path(property).asString());
		}
		return names;
	}

}

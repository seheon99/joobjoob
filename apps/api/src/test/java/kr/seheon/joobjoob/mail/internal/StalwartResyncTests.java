package kr.seheon.joobjoob.mail.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A full resync over a fake JMAP server whose Inbox changes between two query pages. */
class StalwartResyncTests {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Test
	void mailMovedOutDuringAFullResyncDoesNotHideOtherMail() throws IOException {
		List<String> inbox = new ArrayList<>(IntStream.range(0, 300).mapToObj(i -> "e" + i).toList());
		int[] queryState = { 1 };
		int[] pages = { 0 };
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/jmap/", exchange -> {
			JsonNode calls = JSON.readTree(exchange.getRequestBody()).path("methodCalls");
			Object responses;
			if (calls.path(0).path(0).asString().equals("Email/get")) {
				responses = List.of(List.of("Email/get", Map.of("state", "s0", "list", List.of()), "0"));
			}
			else {
				int position = calls.path(0).path(1).path("position").asInt();
				int limit = calls.path(0).path(1).path("limit").asInt();
				List<String> ids = List.copyOf(inbox.subList(Math.min(position, inbox.size()),
						Math.min(position + limit, inbox.size())));
				responses = List.of(
						List.of("Email/query", Map.of("ids", ids, "queryState", "q" + queryState[0]), "0"),
						List.of("Email/get", Map.of("state", "s0", "list", ids.stream().map(id -> Map.of("id", id,
								"blobId", "b" + id, "mailboxIds", Map.of("inbox", true), "receivedAt",
								"2026-12-01T00:00:00Z")).toList()), "1"));
				if (++pages[0] == 1) {
					// Processing moves the first mail out of Inbox right after the first page was read.
					inbox.removeFirst();
					queryState[0]++;
				}
			}
			byte[] body = JSON.writeValueAsString(Map.of("methodResponses", responses)).getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		try {
			var stalwart = new Stalwart(new Stalwart.Properties(
					"http://localhost:" + server.getAddress().getPort(), "admin:secret", "example.org", null));

			Stalwart.Changes everything = stalwart.everything("a", Set.of("inbox"));

			assertThat(everything.emails()).extracting(Stalwart.Email::id).contains("e256", "e299");
			assertThat(everything.newState()).isEqualTo("s0");
		}
		finally {
			server.stop(0);
		}
	}

}

package kr.seheon.joobjoob;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;

/** Talks to the test Stalwart as its recovery admin, the way an operator would. */
public class StalwartAdmin {

	static final int SMTP_PORT = 25;

	static final int HTTP_PORT = 8080;

	static final String RECOVERY_ADMIN = "admin:test-admin-password";

	private final GenericContainer<?> container;

	private final String domain;

	private final RestClient client;

	private String apiKey;

	StalwartAdmin(GenericContainer<?> container, String domain) {
		this.container = container;
		this.domain = domain;
		String[] admin = RECOVERY_ADMIN.split(":");
		this.client = RestClient.builder()
			.baseUrl(baseUrl())
			.defaultHeaders(headers -> headers.setBasicAuth(admin[0], admin[1]))
			.build();
	}

	public String baseUrl() {
		return "http://" + container.getHost() + ":" + container.getMappedPort(HTTP_PORT);
	}

	public String smtpHost() {
		return container.getHost();
	}

	public int smtpPort() {
		return container.getMappedPort(SMTP_PORT);
	}

	/**
	 * Sends JMAP method calls (a JSON array of invocations) with the core, mail and Stalwart management capabilities
	 * and returns the {@code methodResponses} array.
	 */
	public JsonNode jmap(String methodCalls) {
		String body = """
				{"using":["urn:ietf:params:jmap:core","urn:ietf:params:jmap:mail","urn:stalwart:jmap"],
				 "methodCalls":%s}""".formatted(methodCalls);
		JsonNode response = client.post()
			.uri("/jmap/")
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.retrieve()
			.body(JsonNode.class);
		return response.get("methodResponses");
	}

	/** The account Stalwart holds under {@code name}, or a missing node. */
	public JsonNode account(String name) {
		JsonNode ids = jmap("[[\"x:Account/query\",{\"filter\":{\"name\":\"%s\"}},\"0\"]]".formatted(name))
			.at("/0/1/ids");
		if (ids.isEmpty()) {
			return ids.path(0);
		}
		return jmap("[[\"x:Account/get\",{\"ids\":[\"%s\"]},\"0\"]]".formatted(ids.get(0).asString()))
			.at("/0/1/list/0");
	}

	/** Creates the domain, a service account with the Admin role and its API key once, and returns the key. */
	public synchronized String apiKey() {
		if (apiKey == null) {
			String domainId = created(jmap("[[\"x:Domain/set\",{\"create\":{\"d\":{\"name\":\"%s\"}}},\"0\"]]"
				.formatted(domain)), "d");
			String serviceId = created(jmap("""
					[["x:Account/set",{"create":{"s":{"@type":"User","name":"joobjoob-api","domainId":"%s",
					  "roles":{"@type":"Admin"}}}},"0"]]""".formatted(domainId)), "s");
			// The recovery admin can't own an API key, so it creates one for the service account it impersonates.
			apiKey = jmap("""
					[["x:ApiKey/set",{"accountId":"%s","create":{"k":{"description":"joobjoob api",
					  "permissions":{"@type":"Inherit"},"allowedIps":{}}}},"0"]]""".formatted(serviceId))
				.at("/0/1/created/k/secret")
				.asString();
		}
		return apiKey;
	}

	/** Delivers a mail over plain SMTP, the way any sender on the internet would. */
	public void deliver(String to, String from, String messageId, String listId, String subject) {
		deliverRaw(to, from, "From: " + from + "\r\nTo: " + to + "\r\nSubject: " + subject + "\r\nMessage-ID: <"
				+ messageId + ">\r\n" + (listId == null ? "" : "List-Id: " + listId + "\r\n")
				+ "MIME-Version: 1.0\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nHello.\r\n");
	}

	/** Delivers a raw RFC 5322 mail (an .eml) over plain SMTP to {@code to}. */
	public void deliverRaw(String to, String from, String eml) {
		// SMTP DATA needs CRLF lines, and a line starting with "." doubled so it isn't read as the end.
		String data = eml.replace("\r\n", "\n").replace("\n", "\r\n").replace("\r\n.", "\r\n..");
		if (!data.endsWith("\r\n")) {
			data += "\r\n";
		}
		try (Socket socket = new Socket(smtpHost(), smtpPort());
				var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
				Writer out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)) {
			reply(in, "220");
			for (String[] step : new String[][] { { "EHLO test.local", "250" }, { "MAIL FROM:<" + from + ">", "250" },
					{ "RCPT TO:<" + to + ">", "250" }, { "DATA", "354" } }) {
				out.write(step[0] + "\r\n");
				out.flush();
				reply(in, step[1]);
			}
			out.write(data + ".\r\n");
			out.flush();
			reply(in, "250");
			out.write("QUIT\r\n");
			out.flush();
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void reply(BufferedReader in, String code) throws IOException {
		String line;
		do {
			line = in.readLine();
			if (line == null || !line.startsWith(code)) {
				throw new IllegalStateException("SMTP expected " + code + " but got " + line);
			}
		}
		while (line.length() > 3 && line.charAt(3) == '-');
	}

	/** Sets the spam threshold: 100 delivers everything to the Inbox, -100 everything to Junk. */
	public void spamScore(int score) {
		jmap("""
				[["x:SpamSettings/set",{"update":{"singleton":{"scoreSpam":%d}}},"0"],
				 ["x:Action/set",{"create":{"a":{"@type":"ReloadSettings"}}},"1"]]""".formatted(score));
	}

	/** Makes Stalwart call {@code url} for every mail ingested into an Inbox or Junk. */
	public void registerWebhook(String url) {
		created(jmap("""
				[["x:WebHook/set",{"create":{"w":{"url":"%s",
				  "events":{"message-ingest.ham":true,"message-ingest.spam":true},"eventsPolicy":"include",
				  "httpAuth":{"@type":"Unauthenticated"},"httpHeaders":{},"signatureKey":{"@type":"None"}}}},"0"],
				 ["x:Action/set",{"create":{"a":{"@type":"ReloadSettings"}}},"1"]]""".formatted(url)), "w");
	}

	private static String created(JsonNode responses, String key) {
		JsonNode id = responses.at("/0/1/created/" + key + "/id");
		if (id.isMissingNode()) {
			throw new IllegalStateException("Stalwart did not create " + key + ": " + responses);
		}
		return id.asString();
	}

}

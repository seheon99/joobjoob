package kr.seheon.joobjoob;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;

/** Talks to the test Stalwart as its recovery admin, the way an operator would. */
public class StalwartAdmin {

	static final int SMTP_PORT = 25;

	static final int HTTP_PORT = 8080;

	static final String RECOVERY_ADMIN = "admin:test-admin-password";

	private static final int SMTP_READ_TIMEOUT_MILLIS = 60_000;

	private static final String ALIAS = "stalwart";

	private final GenericContainer<?> container;

	private final RestClient client;

	private String apiKey;

	public static StalwartAdmin of(GenericContainer<?> container) {
		return new StalwartAdmin(container);
	}

	StalwartAdmin(GenericContainer<?> container) {
		this.container = container;
		String[] admin = RECOVERY_ADMIN.split(":");
		this.client = RestClient.builder()
			.baseUrl(baseUrl())
			.defaultHeaders(headers -> headers.setBasicAuth(admin[0], admin[1]))
			.build();
	}

	/** A Stalwart pinned to {@link #RECOVERY_ADMIN} the way production is, on its own network. Not started. */
	public static GenericContainer<?> container() {
		return new GenericContainer<>(DockerImageName.parse("stalwartlabs/stalwart:v1.3.2"))
			.withExposedPorts(SMTP_PORT, HTTP_PORT)
			.withEnv("STALWART_RECOVERY_ADMIN", RECOVERY_ADMIN)
			// With a config file present Stalwart skips its setup wizard and starts the mail services.
			.withCopyToContainer(Transferable.of("{\"@type\":\"RocksDb\",\"path\":\"/var/lib/stalwart/\"}"),
					"/etc/stalwart/config.json")
			.withNetwork(Network.newNetwork())
			.withNetworkAliases(ALIAS)
			// Lets a webhook reach the app on the host (host.testcontainers.internal).
			.withAccessToHost(true)
			.waitingFor(Wait.forHttp("/healthz/ready").forPort(HTTP_PORT));
	}

	/** Applies the synthetic plan using the same CLI as the deployment. */
	public void applyPlan() {
		String[] admin = RECOVERY_ADMIN.split(":");
		try (var cli = new GenericContainer<>(DockerImageName.parse("stalwartlabs/cli:1.0.14"))
			.withNetwork(container.getNetwork())
			.withCopyFileToContainer(MountableFile.forClasspathResource("stalwart/plan.ndjson"), "/plan.ndjson")
			.withCommand("apply", "--file", "/plan.ndjson")
			.withEnv("STALWART_URL", "http://" + ALIAS + ":" + HTTP_PORT)
			.withEnv("STALWART_USER", admin[0])
			.withEnv("STALWART_PASSWORD", admin[1])
			.withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(2)))) {
			cli.start();
		}
	}

	/** The API's key, on an account like the one ansible/roles/stalwart/files/accounts.py creates in production. */
	public synchronized String apiKey() {
		if (apiKey == null) {
			String domainId = jmap("""
					[["x:Domain/query", {"filter": {"name": "%s"}}, "0"]]
					""".formatted(StalwartTestConfiguration.DOMAIN)).at("/0/1/ids/0").asString();
			var accountResult = jmap("""
					[["x:Account/set", {"create": {"service": {"@type": "User", "name": "joobjoob-api",
					  "domainId": "%s", "roles": {"@type": "Custom", "roleIds": {}},
					  "permissions": {"@type": "Merge", "disabledPermissions": {}, "enabledPermissions": {
					    "authenticate": true, "impersonate": true, "emailReceive": true,
					    "sysDomainQuery": true, "sysAccountQuery": true, "sysAccountGet": true,
					    "sysAccountCreate": true,
					    "jmapEmailGet": true, "jmapEmailChanges": true, "jmapEmailQuery": true,
					    "jmapEmailUpdate": true, "jmapEmailDestroy": true,
					    "jmapMailboxGet": true, "jmapMailboxCreate": true,
					    "jmapBlobGet": true
					  }}}}}, "0"]]
					""".formatted(domainId));
			var account = accountResult.at("/0/1/created/service/id");
			if (!account.isTextual()) {
				throw new IllegalStateException("Stalwart did not create the test service account: " + accountResult);
			}
			var credential = jmap("""
					[["x:ApiKey/set", {"accountId": "%s", "create": {"service": {"description": "Joobjoob API"}}}, "0"]]
					""".formatted(account.asString())).at("/0/1/created/service/secret");
			if (!credential.isTextual()) {
				throw new IllegalStateException("Stalwart did not create the test API key");
			}
			apiKey = credential.asString();
		}
		return apiKey;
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
			socket.setSoTimeout(SMTP_READ_TIMEOUT_MILLIS);
			String endpoint = smtpHost() + ":" + smtpPort();
			reply(in, "220", "server greeting", endpoint);
			for (String[] step : new String[][] { { "EHLO test.local", "250" }, { "MAIL FROM:<" + from + ">", "250" },
					{ "RCPT TO:<" + to + ">", "250" }, { "DATA", "354" } }) {
				out.write(step[0] + "\r\n");
				out.flush();
				reply(in, step[1], step[0], endpoint);
			}
			out.write(data + ".\r\n");
			out.flush();
			reply(in, "250", "final reply after DATA", endpoint);
			out.write("QUIT\r\n");
			out.flush();
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	static void reply(BufferedReader in, String code, String phase, String endpoint) throws IOException {
		reply(in, code, phase, endpoint, SMTP_READ_TIMEOUT_MILLIS);
	}

	static void reply(BufferedReader in, String code, String phase, String endpoint, int timeoutMillis)
			throws IOException {
		String line;
		long startedAt = System.nanoTime();
		do {
			try {
				line = in.readLine();
			}
			catch (SocketTimeoutException e) {
				throw new IllegalStateException("SMTP timed out waiting for " + phase + " (" + code + ") from "
						+ endpoint + " after " + timeoutMillis + " ms; elapsed phase time="
						+ Duration.ofNanos(System.nanoTime() - startedAt).toMillis() + " ms", e);
			}
			if (line == null || !line.startsWith(code)) {
				throw new IllegalStateException("SMTP expected " + code + " for " + phase + " from " + endpoint
						+ " but got " + line);
			}
		}
		while (line.length() > 3 && line.charAt(3) == '-');
	}

	/** Makes Stalwart call {@code url} for every mail ingested into an Inbox or Junk. */
	public void registerWebhook(String url) {
		JsonNode responses = jmap("""
				[["x:WebHook/set",{"create":{"w":{"url":"%s",
				  "events":{"message-ingest.ham":true,"message-ingest.spam":true},"eventsPolicy":"include",
				  "httpAuth":{"@type":"Unauthenticated"},"httpHeaders":{},"signatureKey":{"@type":"None"}}}},"0"],
				 ["x:Action/set",{"create":{"a":{"@type":"ReloadSettings"}}},"1"]]""".formatted(url));
		if (responses.at("/0/1/created/w/id").isMissingNode()) {
			throw new IllegalStateException("Stalwart did not create the webhook: " + responses);
		}
	}

	/** Sets the spam threshold: 100 delivers everything to the Inbox, -100 everything to Junk. */
	public void spamScore(int score) {
		jmap("""
				[["x:SpamSettings/set",{"update":{"singleton":{"scoreSpam":%d}}},"0"],
				 ["x:Action/set",{"create":{"a":{"@type":"ReloadSettings"}}},"1"]]""".formatted(score));
	}



}

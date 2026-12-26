package kr.seheon.joobjoob.identity;

import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

/** A plain-text SMTP server on localhost that keeps what it is sent; nothing leaves the machine. */
final class FakeSmtpServer {

	record Mail(String recipient, String from, String subject, String body) {
	}

	private final List<Mail> received = new CopyOnWriteArrayList<>();

	private final ServerSocket server;

	private volatile boolean refusing;

	FakeSmtpServer() {
		try {
			server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
		Thread.ofVirtual().start(() -> {
			while (!server.isClosed()) {
				try {
					Socket socket = server.accept();
					Thread.ofVirtual().start(() -> serve(socket));
				}
				catch (IOException e) {
					return;
				}
			}
		});
	}

	int port() {
		return server.getLocalPort();
	}

	/** Every mail received for {@code recipient}, oldest first. */
	List<Mail> to(String recipient) {
		return received.stream().filter(mail -> mail.recipient().equals(recipient)).toList();
	}

	void refuse(boolean refuse) {
		this.refusing = refuse;
	}

	private void serve(Socket socket) {
		try (socket;
				var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
				var out = new PrintWriter(socket.getOutputStream(), false, StandardCharsets.ISO_8859_1)) {
			reply(out, "220 fake");
			String recipient = null;
			for (String line = in.readLine(); line != null; line = in.readLine()) {
				String command = line.toUpperCase();
				if (command.startsWith("RCPT TO:")) {
					recipient = line.substring(line.indexOf('<') + 1, line.indexOf('>'));
					reply(out, refusing ? "550 refused" : "250 ok");
				}
				else if (command.equals("DATA")) {
					reply(out, "354 go on");
					StringBuilder data = new StringBuilder();
					for (String part = in.readLine(); part != null && !part.equals("."); part = in.readLine()) {
						data.append(part.startsWith(".") ? part.substring(1) : part).append("\r\n");
					}
					received.add(parse(recipient, data.toString()));
					reply(out, "250 ok");
				}
				else if (command.equals("QUIT")) {
					reply(out, "221 bye");
					return;
				}
				else {
					reply(out, "250 ok");
				}
			}
		}
		catch (IOException | MessagingException e) {
			// The client went away; a test waiting for the mail fails on its absence.
		}
	}

	private static Mail parse(String recipient, String data) throws MessagingException, IOException {
		MimeMessage message = new MimeMessage(Session.getInstance(new Properties()),
				new ByteArrayInputStream(data.getBytes(StandardCharsets.ISO_8859_1)));
		return new Mail(recipient, ((InternetAddress) message.getFrom()[0]).getAddress(), message.getSubject(),
				(String) message.getContent());
	}

	private static void reply(PrintWriter out, String line) {
		out.print(line + "\r\n");
		out.flush();
	}

}

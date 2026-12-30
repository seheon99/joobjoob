package kr.seheon.joobjoob;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class StalwartAdminTests {

	@Test
	void reportsWhichSmtpReplyTimedOut() throws Exception {
		try (ServerSocket server = new ServerSocket(0); Socket socket = new Socket("localhost", server.getLocalPort());
				Socket peer = server.accept()) {
			socket.setSoTimeout(100);
			var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

			assertThatThrownBy(() -> StalwartAdmin.reply(in, "250", "final reply after DATA", "localhost:"
					+ server.getLocalPort(), 100))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("final reply after DATA")
				.hasMessageContaining("localhost:" + server.getLocalPort())
				.hasMessageContaining("100 ms")
				.hasCauseInstanceOf(java.net.SocketTimeoutException.class);
		}
	}

}

package kr.seheon.joobjoob.identity.internal;

import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** 429 with how long to wait. */
class TooManySignInMails extends ResponseStatusException {

	private final transient Duration wait;

	TooManySignInMails(Duration wait) {
		super(HttpStatus.TOO_MANY_REQUESTS, "로그인 메일을 방금 보냈어요. 잠시 후 다시 시도해 주세요.");
		this.wait = wait;
	}

	@Override
	public HttpHeaders getHeaders() {
		HttpHeaders headers = new HttpHeaders();
		headers.set(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, wait.toSeconds())));
		return headers;
	}

}

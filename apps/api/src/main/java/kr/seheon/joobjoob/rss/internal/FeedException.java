package kr.seheon.joobjoob.rss.internal;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** A feed that can't be subscribed to; the reason is safe to show the user. */
class FeedException extends ResponseStatusException {

	static FeedException invalidUrl() {
		return new FeedException(HttpStatus.BAD_REQUEST, "올바른 HTTP 또는 HTTPS 피드 주소를 입력해 주세요.");
	}

	static FeedException unreachable() {
		return new FeedException(HttpStatus.BAD_GATEWAY, "피드를 가져오지 못했습니다.");
	}

	static FeedException invalidFeed() {
		return new FeedException(HttpStatus.BAD_GATEWAY, "올바른 RSS 또는 Atom 피드가 아닙니다.");
	}

	private FeedException(HttpStatus status, String reason) {
		super(status, reason);
	}

}

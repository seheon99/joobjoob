package kr.seheon.joobjoob.identity.internal;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Sign in with Apple server-to-server notifications, registered on the Services ID; called by Apple, so no token. */
@RestController
class AppleNotificationController {

	private final AppleNotifications notifications;

	AppleNotificationController(AppleNotifications notifications) {
		this.notifications = notifications;
	}

	@PostMapping("/v1/notifications/apple")
	void receive(@RequestBody Notification notification) {
		try {
			notifications.handle(notification.payload() == null ? "" : notification.payload());
		}
		catch (JwtException e) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid notification", e);
		}
	}

	record Notification(String payload) {
	}

}

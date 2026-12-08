package kr.seheon.joobjoob.newsletter.internal;

import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.seheon.joobjoob.identity.Users;
import kr.seheon.joobjoob.mail.Addresses;
import kr.seheon.joobjoob.newsletter.NewsletterSource;
import kr.seheon.joobjoob.newsletter.Newsletters;
import kr.seheon.joobjoob.newsletter.internal.Subscriptions.State;
import kr.seheon.joobjoob.newsletter.internal.Subscriptions.Subscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class NewsletterController {

	private static final Logger log = LoggerFactory.getLogger(NewsletterController.class);

	/**
	 * A catalog newsletter with the caller's subscription state (null when never subscribed). {@code signup} holds
	 * the details for signing up by hand while the subscription needs action.
	 */
	record Entry(String id, String name, String description, URI signupUrl, State state, String lastError,
			Signup signup) {
	}

	record Signup(URI url, String address, String displayName) {
	}

	record SubscribeRequest(String newsletterId) {
	}

	private final Newsletters newsletters;

	private final Subscriptions subscriptions;

	private final Addresses addresses;

	private final Users users;

	NewsletterController(Newsletters newsletters, Subscriptions subscriptions, Addresses addresses, Users users) {
		this.newsletters = newsletters;
		this.subscriptions = subscriptions;
		this.addresses = addresses;
		this.users = users;
	}

	@GetMapping("/v1/newsletters")
	Map<String, List<Entry>> catalog(@AuthenticationPrincipal UUID user) {
		Map<String, Subscription> subscribed = subscriptions.of(user);
		var address = addresses.of(user).orElse(null);
		return Map.of("newsletters", newsletters.all()
			.stream()
			.sorted(Comparator.comparing(NewsletterSource::name))
			.map(source -> entry(source, subscribed.get(source.id()), address))
			.toList());
	}

	/** Subscribes, or retries a subscription that isn't active: the newsletter's signup runs again. */
	@PostMapping("/v1/newsletter-subscriptions")
	Entry subscribe(@AuthenticationPrincipal UUID user, @RequestBody SubscribeRequest request) {
		if (!users.isAccountUser(user)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "뉴스레터를 구독하려면 계정을 연결해 주세요.");
		}
		var address = addresses.of(user)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "먼저 받을 주소를 만들어 주세요."));
		NewsletterSource source = newsletters.byId(request.newsletterId())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "카탈로그에 없는 뉴스레터예요."));
		Subscription current = subscriptions.of(user).get(source.id());
		if (current == null || current.state() != State.ACTIVE) {
			subscriptions.request(user, source.id());
			try {
				NewsletterSource.Signup signup = source.subscribe(address.address(), address.displayName());
				subscriptions.signedUp(user, source.id(),
						signup == NewsletterSource.Signup.SUBMITTED ? State.CONFIRMING : State.NEEDS_ACTION, null);
			}
			catch (RuntimeException e) {
				log.warn("event=newsletter_signup_failed newsletter={} user={}", source.id(), user, e);
				subscriptions.signedUp(user, source.id(), State.NEEDS_ACTION, "Automatic signup failed");
			}
		}
		return entry(source, subscriptions.of(user).get(source.id()), address);
	}

	private static Entry entry(NewsletterSource source, Subscription subscription, Addresses.Address address) {
		State state = subscription == null ? null : subscription.state();
		Signup signup = state == State.NEEDS_ACTION && address != null
				? new Signup(source.signupUrl(), address.address(), address.displayName()) : null;
		return new Entry(source.id(), source.name(), source.description(), source.signupUrl(), state,
				subscription == null ? null : subscription.lastError(), signup);
	}

}

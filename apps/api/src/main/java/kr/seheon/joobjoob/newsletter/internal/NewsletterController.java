package kr.seheon.joobjoob.newsletter.internal;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.seheon.joobjoob.ErrorResponses;
import kr.seheon.joobjoob.SourceImages;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class NewsletterController {

	private static final Logger log = LoggerFactory.getLogger(NewsletterController.class);

	/**
	 * A catalog newsletter with the caller's subscription state (null when never subscribed). {@code signup} holds
	 * the details for signing up by hand while the subscription needs action. {@code imageUrl} is a path on this API,
	 * absent when no image is stored for the source.
	 */
	@Schema(requiredProperties = { "id", "name", "description", "signupUrl" })
	record Entry(String id, String name, String description, URI signupUrl, String imageUrl, State state,
			String lastError, Signup signup) {
	}

	@Schema(requiredProperties = { "url", "address" })
	record Signup(URI url, String address, String displayName) {
	}

	record SubscribeRequest(String newsletterId) {
	}

	/** An item of the subscription list; its {@code kind} property tells the web which entry it is. */
	@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
	sealed interface SubscriptionListEntry permits NewsletterSubscriptionEntry, NewsletterRequestEntry {
	}

	/** A newsletter subscription; {@code actions} are what the user can do with it now. */
	@JsonTypeName("NEWSLETTER")
	@Schema(requiredProperties = { "newsletterId", "name", "state", "actions" })
	record NewsletterSubscriptionEntry(String newsletterId, String name, State state, String lastError,
			Instant latestLetterAt, String unsubscribeUrl, List<Action> actions, Signup signup)
			implements SubscriptionListEntry {
	}

	/**
	 * A newsletter request. {@code newsletterId} and {@code name} point at the catalog entry once ADDED;
	 * {@code reason} is the operator's optional note on DECLINED.
	 */
	@JsonTypeName("REQUEST")
	@Schema(requiredProperties = { "id", "nameOrUrl", "status" })
	record NewsletterRequestEntry(UUID id, String nameOrUrl, Requests.Status status, String newsletterId, String name,
			String reason) implements SubscriptionListEntry {
	}

	record NewRequest(String nameOrUrl) {
	}

	enum Action {

		RETRY, UNSUBSCRIBE

	}

	private final Newsletters newsletters;

	private final Subscriptions subscriptions;

	private final Addresses addresses;

	private final Users users;

	private final Requests requests;

	NewsletterController(Newsletters newsletters, Subscriptions subscriptions, Addresses addresses, Users users,
			Requests requests) {
		this.newsletters = newsletters;
		this.subscriptions = subscriptions;
		this.addresses = addresses;
		this.users = users;
		this.requests = requests;
	}

	@GetMapping("/v1/newsletters")
	NewsletterCatalog catalog(@AuthenticationPrincipal UUID user) {
		Map<String, Subscription> subscribed = subscriptions.of(user);
		var address = addresses.of(user).orElse(null);
		return new NewsletterCatalog(newsletters.all()
			.stream()
			.sorted(Comparator.comparing(NewsletterSource::name))
			.map(source -> entry(source, subscribed.get(source.id()), address))
			.toList());
	}

	/** Subscribes, or retries a subscription that isn't active: the newsletter's signup runs again. */
	@ErrorResponses({ HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND, HttpStatus.CONFLICT })
	@PostMapping("/v1/newsletter-subscriptions")
	Entry subscribe(@AuthenticationPrincipal UUID user, @RequestBody SubscribeRequest request) {
		users.requireAccountUser(user, "뉴스레터를 구독하려면 계정을 연결해 주세요.");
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
				// No user id: logs outlive a withdrawal (docs/adr/0003-withdrawal.md).
				log.warn("event=newsletter_signup_failed newsletter={}", source.id(), e);
				subscriptions.signedUp(user, source.id(), State.NEEDS_ACTION, "Automatic signup failed");
			}
		}
		return entry(source, subscriptions.of(user).get(source.id()), address);
	}

	/** The subscription list. */
	@GetMapping("/v1/subscriptions")
	SubscriptionList subscriptions(@AuthenticationPrincipal UUID user) {
		var address = addresses.of(user).orElse(null);
		List<SubscriptionListEntry> entries = new ArrayList<>(subscriptions.of(user)
			.entrySet()
			.stream()
			.flatMap(s -> newsletters.byId(s.getKey())
				.map(source -> subscriptionEntry(source, s.getValue(), address))
				.stream())
			.sorted(Comparator.comparing(NewsletterSubscriptionEntry::name))
			.toList());
		requests.of(user).forEach(r -> entries.add(requestEntry(r)));
		return new SubscriptionList(entries);
	}

	/** Asks the operator for a newsletter that isn't in the catalog, by name or URL. */
	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN })
	@PostMapping("/v1/newsletter-requests")
	@ResponseStatus(HttpStatus.CREATED)
	NewsletterRequestEntry request(@AuthenticationPrincipal UUID user, @RequestBody NewRequest request) {
		users.requireAccountUser(user, "뉴스레터를 요청하려면 계정을 연결해 주세요.");
		String nameOrUrl = request.nameOrUrl() == null ? "" : request.nameOrUrl().strip();
		if (nameOrUrl.isEmpty() || nameOrUrl.length() > 500) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "뉴스레터 이름이나 주소를 500자 이내로 적어 주세요.");
		}
		return requestEntry(requests.create(user, nameOrUrl));
	}

	/** Marks a subscription unsubscribed after the user opened its unsubscribe link. */
	@ErrorResponses({ HttpStatus.NOT_FOUND })
	@PostMapping("/v1/newsletter-subscriptions/{newsletterId}/unsubscribed")
	NewsletterSubscriptionEntry unsubscribed(@AuthenticationPrincipal UUID user, @PathVariable String newsletterId) {
		NewsletterSource source = newsletters.byId(newsletterId).orElse(null);
		if (source == null || !subscriptions.unsubscribed(user, newsletterId)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "구독하지 않은 뉴스레터예요.");
		}
		return subscriptionEntry(source, subscriptions.of(user).get(newsletterId), addresses.of(user).orElse(null));
	}

	private NewsletterRequestEntry requestEntry(Requests.Request r) {
		String name = r.newsletterId() == null ? null
				: newsletters.byId(r.newsletterId()).map(NewsletterSource::name).orElse(null);
		return new NewsletterRequestEntry(r.id(), r.nameOrUrl(), r.status(), r.newsletterId(), name, r.reason());
	}

	private static NewsletterSubscriptionEntry subscriptionEntry(NewsletterSource source, Subscription subscription,
			Addresses.Address address) {
		List<Action> actions = new ArrayList<>();
		if (subscription.state() != State.ACTIVE) {
			actions.add(Action.RETRY);
		}
		if (subscription.unsubscribeUrl() != null && subscription.state() != State.UNSUBSCRIBED) {
			actions.add(Action.UNSUBSCRIBE);
		}
		return new NewsletterSubscriptionEntry(source.id(), source.name(), subscription.state(),
				subscription.lastError(), subscription.latestLetterAt(), subscription.unsubscribeUrl(), actions,
				signup(source, subscription.state(), address));
	}

	private static Entry entry(NewsletterSource source, Subscription subscription, Addresses.Address address) {
		State state = subscription == null ? null : subscription.state();
		return new Entry(source.id(), source.name(), source.description(), source.signupUrl(),
				SourceImages.of(source.signupUrl()), state,
				subscription == null ? null : subscription.lastError(), signup(source, state, address));
	}

	/** The details for signing up by hand, only while the subscription needs action. */
	private static Signup signup(NewsletterSource source, State state, Addresses.Address address) {
		return state == State.NEEDS_ACTION && address != null
				? new Signup(source.signupUrl(), address.address(), address.displayName()) : null;
	}

	@Schema(requiredProperties = { "newsletters" })
	record NewsletterCatalog(List<Entry> newsletters) {
	}

	/** The subscription list: catalog newsletter subscriptions, then newsletter requests. */
	@Schema(requiredProperties = { "subscriptions" })
	record SubscriptionList(List<SubscriptionListEntry> subscriptions) {
	}
}

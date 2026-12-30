package kr.seheon.joobjoob.newsletter;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.seheon.joobjoob.SourceImages;
import kr.seheon.joobjoob.feed.NewsletterImages;
import org.springframework.stereotype.Component;

/** The catalog: every {@link NewsletterSource} bean, keyed by id. */
@Component
public class Newsletters implements NewsletterImages {

	private final Map<String, NewsletterSource> byId;

	Newsletters(List<NewsletterSource> sources) {
		// toMap rejects two beans claiming one id at startup.
		this.byId = sources.stream().collect(Collectors.toMap(NewsletterSource::id, Function.identity()));
	}

	public Collection<NewsletterSource> all() {
		return byId.values();
	}

	public Optional<NewsletterSource> byId(String id) {
		return Optional.ofNullable(byId.get(id));
	}

	@Override
	public String imageUrl(String id) {
		return byId(id).map(source -> SourceImages.of(source.signupUrl())).orElse(null);
	}

	/** The newsletter a mail comes from: by {@code List-Id} first, then by {@code From}. */
	public Optional<NewsletterSource> sender(String listId, String from) {
		if (listId != null) {
			Optional<NewsletterSource> byListId = byId.values()
				.stream()
				.filter(source -> listId.equalsIgnoreCase(source.listId()))
				.findFirst();
			if (byListId.isPresent()) {
				return byListId;
			}
		}
		String sender = from == null ? "" : from.toLowerCase(Locale.ROOT);
		return byId.values().stream().filter(source -> source.senders().contains(sender)).findFirst();
	}

}

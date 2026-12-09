package kr.seheon.joobjoob.newsletter;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.seheon.joobjoob.feed.LetterArticle;
import kr.seheon.joobjoob.rss.PublicWeb;
import org.jsoup.Jsoup;

/**
 * A test-only catalog newsletter whose signup and confirm endpoints live on the stub HTTP server at
 * {@code newsletter.test}. Registered with {@code @Bean} by the tests that need it, never component-scanned.
 */
class StubNewsletter implements NewsletterSource {

	/** {@code localhost} is allow-listed only to prove the public-address check still refuses it. */
	static final Set<String> CONFIRM_HOSTS = Set.of("newsletter.test", "localhost");

	private final String id;

	private final boolean captcha;

	private final PublicWeb web;

	StubNewsletter(String id, boolean captcha, PublicWeb web) {
		this.id = id;
		this.captcha = captcha;
		this.web = web;
	}

	@Override
	public String id() {
		return id;
	}

	@Override
	public String name() {
		return "Stub " + id;
	}

	@Override
	public String description() {
		return "A newsletter served by the stub HTTP server.";
	}

	@Override
	public URI signupUrl() {
		return URI.create("http://newsletter.test/signup/" + id);
	}

	@Override
	public String listId() {
		return id + ".newsletter.test";
	}

	@Override
	public Set<String> senders() {
		return Set.of(id + "@newsletter.test");
	}

	@Override
	public String parserVersion() {
		return id + "/1";
	}

	@Override
	public Interval interval() {
		return Interval.WEEKLY;
	}

	@Override
	public Signup subscribe(String address, String displayName) {
		if (captcha) {
			return Signup.MANUAL;
		}
		Map<String, String> form = new LinkedHashMap<>();
		form.put("email", address);
		if (displayName != null) {
			form.put("name", displayName);
		}
		int status = web.postForm(signupUrl().toString(), form);
		if (status / 100 != 2) {
			throw new IllegalStateException("Signup answered " + status);
		}
		return Signup.SUBMITTED;
	}

	@Override
	public boolean isConfirmation(MailContent mail) {
		return mail.subject() != null && mail.subject().startsWith("Confirm");
	}

	@Override
	public boolean confirm(MailContent mail) {
		var link = Jsoup.parse(mail.html()).selectFirst("a[href]:containsOwn(Confirm)");
		return link != null && web.get(link.attr("href"), CONFIRM_HOSTS) / 100 == 2;
	}

	@Override
	public boolean isNotALetter(MailContent mail) {
		return isConfirmation(mail);
	}

	@Override
	public List<LetterArticle> parse(MailContent letter) {
		return Jsoup.parse(letter.html())
			.select("a[href]")
			.stream()
			.map(a -> new LetterArticle(a.text(), null, a.attr("href"), false))
			.toList();
	}

}

package kr.seheon.joobjoob.newsletter.catalog;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import kr.seheon.joobjoob.feed.LetterArticle;
import kr.seheon.joobjoob.newsletter.MailContent;
import kr.seheon.joobjoob.newsletter.NewsletterSource;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/**
 * GeekNews Weekly (news.hada.io), a weekly digest with an ordered list of topics and their summaries.
 */
@Component
class GeekNewsWeekly implements NewsletterSource {

	private static final String PARSER_VERSION = "geeknews-weekly/2";

	private static final Pattern AD_MARK = Pattern.compile("^(스폰서|광고|AD|Sponsor(?:ed)?)$", Pattern.CASE_INSENSITIVE);

	private static final Pattern SERVICE_SUBJECT = Pattern.compile("구독 ?확인|구독을 환영|구독 해지|confirm",
			Pattern.CASE_INSENSITIVE);

	@Override
	public String id() {
		return "geeknews-weekly";
	}

	@Override
	public String name() {
		return "GeekNews Weekly";
	}

	@Override
	public String description() {
		return "긱뉴스에서 한 주 동안 많은 관심을 받은 개발·기술 소식을 모아 매주 보내 드립니다.";
	}

	@Override
	public URI signupUrl() {
		return URI.create("https://news.hada.io/weekly");
	}

	@Override
	public String listId() {
		return "weekly.news.hada.io";
	}

	@Override
	public Set<String> senders() {
		return Set.of("news@hada.io", "weekly@hada.io");
	}

	@Override
	public String parserVersion() {
		return PARSER_VERSION;
	}

	@Override
	public Interval interval() {
		return Interval.WEEKLY;
	}

	// shortcut: signup form and confirm link aren't captured from the real site yet, so this stays a manual signup
	// and its confirmation waits in the mail list; implement both (confirm via PublicWeb with an allow-list) once known.
	@Override
	public Signup subscribe(String address, String displayName) {
		return Signup.MANUAL;
	}

	@Override
	public boolean isConfirmation(MailContent mail) {
		return mail.subject() != null && mail.subject().contains("구독 확인");
	}

	@Override
	public boolean confirm(MailContent mail) {
		return false;
	}

	@Override
	public boolean isNotALetter(MailContent mail) {
		return mail.subject() != null && SERVICE_SUBJECT.matcher(mail.subject()).find();
	}

	@Override
	public List<LetterArticle> parse(MailContent letter) {
		if (letter.html() == null) {
			return List.of();
		}
		Element html = Jsoup.parse(letter.html());
		Element topics = html.selectFirst("ol.topics");
		if (topics != null) {
			return topics.select("> li.topic-item > a.topiclink[href]")
				.stream()
				.filter(link -> !link.attr("href").isBlank() && !link.text().isBlank())
				.map(link -> {
					Element topic = link.parent();
					Element summary = topic.selectFirst("> .content");
					boolean ad = topic.select("> .topic-meta span")
						.stream()
						.anyMatch(label -> AD_MARK.matcher(label.text()).matches());
					return new LetterArticle(link.text(), summary == null ? null : summary.text(), link.attr("href"),
							ad);
				})
				.toList();
		}

		List<LetterArticle> articles = new ArrayList<>();
		for (Element link : html.select("h3 > a[href]")) {
			Element block = link.parent().parent();
			Element summary = block.selectFirst("p");
			boolean ad = block.children().stream().anyMatch(child -> AD_MARK.matcher(child.text().strip()).matches());
			articles.add(new LetterArticle(link.text().strip(), summary == null ? null : summary.text().strip(),
					link.attr("href"), ad));
		}
		return articles;
	}

}

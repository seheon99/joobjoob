package kr.seheon.joobjoob.rss.internal;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import kr.seheon.joobjoob.feed.NewArticle;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Reads RSS 2.0, RSS 1.0 and Atom. DTDs are refused, so no entity can be expanded. */
final class FeedParser {

	record ParsedFeed(String title, String siteUrl, List<NewArticle> articles) {
	}

	private static final int MAX_ARTICLES = 100;

	private static final Pattern TAG = Pattern.compile("<[^>]*>");

	private static final Pattern SPACE = Pattern.compile("\\s+");

	private FeedParser() {
	}

	// shortcut: the encoding comes from the BOM or XML declaration only, not the HTTP charset the web honours; pass it in if feeds mis-decode.
	static ParsedFeed parse(byte[] body, String baseUrl) {
		Element root;
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);
			root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(body)).getDocumentElement();
		}
		catch (Exception e) {
			throw FeedException.invalidFeed();
		}
		String kind = root.getLocalName();
		boolean atom = "feed".equals(kind);
		Element channel = atom ? root : child(root, "channel");
		if (!List.of("rss", "RDF", "feed").contains(kind) || channel == null) {
			throw FeedException.invalidFeed();
		}
		String title = text(child(channel, "title"));
		if (title.isEmpty()) {
			title = URI.create(baseUrl).getHost();
		}

		NodeList items = root.getElementsByTagNameNS("*", atom ? "entry" : "item");
		List<NewArticle> articles = new ArrayList<>();
		Set<String> keys = new HashSet<>();
		for (int i = 0; i < items.getLength() && articles.size() < MAX_ARTICLES; i++) {
			Element item = (Element) items.item(i);
			String url = resolve(baseUrl, link(item));
			if (url == null) {
				continue;
			}
			String id = raw(child(item, atom ? "id" : "guid"));
			String key = id.isEmpty() ? url : id;
			if (!keys.add(key)) {
				continue;
			}
			String itemTitle = text(child(item, "title"));
			String summary = text(first(item, "summary", "description", "content", "encoded"));
			articles.add(new NewArticle(key, itemTitle.isEmpty() ? "제목 없음" : itemTitle,
					summary.isEmpty() ? null : summary, url, date(first(item, "published", "pubDate", "date", "updated"))));
		}
		return new ParsedFeed(title, resolve(baseUrl, link(channel)), articles);
	}

	private static String link(Element element) {
		for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof Element link && "link".equals(link.getLocalName())) {
				String rel = link.getAttribute("rel");
				if (link.hasAttribute("href") && (rel.isEmpty() || rel.equals("alternate"))) {
					return link.getAttribute("href");
				}
				if (!link.hasAttribute("href") && !raw(link).isEmpty()) {
					return raw(link);
				}
			}
		}
		return null;
	}

	private static String resolve(String base, String link) {
		if (link == null) {
			return null;
		}
		try {
			URI url = URI.create(base).resolve(link.strip());
			String scheme = url.getScheme();
			boolean web = "http".equals(scheme) || "https".equals(scheme);
			return web && url.getRawUserInfo() == null && url.getHost() != null ? url.toString() : null;
		}
		catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static Instant date(Element element) {
		String value = raw(element);
		try {
			return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
		}
		catch (RuntimeException notRfc1123) {
			try {
				return OffsetDateTime.parse(value).toInstant();
			}
			catch (RuntimeException notIso) {
				return null;
			}
		}
	}

	private static Element first(Element parent, String... names) {
		for (String name : names) {
			Element found = child(parent, name);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static Element child(Element parent, String localName) {
		for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof Element element && localName.equals(element.getLocalName())) {
				return element;
			}
		}
		return null;
	}

	private static String raw(Element element) {
		return element == null ? "" : element.getTextContent().strip();
	}

	// shortcut: tag stripping plus the common entities, not a real HTML parser; use jsoup if summaries come out garbled.
	private static String text(Element element) {
		String html = TAG.matcher(raw(element)).replaceAll(" ")
			.replace("&nbsp;", " ")
			.replace("&lt;", "<")
			.replace("&gt;", ">")
			.replace("&quot;", "\"")
			.replace("&#39;", "'")
			.replace("&amp;", "&");
		return SPACE.matcher(html).replaceAll(" ").strip();
	}

}

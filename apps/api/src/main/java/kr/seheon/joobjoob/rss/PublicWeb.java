package kr.seheon.joobjoob.rss;

import java.util.Map;
import java.util.Set;

/**
 * HTTP requests to the public internet only: every URL, every resolved address and every redirect hop must pass the
 * same public-address check RSS feeds go through.
 */
public interface PublicWeb {

	/**
	 * GETs {@code url}, following at most three redirects, and only while every URL's host is in
	 * {@code allowedHosts}. Returns the final status.
	 * @throws Refused when a URL is not public, its host isn't allowed, or the server can't be reached
	 */
	int get(String url, Set<String> allowedHosts);

	/**
	 * POSTs {@code form} URL-encoded to {@code url} without following redirects. Returns the status.
	 * @throws Refused when the URL is not public or the server can't be reached
	 */
	int postForm(String url, Map<String, String> form);

	class Refused extends RuntimeException {

		public Refused(String message) {
			super(message);
		}

	}

}

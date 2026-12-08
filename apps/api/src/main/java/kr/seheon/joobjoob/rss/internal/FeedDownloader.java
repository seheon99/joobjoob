package kr.seheon.joobjoob.rss.internal;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.concurrent.TimeUnit;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.Header;
import org.springframework.stereotype.Component;

/** Downloads a feed, following at most three redirects and re-checking every URL and address on the way. */
@Component
class FeedDownloader {

	static final int MAX_BYTES = 2 * 1024 * 1024;

	record Download(String url, byte[] body, String etag, String lastModified) {
	}

	private record Response(int status, String location, Download download) {
	}

	private final CloseableHttpClient client;

	FeedDownloader(DnsResolver dnsResolver) {
		// shortcut: per-step 10 s timeouts, not one overall deadline; add one if slow feeds tie up requests.
		this.client = HttpClients.custom()
			.setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
				.setDnsResolver(dnsResolver)
				.setDefaultConnectionConfig(ConnectionConfig.custom()
					.setConnectTimeout(10, TimeUnit.SECONDS)
					.setSocketTimeout(10, TimeUnit.SECONDS)
					.build())
				.build())
			.setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(10, TimeUnit.SECONDS).build())
			.disableRedirectHandling()
			.disableCookieManagement()
			.disableAutomaticRetries()
			.build();
	}

	Download download(String input) {
		String url = FeedUrls.normalize(input);
		for (int redirects = 0;; redirects++) {
			Response response = fetch(url);
			if (response.download() != null) {
				return response.download();
			}
			if (redirects >= 3 || response.location() == null) {
				throw FeedException.unreachable();
			}
			try {
				url = FeedUrls.normalize(URI.create(url).resolve(response.location()).toString());
			}
			catch (IllegalArgumentException e) {
				throw FeedException.invalidUrl();
			}
		}
	}

	private Response fetch(String url) {
		HttpGet get = new HttpGet(url);
		get.addHeader("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*");
		try {
			return client.execute(get, response -> {
				int status = response.getCode();
				if (status >= 300 && status < 400) {
					Header location = response.getFirstHeader("Location");
					return new Response(status, location == null ? null : location.getValue(), null);
				}
				if (status < 200 || status >= 300 || response.getEntity() == null) {
					throw FeedException.unreachable();
				}
				try (InputStream in = response.getEntity().getContent()) {
					byte[] body = in.readNBytes(MAX_BYTES + 1);
					if (body.length > MAX_BYTES) {
						throw FeedException.unreachable();
					}
					return new Response(status, null, new Download(url, body, value(response.getFirstHeader("ETag")),
							value(response.getFirstHeader("Last-Modified"))));
				}
			});
		}
		catch (PublicDnsResolver.NonPublicAddressException e) {
			throw FeedException.invalidUrl();
		}
		catch (IOException e) {
			throw FeedException.unreachable();
		}
	}

	private static String value(Header header) {
		return header == null ? null : header.getValue();
	}

}

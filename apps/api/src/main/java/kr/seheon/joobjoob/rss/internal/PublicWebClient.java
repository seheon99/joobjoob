package kr.seheon.joobjoob.rss.internal;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import kr.seheon.joobjoob.rss.PublicWeb;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.entity.UrlEncodedFormEntity;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.springframework.stereotype.Component;

@Component
class PublicWebClient implements PublicWeb {

	private final CloseableHttpClient client;

	PublicWebClient(DnsResolver dnsResolver) {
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

	@Override
	public int get(String url, Set<String> allowedHosts) {
		String current = allowed(url, allowedHosts);
		for (int redirects = 0;; redirects++) {
			Response response = execute(new HttpGet(current));
			if (response.status() < 300 || response.status() >= 400 || response.location() == null) {
				return response.status();
			}
			if (redirects >= 3) {
				throw new Refused("Too many redirects from " + url);
			}
			try {
				current = allowed(URI.create(current).resolve(response.location()).toString(), allowedHosts);
			}
			catch (IllegalArgumentException e) {
				throw new Refused("Bad redirect from " + current);
			}
		}
	}

	@Override
	public int postForm(String url, Map<String, String> form) {
		HttpPost post = new HttpPost(normalize(url));
		post.setEntity(new UrlEncodedFormEntity(
				form.entrySet().stream().map(e -> new BasicNameValuePair(e.getKey(), e.getValue())).toList(),
				StandardCharsets.UTF_8));
		return execute(post).status();
	}

	private static String allowed(String url, Set<String> allowedHosts) {
		String normalized = normalize(url);
		if (!allowedHosts.contains(URI.create(normalized).getHost())) {
			throw new Refused("Host not allowed: " + url);
		}
		return normalized;
	}

	private static String normalize(String url) {
		try {
			return FeedUrls.normalize(url);
		}
		catch (FeedException | IllegalArgumentException e) {
			throw new Refused("Not a public http(s) URL: " + url);
		}
	}

	private Response execute(HttpUriRequestBase request) {
		try {
			return client.execute(request, response -> {
				Header location = response.getFirstHeader("Location");
				return new Response(response.getCode(), location == null ? null : location.getValue());
			});
		}
		catch (IOException e) {
			throw new Refused("Couldn't reach " + request.getRequestUri() + ": " + e.getMessage());
		}
	}

	private record Response(int status, String location) {
	}

}

package kr.seheon.joobjoob.rss.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FeedUrlsTests {

	@ParameterizedTest
	@ValueSource(strings = { "0.1.2.3", "10.1.2.3", "100.64.0.1", "127.0.0.1", "169.254.169.254", "172.16.0.1",
			"192.168.1.1", "192.0.2.1", "198.18.0.1", "224.0.0.1", "240.0.0.1", "255.255.255.255", "::", "::1", "::2",
			"::a00:1", "::ffff:127.0.0.1", "fe80::1", "fc00::1", "fd12::1", "fec0::1", "ff02::1",
			"64:ff9b::808:808", "2001:db8::1", "2002:a00:1::", "2001::1", "100::1" })
	void nonPublicAddressesAreRejected(String address) {
		assertThat(FeedUrls.isPublic(InetAddress.ofLiteral(address))).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "8.8.8.8", "1.1.1.1", "2606:4700:4700::1111", "2404:6800:4004:80a::200e" })
	void publicAddressesAreAccepted(String address) {
		assertThat(FeedUrls.isPublic(InetAddress.ofLiteral(address))).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://user:pass@example.com/", "http://example.com:8080/", "http://localhost/",
			"http://feed.localhost/", "http://127.0.0.1/", "http://10.1.2.3/", "http://[::1]/",
			"http://[::ffff:127.0.0.1]/", "http://[fe80::1]/", "http://[::2]/", "file:///etc/passwd", "ftp://example.com/",
			"not a url" })
	void unsafeUrlsAreRejected(String url) {
		assertThatThrownBy(() -> FeedUrls.normalize(url)).isInstanceOf(FeedException.class);
	}

	@Test
	void overlongUrlsAreRejected() {
		assertThatThrownBy(() -> FeedUrls.normalize("https://example.com/" + "a".repeat(2048)))
			.isInstanceOf(FeedException.class);
	}

	@Test
	void normalizingDropsTheFragmentAndADefaultPort() {
		assertThat(FeedUrls.normalize("https://example.com:443/feed?x=1#top")).isEqualTo("https://example.com/feed?x=1");
		assertThat(FeedUrls.normalize("http://8.8.8.8/rss")).isEqualTo("http://8.8.8.8/rss");
	}

}

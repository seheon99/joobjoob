package kr.seheon.joobjoob.rss.internal;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import org.apache.hc.client5.http.DnsResolver;

/**
 * Resolves a host only when every address it resolves to is public. The HTTP client connects to exactly these
 * addresses, so a DNS answer can't change between the check and the connection.
 */
class PublicDnsResolver implements DnsResolver {

	interface Lookup {

		InetAddress[] lookup(String host) throws UnknownHostException;

	}

	static class NonPublicAddressException extends UnknownHostException {

		NonPublicAddressException(String host) {
			super(host + " does not resolve to public addresses only");
		}

	}

	private final Lookup lookup;

	PublicDnsResolver(Lookup lookup) {
		this.lookup = lookup;
	}

	@Override
	public InetAddress[] resolve(String host) throws UnknownHostException {
		String bare = host.startsWith("[") ? host.substring(1, host.length() - 1) : host;
		InetAddress[] addresses = FeedUrls.isLiteral(bare) ? new InetAddress[] { InetAddress.ofLiteral(bare) }
				: lookup.lookup(bare);
		if (addresses.length == 0 || !Arrays.stream(addresses).allMatch(FeedUrls::isPublic)) {
			throw new NonPublicAddressException(host);
		}
		return addresses;
	}

	@Override
	public String resolveCanonicalHostname(String host) {
		return host;
	}

}

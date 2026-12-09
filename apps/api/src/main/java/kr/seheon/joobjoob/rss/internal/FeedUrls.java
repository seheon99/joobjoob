package kr.seheon.joobjoob.rss.internal;

import java.net.InetAddress;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/** The public-address rule from the web's normalize-feed-url and is-public, applied to every URL the server fetches. */
final class FeedUrls {

	// ipaddr.js special ranges: anything inside one is not "unicast", so not public. ::/96 and ::ffff:0:0/96 are rejected too.
	private static final List<byte[]> NON_PUBLIC = Stream
		.of("0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12",
				"192.0.0.0/24", "192.0.2.0/24", "192.31.196.0/24", "192.52.193.0/24", "192.88.99.0/24",
				"192.168.0.0/16", "192.175.48.0/24", "198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24",
				"224.0.0.0/4", "240.0.0.0/4", "::/96", "::ffff:0:0/96", "::ffff:0:0:0/96", "64:ff9b::/96",
				"64:ff9b:1::/48", "100::/64", "2001::/23", "2001::/32", "2001:2::/48", "2001:3::/32", "2001:4:112::/48",
				"2001:10::/28", "2001:20::/28", "2001:30::/28", "2001:db8::/32", "2002::/16", "2620:4f:8000::/48",
				"3fff::/20", "5f00::/16", "fc00::/7", "fe80::/10", "fec0::/10", "ff00::/8")
		.map(FeedUrls::cidr)
		.toList();

	private FeedUrls() {
	}

	/** Returns the URL without its fragment, or throws if it isn't a plain public http(s) URL. */
	// shortcut: java.net.URI has no host for IDN or underscore hostnames, so those feeds are rejected; convert with IDN.toASCII if users hit it.
	static String normalize(String value) {
		try {
			if (value.length() > 2048) {
				throw FeedException.invalidUrl();
			}
			URI uri = new URI(value);
			String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
			int defaultPort = scheme.equals("https") ? 443 : 80;
			String host = uri.getHost();
			if (!(scheme.equals("http") || scheme.equals("https")) || uri.getRawUserInfo() != null || host == null
					|| (uri.getPort() != -1 && uri.getPort() != defaultPort)) {
				throw FeedException.invalidUrl();
			}
			host = host.toLowerCase();
			String bare = host.startsWith("[") ? host.substring(1, host.length() - 1) : host;
			if (bare.equals("localhost") || bare.endsWith(".localhost") || (isLiteral(bare) && !isPublic(InetAddress.ofLiteral(bare)))) {
				throw FeedException.invalidUrl();
			}
			// Rebuild from raw parts so percent-encoding survives untouched.
			String normalized = scheme + "://" + host + (uri.getRawPath().isEmpty() ? "/" : uri.getRawPath())
					+ (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
			if (normalized.length() > 2048) {
				throw FeedException.invalidUrl();
			}
			return normalized;
		}
		catch (FeedException e) {
			throw e;
		}
		catch (Exception e) {
			throw FeedException.invalidUrl();
		}
	}

	static boolean isPublic(InetAddress address) {
		byte[] bytes = address.getAddress();
		return NON_PUBLIC.stream().noneMatch(range -> matches(range, bytes));
	}

	static boolean isLiteral(String host) {
		return host.contains(":") || host.matches("[0-9.]+");
	}

	// Network bytes followed by one byte holding the prefix length.
	private static byte[] cidr(String value) {
		String[] parts = value.split("/");
		byte[] network = InetAddress.ofLiteral(parts[0]).getAddress();
		byte[] range = Arrays.copyOf(network, network.length + 1);
		range[network.length] = (byte) Integer.parseInt(parts[1]);
		return range;
	}

	private static boolean matches(byte[] range, byte[] address) {
		if (range.length != address.length + 1) {
			return false;
		}
		int bits = range[address.length] & 0xff;
		for (int i = 0; i < bits; i++) {
			int mask = 0x80 >>> (i % 8);
			if ((range[i / 8] & mask) != (address[i / 8] & mask)) {
				return false;
			}
		}
		return true;
	}

}

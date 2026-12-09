package kr.seheon.joobjoob.rss.internal;

import java.net.InetAddress;
import org.apache.hc.client5.http.DnsResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class RssConfiguration {

	@Bean
	DnsResolver feedDnsResolver() {
		return new PublicDnsResolver(InetAddress::getAllByName);
	}

}

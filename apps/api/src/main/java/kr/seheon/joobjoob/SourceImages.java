package kr.seheon.joobjoob;

import java.net.URI;
import java.time.Duration;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The catalog sources' images. Each is a square PNG in {@code resources/source-images} named after the host of the
 * source's address, so adding one means adding a file and redeploying, as adding a newsletter does (ADR 0001).
 */
@Configuration(proxyBeanMethods = false)
public class SourceImages implements WebMvcConfigurer {

	private static final String PATH = "/v1/source-images/";

	private static final String DIRECTORY = "source-images/";

	private static final URI GEEKNEWS_REDIRECT = URI.create("https://feeds.feedburner.com/geeknews-feed");

	private static final URI GEEKNEWS_FEED = URI.create("https://news.hada.io/rss/news");

	/** Where this API serves the image of the source at {@code address}, or null when none is stored. */
	public static String of(URI address) {
		if (address.equals(GEEKNEWS_REDIRECT)) {
			address = GEEKNEWS_FEED;
		}
		String file = address.getHost() + ".png";
		return new ClassPathResource(DIRECTORY + file).exists() ? PATH + file : null;
	}

	@Override
	public void addResourceHandlers(ResourceHandlerRegistry registry) {
		registry.addResourceHandler(PATH + "*.png")
			.addResourceLocations("classpath:/" + DIRECTORY)
			.setCacheControl(CacheControl.maxAge(Duration.ofDays(1)));
	}

}

package kr.seheon.joobjoob;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

/** The catalogs name each source's stored image, and the API serves it. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SourceImageTests {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void aCatalogNewslettersImageIsServedWithoutAToken() {
		String image = image("/v1/newsletters", "newsletters", "id", "geeknews-weekly");

		assertThat(image).isEqualTo("/v1/source-images/news.hada.io.png");
		ResponseEntity<byte[]> served = client().get().uri(image).retrieve().toEntity(byte[].class);
		assertThat(served.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_PNG);
		assertThat(served.getBody()).startsWith(0x89, 'P', 'N', 'G');
		assertThat(served.getHeaders().getCacheControl()).isEqualTo("max-age=86400");
	}

	@Test
	void aCatalogFeedHasTheImageOfItsHost() {
		recommend("https://news.hada.io/rss/news");

		assertThat(image("/v1/rss-catalog", "feeds", "url", "https://news.hada.io/rss/news"))
			.isEqualTo("/v1/source-images/news.hada.io.png");
	}

	@Test
	void aSourceWithoutAStoredImageHasNone() {
		recommend("https://no-image.test/rss");

		assertThat(image("/v1/rss-catalog", "feeds", "url", "https://no-image.test/rss")).isNull();
	}

	private void recommend(String url) {
		jdbc.update("insert into rss_feeds (title, feed_url, recommended) values ('Feed', ?, true)", url);
	}

	private String image(String catalog, String list, String key, String value) {
		String token = client().post().uri("/v1/guest-tokens").retrieve()
			.body(new ParameterizedTypeReference<Map<String, String>>() {}).get("token");
		return (String) client().get().uri(catalog).header("Authorization", "Bearer " + token).retrieve()
			.body(new ParameterizedTypeReference<Map<String, List<Map<String, Object>>>>() {})
			.get(list).stream()
			.filter(source -> value.equals(source.get(key)))
			.findFirst().orElseThrow()
			.get("imageUrl");
	}

	private RestClient client() {
		return RestClient.create("http://localhost:" + port);
	}

}

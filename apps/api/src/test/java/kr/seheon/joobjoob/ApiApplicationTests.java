package kr.seheon.joobjoob;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiApplicationTests {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void healthIsUp() {
		String body = RestClient.create("http://localhost:" + port)
			.get()
			.uri("/actuator/health")
			.retrieve()
			.body(String.class);

		assertThat(body).contains("\"status\":\"UP\"");
	}

	@Test
	void flywayMigrationsApplied() {
		Integer applied = jdbc.queryForObject(
				"select count(*) from flyway_schema_history where success", Integer.class);

		assertThat(applied).isPositive();
	}

	@Test
	void privateContentCanOnlyBeLinkedWithinItsOwner() {
		UUID owner = insertId("insert into users default values");
		UUID other = insertId("insert into users default values");
		UUID feed = insertId("insert into rss_feeds (owner_id, title, feed_url) values (?, 'Feed', 'https://example.org/rss')", owner);
		UUID snapshot = insertId("""
			insert into rss_snapshots (feed_id, captured_at, content_hash, content_size)
			values (?, now(), sha256(''::bytea), 0)
			""", feed);
		UUID article = insertId("""
			insert into articles (owner_id, title, url, url_hash)
			values (?, 'Private', 'https://example.org/article', sha256('article'::bytea))
			""", owner);
		UUID shared = insertId("""
			insert into articles (title, url, url_hash)
			values ('Shared', 'https://example.org/article', sha256('article'::bytea))
			""");

		String subscribe = "insert into rss_subscriptions (user_id, feed_id) values (?, ?)";
		String occurrence = "insert into article_occurrences (article_id, snapshot_id, article_key) values (?, ?, ?)";
		String delivery = """
			insert into user_article_states (user_id, article_id, url_hash, sort_at)
			values (?, ?, sha256('article'::bytea), now())
			""";
		jdbc.update(subscribe, owner, feed);
		jdbc.update(occurrence, article, snapshot, "valid");
		jdbc.update(delivery, owner, article);
		jdbc.update(delivery, other, shared);

		assertThatThrownBy(() -> jdbc.update(subscribe, other, feed))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(occurrence, shared, snapshot, "invalid"))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(delivery, other, article))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("update rss_feeds set owner_id = null where id = ?", feed))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("update articles set owner_id = ? where id = ?", other, article))
			.isInstanceOf(DataIntegrityViolationException.class);

		jdbc.update("delete from users where id = ?", owner);
		assertThat(jdbc.queryForList("select article_id from user_article_states where article_id = ?", UUID.class, article)).isEmpty();
		assertThat(jdbc.queryForList("select article_id from user_article_states where user_id = ?", UUID.class, other))
			.containsExactly(shared);
	}

	@Test
	void newsletterOccurrencesStayPrivateAndSourcesAreCatalogIds() {
		UUID owner = insertId("insert into users (linked_at) values (now())");
		UUID mailbox = insertId("insert into mailboxes (user_id, local_part) values (?, 'test-owner')", owner);
		assertThat(jdbc.queryForObject("select to_regclass('newsletters') is null", Boolean.class)).isTrue();
		jdbc.update("insert into newsletter_subscriptions (user_id, source_id) values (?, 'example-weekly')", owner);
		UUID received = insertId("""
			insert into newsletter_messages (mailbox_id, source_id, message_id, from_address, received_at)
			values (?, 'example-weekly', '<first@example.org>', 'news@example.org', now())
			""", mailbox);
		String article = """
			insert into articles (owner_id, title, url, url_hash)
			values (?, 'Article', 'https://example.org/article', sha256('article'::bytea))
			""";
		UUID sharedArticle = insertId(article, (UUID) null);
		UUID privateArticle = insertId(article, owner);
		String occurrence = "insert into article_occurrences (article_id, message_id, article_key) values (?, ?, 'first')";
		assertThatThrownBy(() -> jdbc.update(occurrence, sharedArticle, received))
			.isInstanceOf(DataIntegrityViolationException.class);
		jdbc.update(occurrence, privateArticle, received);

		assertThat(jdbc.queryForObject("select source_id from newsletter_messages where id = ?", String.class, received))
			.isEqualTo("example-weekly");
	}

	@Test
	void pickedArticlesFollowFeedOrderAndRetainIndependentTimestamps() {
		UUID user = insertId("insert into users default values");
		UUID other = insertId("insert into users default values");
		jdbc.update("insert into user_preferences (user_id) values (?)", user);
		String article = "insert into articles (title, url, url_hash) values ('Article', 'https://example.org/article', sha256('article'::bytea))";
		UUID older = insertId(article);
		UUID newer = insertId(article);
		UUID received = insertId(article);

		jdbc.update("""
			insert into user_article_states (user_id, article_id, url_hash, sort_at, state, read_at)
			values (?, ?, sha256('article'::bytea), '2026-01-01 UTC', 'picked', now()),
			       (?, ?, sha256('article'::bytea), '2026-01-02 UTC', 'picked', null),
			       (?, ?, sha256('article'::bytea), '2026-01-03 UTC', default, null),
			       (?, ?, sha256('article'::bytea), '2026-01-03 UTC', 'picked', null)
			""", user, older, user, newer, user, received, other, received);

		String picked = "select article_id from list_picked_articles(?)";
		assertThat(jdbc.queryForList(picked, UUID.class, user)).containsExactly(newer, older);
		jdbc.update("update user_preferences set feed_order = 'oldest_first' where user_id = ?", user);
		assertThat(jdbc.queryForList(picked, UUID.class, user)).containsExactly(older, newer);
		assertThatThrownBy(() -> jdbc.update("update user_article_states set state = 'archived' where article_id = ?", older))
			.isInstanceOf(DataIntegrityViolationException.class);
		jdbc.update("update user_article_states set state = 'discarded' where article_id = ?", older);
		assertThat(jdbc.queryForList(picked, UUID.class, user)).containsExactly(newer);
		assertThat(jdbc.queryForObject("""
			select read_at is not null and changed_at is not null from user_article_states where article_id = ?
			""", Boolean.class, older)).isTrue();
	}

	private UUID insertId(String sql, Object... args) {
		return jdbc.queryForObject(sql + " returning id", UUID.class, args);
	}

}

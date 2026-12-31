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
		Long owner = insertUser("insert into users default values");
		Long other = insertUser("insert into users default values");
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
		String articleState = """
			insert into user_article_states (user_id, article_id, url_hash, sort_at)
			values (?, ?, sha256('article'::bytea), now())
			""";
		jdbc.update(subscribe, owner, feed);
		jdbc.update(occurrence, article, snapshot, "valid");
		jdbc.update(articleState, owner, article);
		jdbc.update(articleState, other, shared);

		assertThatThrownBy(() -> jdbc.update(subscribe, other, feed))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(occurrence, shared, snapshot, "invalid"))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(articleState, other, article))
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
	void newsletterOccurrencesStayPrivateAndNewslettersAreCatalogIds() {
		Long owner = insertUser("insert into users (linked_at) values (now())");
		UUID address = insertId("insert into personal_addresses (user_id, handle, stalwart_account_id) values (?, ?, 'b')", owner, owner + "+testowners");
		assertThat(jdbc.queryForObject("select to_regclass('newsletters') is null", Boolean.class)).isTrue();
		jdbc.update("insert into newsletter_subscriptions (user_id, newsletter_id) values (?, 'example-weekly')", owner);
		UUID mail = insertId("""
			insert into mails (personal_address_id, newsletter_id, message_id, from_address, received_at)
			values (?, 'example-weekly', '<first@example.org>', 'news@example.org', now())
			""", address);
		String article = """
			insert into articles (owner_id, title, url, url_hash)
			values (?, 'Article', 'https://example.org/article', sha256('article'::bytea))
			""";
		UUID sharedArticle = insertId(article, (UUID) null);
		UUID privateArticle = insertId(article, owner);
		String occurrence = "insert into article_occurrences (article_id, mail_id, article_key) values (?, ?, 'first')";
		assertThatThrownBy(() -> jdbc.update(occurrence, sharedArticle, mail))
			.isInstanceOf(DataIntegrityViolationException.class);
		jdbc.update(occurrence, privateArticle, mail);

		assertThat(jdbc.queryForMap("select newsletter_id, processing_status from mails where id = ?", mail))
			.containsEntry("newsletter_id", "example-weekly")
			.containsEntry("processing_status", "pending");
	}

	@Test
	void pickedListShowsUnreadPicksByMostRecentDecision() {
		Long user = insertUser("insert into users default values");
		Long other = insertUser("insert into users default values");
		jdbc.update("insert into user_preferences (user_id, feed_order) values (?, 'oldest_first')", user);
		String article = "insert into articles (title, url, url_hash) values ('Article', 'https://example.org/article', sha256('article'::bytea))";
		UUID earlier = insertId(article);
		UUID later = insertId(article);
		UUID read = insertId(article);
		UUID receivedForUser = insertId(article);

		// sort_at and changed_at both run opposite to decided_at, so only decided_at can produce the expected order.
		jdbc.update("""
			insert into user_article_states (user_id, article_id, url_hash, sort_at, changed_at, state, decided_at, read_at)
			values (?, ?, sha256('article'::bytea), '2026-01-02 UTC', '2026-02-02 UTC', 'picked', '2026-03-01 UTC', null),
			       (?, ?, sha256('article'::bytea), '2026-01-01 UTC', '2026-02-01 UTC', 'picked', '2026-03-02 UTC', null),
			       (?, ?, sha256('article'::bytea), '2026-01-03 UTC', '2026-02-03 UTC', 'picked', '2026-03-03 UTC', now()),
			       (?, ?, sha256('article'::bytea), '2026-01-03 UTC', default, default, null, null),
			       (?, ?, sha256('article'::bytea), '2026-01-03 UTC', default, 'picked', now(), null)
			""", user, earlier, user, later, user, read, user, receivedForUser, other, receivedForUser);

		String picked = "select article_id from list_picked_articles(?)";
		assertThat(jdbc.queryForList(picked, UUID.class, user)).containsExactly(later, earlier);
		jdbc.update("update user_preferences set feed_order = 'newest_first' where user_id = ?", user);
		assertThat(jdbc.queryForList(picked, UUID.class, user)).containsExactly(later, earlier);
		jdbc.update("update user_article_states set state = 'discarded', decided_at = now() where user_id = ? and article_id = ?", user, later);
		assertThat(jdbc.queryForList(picked, UUID.class, user)).containsExactly(earlier);

		assertThatThrownBy(() -> jdbc.update("update user_article_states set state = 'archived' where article_id = ?", earlier))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("update user_article_states set decided_at = null where article_id = ?", earlier))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"update user_article_states set decided_at = now() where user_id = ? and article_id = ?", user, receivedForUser))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	private UUID insertId(String sql, Object... args) {
		return jdbc.queryForObject(sql + " returning id", UUID.class, args);
	}

	private Long insertUser(String sql) {
		return jdbc.queryForObject(sql + " returning id", Long.class);
	}

}

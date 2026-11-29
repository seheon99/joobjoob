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
		UUID item = insertId("""
			insert into items (owner_id, title, url, url_hash)
			values (?, 'Private', 'https://example.org/item', sha256('item'::bytea))
			""", owner);
		UUID shared = insertId("""
			insert into items (title, url, url_hash)
			values ('Shared', 'https://example.org/item', sha256('item'::bytea))
			""");

		String subscribe = "insert into rss_subscriptions (user_id, feed_id) values (?, ?)";
		String occurrence = "insert into item_occurrences (item_id, snapshot_id, item_key) values (?, ?, ?)";
		String delivery = """
			insert into user_items (user_id, item_id, url_hash, sort_at)
			values (?, ?, sha256('item'::bytea), now())
			""";
		jdbc.update(subscribe, owner, feed);
		jdbc.update(occurrence, item, snapshot, "valid");
		jdbc.update(delivery, owner, item);
		jdbc.update(delivery, other, shared);

		assertThatThrownBy(() -> jdbc.update(subscribe, other, feed))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(occurrence, shared, snapshot, "invalid"))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(delivery, other, item))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("update rss_feeds set owner_id = null where id = ?", feed))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("update items set owner_id = ? where id = ?", other, item))
			.isInstanceOf(DataIntegrityViolationException.class);

		jdbc.update("delete from users where id = ?", owner);
		assertThat(jdbc.queryForList("select item_id from user_items where item_id = ?", UUID.class, item)).isEmpty();
		assertThat(jdbc.queryForList("select item_id from user_items where user_id = ?", UUID.class, other))
			.containsExactly(shared);
	}

	@Test
	void newsletterOccurrencesStayPrivateAndNewsletterDeletionPreservesReceivedMail() {
		UUID owner = insertId("insert into users (linked_at) values (now())");
		UUID mailbox = insertId("insert into mailboxes (user_id, local_part) values (?, 'test-owner')", owner);
		UUID newsletter = insertId("insert into newsletters (title, sender_address) values ('Newsletter', 'news@example.org')");
		String message = """
			insert into newsletter_messages (mailbox_id, newsletter_id, message_id, from_address, received_at)
			values (?, ?, '<first@example.org>', ?, now())
			""";
		assertThatThrownBy(() -> insertId(message, mailbox, newsletter, "wrong@example.org"))
			.isInstanceOf(DataIntegrityViolationException.class);
		UUID received = insertId(message, mailbox, newsletter, "news@example.org");
		String item = """
			insert into items (owner_id, title, url, url_hash)
			values (?, 'Item', 'https://example.org/item', sha256('item'::bytea))
			""";
		UUID sharedItem = insertId(item, (UUID) null);
		UUID privateItem = insertId(item, owner);
		String occurrence = "insert into item_occurrences (item_id, message_id, item_key) values (?, ?, 'first')";
		assertThatThrownBy(() -> jdbc.update(occurrence, sharedItem, received))
			.isInstanceOf(DataIntegrityViolationException.class);
		jdbc.update(occurrence, privateItem, received);

		jdbc.update("delete from newsletters where id = ?", newsletter);
		assertThat(jdbc.queryForObject("""
			select from_address from newsletter_messages where id = ? and newsletter_id is null
			""", String.class, received)).isEqualTo("news@example.org");
	}

	@Test
	void pickedItemsFollowFeedOrderAndRetainIndependentTimestamps() {
		UUID user = insertId("insert into users default values");
		UUID other = insertId("insert into users default values");
		jdbc.update("insert into user_preferences (user_id) values (?)", user);
		String item = "insert into items (title, url, url_hash) values ('Item', 'https://example.org/item', sha256('item'::bytea))";
		UUID older = insertId(item);
		UUID newer = insertId(item);
		UUID received = insertId(item);

		jdbc.update("""
			insert into user_items (user_id, item_id, url_hash, sort_at, triage_state, read_at, archived_at)
			values (?, ?, sha256('item'::bytea), '2026-01-01 UTC', 'picked', now(), now()),
			       (?, ?, sha256('item'::bytea), '2026-01-02 UTC', 'picked', null, null),
			       (?, ?, sha256('item'::bytea), '2026-01-03 UTC', default, null, null),
			       (?, ?, sha256('item'::bytea), '2026-01-03 UTC', 'picked', null, null)
			""", user, older, user, newer, user, received, other, received);

		String picked = "select item_id from list_picked_items(?)";
		assertThat(jdbc.queryForList(picked, UUID.class, user)).containsExactly(newer, older);
		jdbc.update("update user_preferences set feed_order = 'oldest_first' where user_id = ?", user);
		assertThat(jdbc.queryForList(picked, UUID.class, user)).containsExactly(older, newer);
		assertThatThrownBy(() -> jdbc.update("update user_items set triage_state = 'archived' where item_id = ?", older))
			.isInstanceOf(DataIntegrityViolationException.class);
		jdbc.update("update user_items set triage_state = 'discarded' where item_id = ?", older);
		assertThat(jdbc.queryForList(picked, UUID.class, user)).containsExactly(newer);
		assertThat(jdbc.queryForObject("""
			select read_at is not null and archived_at is not null from user_items where item_id = ?
			""", Boolean.class, older)).isTrue();
	}

	private UUID insertId(String sql, Object... args) {
		return jdbc.queryForObject(sql + " returning id", UUID.class, args);
	}

}

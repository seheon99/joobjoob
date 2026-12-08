package kr.seheon.joobjoob;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class MigrationUpgradeTests {

	@Container
	static PostgreSQLContainer postgres = new PostgreSQLContainer(TestcontainersConfiguration.POSTGRES_IMAGE);

	@Test
	void v3KeepsDataFromADatabaseAlreadyAtV2() {
		DriverManagerDataSource dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
		JdbcTemplate jdbc = new JdbcTemplate(dataSource);
		Flyway.configure().dataSource(dataSource).target("2").load().migrate();

		UUID user = jdbc.queryForObject("insert into users default values returning id", UUID.class);
		UUID item = jdbc.queryForObject("""
			insert into items (title, url, url_hash) values ('Item', 'https://example.org/item', sha256('item'::bytea))
			returning id
			""", UUID.class);
		jdbc.update("""
			insert into user_items (user_id, item_id, url_hash, sort_at, triage_state, archived_at)
			values (?, ?, sha256('item'::bytea), now(), 'picked', now())
			""", user, item);
		UUID mailbox = jdbc.queryForObject("insert into mailboxes (user_id, local_part) values (?, 'upgrade') returning id", UUID.class, user);
		UUID newsletter = jdbc.queryForObject(
				"insert into newsletters (title, sender_address) values ('News', 'news@example.org') returning id", UUID.class);
		jdbc.update("""
			insert into newsletter_messages (mailbox_id, newsletter_id, message_id, from_address, received_at)
			values (?, ?, '<m@example.org>', 'news@example.org', now())
			""", mailbox, newsletter);
		jdbc.update("insert into newsletter_subscriptions (user_id, newsletter_id) values (?, ?)", user, newsletter);

		Flyway.configure().dataSource(dataSource).load().migrate();

		assertThat(jdbc.queryForObject("select count(*) from articles where id = ?", Integer.class, item)).isOne();
		assertThat(jdbc.queryForList("select article_id from list_picked_articles(?)", UUID.class, user)).containsExactly(item);
		assertThat(jdbc.queryForObject("select changed_at is not null from user_article_states where article_id = ?", Boolean.class, item)).isTrue();
		assertThat(jdbc.queryForObject("""
			select count(*) from information_schema.columns where table_name = 'user_article_states' and column_name = 'archived_at'
			""", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select source_id from mails where mailbox_id = ?", String.class, mailbox)).isEqualTo(newsletter.toString());
		assertThat(jdbc.queryForObject("select handle from mailboxes where id = ?", String.class, mailbox)).isEqualTo("upgrade");
		assertThat(jdbc.queryForObject("select source_id from newsletter_subscriptions", String.class)).isEqualTo(newsletter.toString());
		assertThat(jdbc.queryForObject("select to_regclass('newsletters') is null", Boolean.class)).isTrue();
	}

}

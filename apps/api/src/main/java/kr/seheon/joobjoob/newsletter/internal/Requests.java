package kr.seheon.joobjoob.newsletter.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Users' requests for newsletters outside the catalog; the operator moves them on with SQL. */
@Component
class Requests {

	enum Status {

		REQUESTED, ADDED, DECLINED

	}

	/** {@code newsletterId} is set once ADDED; {@code reason} only ever on DECLINED. */
	record Request(UUID id, String nameOrUrl, Status status, String newsletterId, String reason) {
	}

	private static final String COLUMNS = "id, name_or_url, status, newsletter_id, reason";

	private final JdbcClient jdbc;

	Requests(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Request create(UUID user, String nameOrUrl) {
		return jdbc.sql("insert into newsletter_requests (user_id, name_or_url) values (?, ?) returning " + COLUMNS)
			.params(user, nameOrUrl)
			.query(Requests::map)
			.single();
	}

	/** The user's requests, oldest first. */
	List<Request> of(UUID user) {
		return jdbc.sql("select " + COLUMNS + " from newsletter_requests where user_id = ? order by requested_at, id")
			.param(user)
			.query(Requests::map)
			.list();
	}

	private static Request map(ResultSet rs, int i) throws SQLException {
		return new Request(rs.getObject("id", UUID.class), rs.getString("name_or_url"),
				Status.valueOf(rs.getString("status").toUpperCase(Locale.ROOT)), rs.getString("newsletter_id"),
				rs.getString("reason"));
	}

}

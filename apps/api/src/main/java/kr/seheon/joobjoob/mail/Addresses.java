package kr.seheon.joobjoob.mail;

import java.util.Optional;
import java.util.UUID;
import kr.seheon.joobjoob.mail.internal.Stalwart;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** What other modules may read about a user's personal address. */
@Component
public class Addresses {

	private final JdbcClient jdbc;

	private final Stalwart stalwart;

	Addresses(JdbcClient jdbc, Stalwart stalwart) {
		this.jdbc = jdbc;
		this.stalwart = stalwart;
	}

	/** The user's issued address and display name (null when cleared), if an address was issued. */
	public Optional<Address> of(UUID user) {
		return jdbc.sql("select handle, display_name from personal_addresses where user_id = ?")
			.param(user)
			.query((rs, i) -> new Address(rs.getString("handle") + "@" + stalwart.domain(), rs.getString("display_name")))
			.optional();
	}

	public record Address(String address, String displayName) {
	}

}

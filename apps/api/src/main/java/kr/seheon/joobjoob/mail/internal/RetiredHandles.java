package kr.seheon.joobjoob.mail.internal;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import kr.seheon.joobjoob.identity.UserWithdrawing;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Handles of withdrawn users. Stalwart keeps the withdrawn user's account until the operator deletes it by hand, and
 * this keeps the handle taken after that, so mail still sent to the old address never reaches a new owner.
 */
@Component
class RetiredHandles {

	private final JdbcClient jdbc;

	RetiredHandles(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@EventListener
	void on(UserWithdrawing event) {
		jdbc.sql("""
				insert into retired_handles (handle) select handle from personal_addresses where user_id = ?
				on conflict do nothing
				""")
			.param(event.user())
			.update();
	}

	Set<String> retired(Collection<String> handles) {
		if (handles.isEmpty()) {
			return Set.of();
		}
		return new HashSet<>(jdbc.sql("select handle from retired_handles where handle = any(?)")
			.param(handles.toArray(String[]::new))
			.query(String.class)
			.list());
	}

}

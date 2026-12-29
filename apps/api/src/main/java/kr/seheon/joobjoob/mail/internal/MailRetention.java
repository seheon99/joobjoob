package kr.seheon.joobjoob.mail.internal;

import static kr.seheon.joobjoob.db.Tables.EVENT_PUBLICATION;
import static kr.seheon.joobjoob.db.Tables.MAILS;
import static kr.seheon.joobjoob.db.Tables.PERSONAL_ADDRESSES;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes mail received more than a year ago, Failed mail included: the Stalwart email (with its blob), the
 * {@code mails} row and the events published for it. Stalwart goes first, so a database failure is retried by the
 * next day's run, and an email already gone counts as deleted.
 */
@Component
class MailRetention {

	private static final Logger log = LoggerFactory.getLogger(MailRetention.class);

	private final DSLContext sql;

	private final Stalwart stalwart;

	private final TransactionTemplate transactions;

	MailRetention(DSLContext sql, Stalwart stalwart, TransactionTemplate transactions) {
		this.sql = sql;
		this.stalwart = stalwart;
		this.transactions = transactions;
	}

	@Scheduled(fixedDelayString = "P1D", initialDelayString = "PT5M")
	void purge() {
		OffsetDateTime cutoff = OffsetDateTime.now(ZoneOffset.UTC).minusYears(1);
		List<Expired> expired = sql.select(MAILS.ID, PERSONAL_ADDRESSES.STALWART_ACCOUNT_ID, MAILS.JMAP_EMAIL_ID)
			.from(MAILS)
			.join(PERSONAL_ADDRESSES).on(PERSONAL_ADDRESSES.ID.eq(MAILS.PERSONAL_ADDRESS_ID))
			.where(MAILS.RECEIVED_AT.lt(cutoff))
			.fetch(row -> new Expired(row.value1(), row.value2(), row.value3()));
		expired.forEach(this::delete);
	}

	private void delete(Expired mail) {
		try {
			if (mail.email() != null) {
				stalwart.destroy(mail.account(), mail.email());
			}
			// The mails row first: a listener finishing the mail's event locks the mails row, then its event row.
			// Taking them in the other order can deadlock against that listener.
			transactions.executeWithoutResult(status -> {
				sql.deleteFrom(MAILS).where(MAILS.ID.eq(mail.id())).execute();
				sql.deleteFrom(EVENT_PUBLICATION)
					.where(EVENT_PUBLICATION.SERIALIZED_EVENT.like("%" + mail.id() + "%"))
					.execute();
			});
		}
		catch (RuntimeException e) {
			log.warn("event=mail_purge_failed mail={}", mail.id(), e);
		}
	}

	private record Expired(UUID id, String account, String email) {
	}

}

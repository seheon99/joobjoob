# Personal address and User ID rollout checklist

This is a blocking manual preflight for #217. The migration deletes all Users and their owned data, changes User IDs to positive `bigint`, and preserves Catalog data. The owner approved a reset in principle; the operations lead must prepare the production deletion inventory and obtain the owner's separate approval before deploying this migration. Do not treat this checklist as evidence that production was checked.

## Before rollout

1. **Record the production deletion inventory.** Run these read-only queries against the production application database and record the results in the release record:

   ```sql
   SELECT COUNT(*) AS users,
          (SELECT COUNT(*) FROM sessions) AS sessions,
          (SELECT COUNT(*) FROM user_identities) AS identities,
          (SELECT COUNT(*) FROM user_preferences) AS preferences,
          (SELECT COUNT(*) FROM rss_subscriptions) AS rss_subscriptions,
          (SELECT COUNT(*) FROM newsletter_subscriptions) AS newsletter_subscriptions,
          (SELECT COUNT(*) FROM newsletter_requests) AS newsletter_requests,
          (SELECT COUNT(*) FROM personal_addresses) AS personal_addresses,
          (SELECT COUNT(*) FROM mails) AS mails,
          (SELECT COUNT(*) FROM articles WHERE owner_id IS NOT NULL) AS private_articles,
          (SELECT COUNT(*) FROM user_article_states) AS article_states;
   ```

   Inventory current Stalwart personal-address accounts separately. The operations lead presents the database counts, affected account list, Catalog preservation counts below, and backup plan to the owner. Stop until the owner approves this exact deletion inventory. Take a database backup before deployment unless the owner declines it. Do not put credentials or mailbox contents in the release record.

2. **Record Catalog preservation counts.** Capture the following before deployment and compare after the migration:

   ```sql
   SELECT COUNT(*) AS recommended_feeds FROM rss_feeds WHERE recommended;
   SELECT COUNT(*) AS official_feeds FROM rss_feeds WHERE owner_id IS NULL;
   SELECT COUNT(*) AS shared_articles FROM articles WHERE owner_id IS NULL;
   ```

   The recommended RSS list is stored only in production. Any count difference blocks rollout completion and must be resolved before opening traffic.

3. **Reconcile Stalwart personal-address accounts.** List the database local parts and compare with the Stalwart account listing:

   ```sql
   SELECT 'current' AS status, handle AS local_part FROM personal_addresses
   UNION ALL
   SELECT 'retired' AS status, handle AS local_part FROM retired_handles
   ORDER BY status, local_part;
   ```

   Account local parts use `<user-id>+<handle>`. Investigate every unexplained Stalwart personal-address account and every mismatch. After the reset, old account names must be deleted by the operator before opening traffic. Retired local parts remain reserved indefinitely.

4. **Prepare receiving mail and compatible clients.** Add and verify DNS receiving records for `users.joobjoob.seheon.kr` before cutover. Coordinate API, web and iOS deployment; sessions end at reset. Verify the new web build replaces an ended session with a Guest User and the updated iOS app discards its old UUID-format credential and local data, then starts as a Guest User. Verify test mail sent to the exact issued plus address reaches its mailbox, while the bare ID and a different Handle are refused. Confirm the deployment's own Stalwart accounts continue working after changing `STALWART_MAIL_DOMAIN`.

   Stalwart's default domain configuration strips plus tags before recipient lookup. The managed `users.joobjoob.seheon.kr` domain must have `subAddressing` set to `Disabled`, so `<user-id>+<handle>` resolves to the exact account provisioned by the API. Review that domain setting as part of the Stalwart reconciliation.

## After migration and restore

- Compare Catalog counts with the recorded preflight values and verify there are no Users or user-owned rows left.
- Verify the ID sequence starts at a positive value and advances for both Guest Users and Account Users. Gaps are expected; IDs are never reused.
- On every database restore, keep the withdrawal-ledger volume. Before traffic resumes, advance `user_id_seq` past the highest User ID ever issued, using the durable operator high-water record (never only the restored database). Then let the API replay the numeric withdrawal ledger, check for errors, and verify withdrawn Users remain absent.
- Continue the Stalwart retired-account sweep in [ADR 0003](adr/0003-withdrawal.md).

## Stop conditions

Do not deploy without the owner's approval of the recorded production deletion inventory, an agreed backup plan, a completed Stalwart account reconciliation, verified receiving DNS, and coordinated API/client rollout. Do not open traffic after migration or restore until Catalog counts match, mail delivery checks pass, the ID sequence cannot reuse an issued ID, and withdrawal replay completes without errors. Record the operator, check time, query results, owner approval, reconciliation, and deployment plan without credentials or mailbox contents.

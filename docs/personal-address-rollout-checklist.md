# Personal address rollout checklist

This is a blocking manual preflight for rollout of numbered Personal addresses (#201). Do not roll out while any gate below is open. This checklist describes checks for the operator; it does not assert that production has been checked.

## Before rollout

1. **Confirm the production database is clear of previously issued addresses.** Run this read-only query against the production application database:

   ```sql
   SELECT COUNT(*) AS issued_address_rows
   FROM personal_addresses;
   ```

   The result must be `0`. If it is greater than `0`, stop the rollout. Do not backfill or delete rows to satisfy this gate; resolve the existing-address rollout plan first.

2. **Reconcile every current and retired full local part against Stalwart.** Run this read-only query:

   ```sql
   SELECT 'current' AS status, handle AS local_part
   FROM personal_addresses
   UNION ALL
   SELECT 'retired' AS status, handle AS local_part
   FROM retired_handles
   ORDER BY status, local_part;
   ```

   Compare the returned full local parts with Stalwart account names using its read-only account listing (admin UI or `x:Account/get`), and investigate every Stalwart personal-address account that does not appear in either database result. Each current local part must map to its intended existing account. A retired local part remains reserved indefinitely, whether or not its corresponding Stalwart account still exists. If that account is present, operator records must establish that the withdrawal was within the 30-day post-withdrawal cleanup window in [ADR 0003](adr/0003-withdrawal.md). An overdue account or an account whose withdrawal age cannot be verified blocks rollout. A retired account may be absent after cleanup. Resolve any mismatch, unexplained account, or retired local part assigned to another user before rollout. Do not include account credentials or mailbox contents in release notes or this checklist.

3. **Coordinate API, web, and iOS deployment.** The API removes the random-options contract; old clients may still call it. Plan a coordinated rollout so clients using the removed contract are not left against the new API. Verify the deployed web and iOS versions request and display/copy the server-issued full address.

## Stop conditions

Do not proceed with rollout if the production `personal_addresses` count is above zero, if the current/retired local-part reconciliation has unresolved discrepancies or unexplained Stalwart personal-address accounts, if a present retired account is overdue or its withdrawal age cannot be verified from operator records, or if API and client deployment coordination is not in place. Record the operator, check time, query result, reconciliation outcome, and deployment plan in the release record without recording credentials or mailbox contents.

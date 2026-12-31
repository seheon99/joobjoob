---
status: accepted
---

# Withdrawal deletes the user outright and keeps only weekly totals, retired handles and a ledger outside the database

> **Implemented for #45 in #87; numeric User IDs and address local parts updated for #217.** `DELETE /v1/me` (Account User or Guest User) and Apple's `account-delete` notice both call `Withdrawals.withdraw` in `apps/api/.../identity/internal`. Apple's notice withdraws only when Apple was the account's last sign-in method; otherwise it removes just the Apple sign-in method (#177).

A withdrawal, or a Guest User's data deletion, is one irreversible transaction. Every table that holds a user's data cascades from `users`, so deleting the user row deletes their identities, sessions, subscriptions, requests, personal address row, mail rows, private feeds and articles, article states and state changes. Event publications whose JSON `user` field exactly matches the numeric User ID are deleted too; substrings and unrelated values are untouched. The one exception is `sign_in_emails`, whose rows outlive the user by about a day. Apart from those, only what `UserWithdrawing` listeners keep outlives the user; they run synchronously before the delete, in the same transaction:

| Kept | Contents | Why | How long |
|---|---|---|---|
| `withdrawn_weekly_consumption` | week (Monday, Asia/Seoul) → summed consumption | Consumption is the North Star input; the per-user rows can't be shown to be anonymous | indefinitely |
| `sign_in_emails` | the address a sign-in mail went to, when, and the hashes of its link and code; who asked is set to NULL | the sending limits count rows, so deleting them would let a withdrawal reset an address's limit | a day: an hourly purge, which also runs before every sign-in mail, deletes rows that old, so at most 25 hours |
| `retired_handles` | the full address local part (the value in `personal_addresses.handle`) only | newsletters keep mailing the address; a new owner must never receive it | indefinitely |
| withdrawal ledger (a file, not in the database) | numeric User ID, day withdrawn | a database restore must not bring the user back | `WITHDRAWAL_LEDGER_RETENTION` (default 90 days) |

Withdrawing a user who is already gone does nothing, so retries, repeated Apple notices and ledger replays are safe.

## Re-identification review

#45 says an id swap, a hash or a deleted mapping does not make data anonymous, and asks for combinations of account, device, session, log, backup, precise time and rare content to be checked.

- **State changes** (`article_state_changes`) carry exact times and article ids. Rare articles (private RSS feeds, letters) plus exact times could single someone out, so they are not kept per user. Only a weekly sum survives, with no user id, article or time finer than the week. Residual risk: in a week when exactly one user withdrew, the change in that week's total is that user's consumption. Without knowing who withdrew, it identifies no one; that is accepted.
- **Retired handles** are identifying: someone who knew the address knows it belonged to a withdrawn user. The stored value is the entire local part (`<user-id>+<handle>`), so the exact former address stays reserved. It is kept under a documented purpose (preventing misdelivery of the user's own mail) and contains nothing else.
- **The ledger** holds random UUIDs that point at nothing in the live database. Joined with a backup they re-identify, which is exactly their purpose. They are deleted once no backup can still hold the user. It is a file on its own volume (`WITHDRAWAL_LEDGER_PATH`), because a ledger inside the database would be rolled back by the very restore it guards against.
- **Shared rows** (catalog newsletters, official RSS feeds and their shared articles) never belonged to the user and stay.

## Outside the database

- **Stalwart.** The withdrawn user's Stalwart account, address and mailbox are managed by the operator by hand (#45). The API stops reading them at once: with the `personal_addresses` row gone, mail sync and webhooks ignore the account, so no new mail or articles are created. The full address local part stays reserved after the operator deletes the account.
- **Logs.** API log lines carry no user id, name or email address. They can carry a Stalwart account id or a newsletter's message id, which point at the mailbox the operator still holds and deletes by hand. `compose.yaml` caps the API container's logs at 5 files of 10 MB, and nothing ships logs elsewhere.
- **Backups.** The ledger entry is forced to disk before the withdrawal commits. On every start, the API withdraws again any user in the ledger who is present, so restoring an older database backup and restarting re-deletes them, including re-aggregating their consumption and re-retiring their handle. Before allowing traffic after a restore, the operator must also advance `user_id_seq` beyond every ID ever issued; ledger replay alone cannot prevent a restored sequence from assigning a withdrawn ID to a new user. If a withdrawal fails after its ledger entry was written, the next start finishes it.
- **Analytics.** There is no analytics store besides the database. Grafana's Joobjoob data source reads the database directly, over `private-observability-net`.
- **Client storage.** The web deletes on the server first, then replaces the stored token with a new guest token. Clearing client storage alone is never treated as deletion.

## Operator procedure

1. **Restoring the database.** Restore only the database volume, never the `joobjoob-withdrawal-ledger` volume. Before opening traffic, advance `user_id_seq` beyond the highest ID ever issued using the durable operator record, then start the API normally: the ledger replay runs at startup. Check the log for errors before opening traffic. Never infer the high-water mark from the restored database alone.
2. **Backup retention.** Set `WITHDRAWAL_LEDGER_RETENTION` (ISO-8601, e.g. `P90D`) to at least the oldest database backup you keep. A backup older than the ledger could bring back a user nobody remembers deleting.
3. **Stalwart mailboxes.** At least every 30 days, list `select handle from retired_handles` and delete every one of those Stalwart accounts that still exists (`x:Account/set` destroy, or the admin UI). Each value is the full address local part (`<user-id>+<handle>`) and stays reserved afterwards.
4. **Logs.** Keep the API's log rotation in place, and don't copy container logs to longer-lived storage.
5. **Access.** The operator alone holds Stalwart's administrator account and its password (`STALWART_PASSWORD`). The API signs in to Stalwart as `joobjoob-api`, with the permissions in `API_ACCESS` in `ansible/roles/stalwart/files/accounts.py`; changing that list takes effect only through a deployment. Review that list and the account's API keys when operators change.
6. **Raw mail.** The API deletes mail received more than a year ago every day, destroying its Stalwart email first. After each deployment, and after any change to Stalwart permissions, check the API log for `event=mail_purge_failed`. A failed run keeps its rows and retries the next day.

## Retention and its legal basis

- **Nothing is kept for a legal obligation.** joobjoob takes no payments, so no e-commerce record-keeping duty applies; no data is separated into a legal-retention store.
- **Stalwart mailboxes** are deleted within 30 days of withdrawal by the operator's sweep above. The window lets the operator handle a withdrawal made by mistake (mail only; the database deletion is final). Its basis has to be stated to users, in the terms of service or privacy policy, before launch.
- **Weekly totals and retired handles** are kept indefinitely, for the reasons in the table above.
- **The ledger** is kept for `WITHDRAWAL_LEDGER_RETENTION`, which covers the backup retention.

## Considered Options

- **Soft delete (a `deleted_at` flag):** rejected. #45 allows soft delete only for internal records that can't identify anyone, and a user row with its data identifies them.
- **Keep per-user state changes under a fresh random id:** rejected. An id swap doesn't make data anonymous; exact times and rare articles still single people out.
- **Free the address local part for re-issue:** rejected. The withdrawn user's newsletters would keep delivering their mail to the next owner.
- **An Apple-specific deletion path:** rejected for withdrawal. Apple's `account-delete` withdraws through `Withdrawals.withdraw`, and only when Apple is the last sign-in method. With another method, it only removes the Apple sign-in method.

## Consequences

- Apple notices must have been issued within the last 7 days; one replayed later is refused.
- Apple's `account-delete` with another sign-in method (email or Google) leaves the account and its data in place; only the Apple sign-in method is removed.
- Sign in with Apple's `consent-revoked` is not a withdrawal: it revokes every session and keeps the account and its Apple link, so signing in with Apple again reaches the same data.
- Everyone's weekly consumption is `Consumption.weekTotal`: the live state changes of that week plus the withdrawn users' weekly total. Per-user CIR history of withdrawn users is gone.

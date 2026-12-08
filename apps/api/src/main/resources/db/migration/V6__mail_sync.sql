-- jmap_email_state is the JMAP Email state the account was last synced to; NULL means the next sync is a full resync.
ALTER TABLE personal_addresses
    ADD COLUMN jmap_email_state text;

-- jmap_email_id and blob_id locate the mail in Stalwart; list_id is the List-Id header's <id> part.
-- in_mail_list marks mail that didn't become articles and is shown in the user's mail list.
ALTER TABLE mails
    ADD COLUMN jmap_email_id text,
    ADD COLUMN blob_id text,
    ADD COLUMN list_id text,
    ADD COLUMN in_mail_list boolean NOT NULL DEFAULT false;

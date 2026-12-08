-- Align table and column names with GLOSSARY.md and drop the newsletter catalog table (ADR 0001).

-- Functions that depend on the old tables: plpgsql bodies are stored as text and
-- list_picked_items depends on the user_items row type.
DROP FUNCTION list_picked_items(uuid);
DROP TRIGGER item_occurrences_owner_check ON item_occurrences;
DROP TRIGGER user_items_owner_check ON user_items;
DROP FUNCTION check_item_occurrence_owner();
DROP FUNCTION check_user_item_owner();

-- items -> articles
ALTER TABLE items RENAME TO articles;
ALTER TABLE articles RENAME CONSTRAINT items_pkey TO articles_pkey;
ALTER TABLE articles RENAME CONSTRAINT items_owner_id_fkey TO articles_owner_id_fkey;
ALTER TABLE articles RENAME CONSTRAINT items_url_hash_length TO articles_url_hash_length;
ALTER INDEX items_owner_id_idx RENAME TO articles_owner_id_idx;
ALTER INDEX items_url_hash_idx RENAME TO articles_url_hash_idx;
ALTER TRIGGER items_owner_immutable ON articles RENAME TO articles_owner_immutable;

-- item_occurrences -> article_occurrences
ALTER TABLE item_occurrences RENAME TO article_occurrences;
ALTER TABLE article_occurrences RENAME COLUMN item_id TO article_id;
ALTER TABLE article_occurrences RENAME COLUMN item_key TO article_key;
ALTER TABLE article_occurrences RENAME COLUMN message_id TO mail_id;
ALTER TABLE article_occurrences RENAME CONSTRAINT item_occurrences_pkey TO article_occurrences_pkey;
ALTER TABLE article_occurrences RENAME CONSTRAINT item_occurrences_item_id_fkey TO article_occurrences_article_id_fkey;
ALTER TABLE article_occurrences RENAME CONSTRAINT item_occurrences_snapshot_id_fkey TO article_occurrences_snapshot_id_fkey;
ALTER TABLE article_occurrences RENAME CONSTRAINT item_occurrences_message_id_fkey TO article_occurrences_mail_id_fkey;
ALTER TABLE article_occurrences RENAME CONSTRAINT item_occurrences_snapshot_id_item_key_key TO article_occurrences_snapshot_id_article_key_key;
ALTER TABLE article_occurrences RENAME CONSTRAINT item_occurrences_message_id_item_key_key TO article_occurrences_mail_id_article_key_key;
ALTER TABLE article_occurrences RENAME CONSTRAINT item_occurrences_exactly_one_source TO article_occurrences_exactly_one_source;
ALTER INDEX item_occurrences_item_id_idx RENAME TO article_occurrences_article_id_idx;

-- user_items -> user_article_states
ALTER TABLE user_items RENAME TO user_article_states;
ALTER TABLE user_article_states RENAME COLUMN item_id TO article_id;
ALTER TABLE user_article_states RENAME COLUMN triage_state TO state;
ALTER TABLE user_article_states DROP COLUMN archived_at;
-- Set by the server on each decision (no trigger, so guest merge can copy it).
ALTER TABLE user_article_states ADD COLUMN changed_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE user_article_states RENAME CONSTRAINT user_items_pkey TO user_article_states_pkey;
ALTER TABLE user_article_states RENAME CONSTRAINT user_items_user_id_fkey TO user_article_states_user_id_fkey;
ALTER TABLE user_article_states RENAME CONSTRAINT user_items_item_id_fkey TO user_article_states_article_id_fkey;
ALTER TABLE user_article_states RENAME CONSTRAINT user_items_triage_state_check TO user_article_states_state_check;
ALTER TABLE user_article_states RENAME CONSTRAINT user_items_url_hash_length TO user_article_states_url_hash_length;
ALTER INDEX user_items_user_url_hash_idx RENAME TO user_article_states_user_url_hash_idx;
ALTER INDEX user_items_user_triage_sort_idx RENAME TO user_article_states_user_state_sort_idx;
ALTER INDEX user_items_item_id_idx RENAME TO user_article_states_article_id_idx;

-- Newsletters are referenced by the catalog's source_id; the catalog lives in code.
ALTER TABLE newsletter_messages DROP CONSTRAINT newsletter_messages_sender_fk;
ALTER TABLE newsletter_messages RENAME COLUMN newsletter_id TO source_id;
ALTER TABLE newsletter_messages ALTER COLUMN source_id TYPE text USING source_id::text;

ALTER TABLE newsletter_subscriptions DROP CONSTRAINT newsletter_subscriptions_newsletter_id_fkey;
ALTER TABLE newsletter_subscriptions RENAME COLUMN newsletter_id TO source_id;
ALTER TABLE newsletter_subscriptions ALTER COLUMN source_id TYPE text USING source_id::text;
ALTER INDEX newsletter_subscriptions_newsletter_id_idx RENAME TO newsletter_subscriptions_source_id_idx;
COMMENT ON COLUMN newsletter_subscriptions.source_id IS 'NewsletterSource id from the code catalog (ADR 0001)';

-- newsletter_messages -> mails (message_id stays: it is the RFC 5322 Message-ID header)
ALTER TABLE newsletter_messages RENAME TO mails;
ALTER TABLE mails RENAME CONSTRAINT newsletter_messages_pkey TO mails_pkey;
ALTER TABLE mails RENAME CONSTRAINT newsletter_messages_mailbox_id_fkey TO mails_mailbox_id_fkey;
ALTER TABLE mails RENAME CONSTRAINT newsletter_messages_mailbox_id_message_id_key TO mails_mailbox_id_message_id_key;
ALTER TABLE mails RENAME CONSTRAINT newsletter_messages_processing_status_check TO mails_processing_status_check;
ALTER TABLE mails RENAME CONSTRAINT newsletter_messages_content_size_check TO mails_content_size_check;
ALTER TABLE mails RENAME CONSTRAINT newsletter_messages_content_hash_length TO mails_content_hash_length;
ALTER INDEX newsletter_messages_mailbox_received_idx RENAME TO mails_mailbox_received_idx;
ALTER INDEX newsletter_messages_newsletter_received_idx RENAME TO mails_source_received_idx;
ALTER INDEX newsletter_messages_status_received_idx RENAME TO mails_status_received_idx;
ALTER TRIGGER newsletter_messages_mailbox_immutable ON mails RENAME TO mails_mailbox_immutable;
COMMENT ON COLUMN mails.source_id IS 'NewsletterSource id from the code catalog (ADR 0001)';

-- mailboxes.local_part -> handle
ALTER TABLE mailboxes RENAME COLUMN local_part TO handle;
ALTER TABLE mailboxes RENAME CONSTRAINT mailboxes_local_part_key TO mailboxes_handle_key;

DROP TABLE newsletters;

CREATE FUNCTION check_article_occurrence_owner() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    source_owner uuid;
    article_owner uuid;
BEGIN
    IF NEW.snapshot_id IS NOT NULL THEN
        SELECT f.owner_id INTO source_owner
        FROM rss_snapshots s JOIN rss_feeds f ON f.id = s.feed_id
        WHERE s.id = NEW.snapshot_id
        FOR KEY SHARE OF s, f;
    ELSE
        SELECT b.user_id INTO source_owner
        FROM mails m JOIN mailboxes b ON b.id = m.mailbox_id
        WHERE m.id = NEW.mail_id
        FOR KEY SHARE OF m, b;
    END IF;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE = '23503', MESSAGE = 'Article occurrence requires an existing source';
    END IF;

    SELECT owner_id INTO article_owner FROM articles WHERE id = NEW.article_id FOR KEY SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE = '23503', MESSAGE = 'Article occurrence requires an existing article';
    END IF;
    IF article_owner IS DISTINCT FROM source_owner THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Article and source owners must match';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER article_occurrences_owner_check AFTER INSERT OR UPDATE OF article_id, snapshot_id, mail_id ON article_occurrences
    FOR EACH ROW EXECUTE FUNCTION check_article_occurrence_owner();

CREATE FUNCTION check_user_article_state_owner() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM articles
        WHERE id = NEW.article_id AND (owner_id IS NULL OR owner_id = NEW.user_id)
        FOR KEY SHARE
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Private articles can only be delivered to their owner';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER user_article_states_owner_check AFTER INSERT OR UPDATE OF user_id, article_id ON user_article_states
    FOR EACH ROW EXECUTE FUNCTION check_user_article_state_owner();

CREATE FUNCTION list_picked_articles(target_user_id uuid) RETURNS SETOF user_article_states
LANGUAGE sql STABLE
BEGIN ATOMIC
    SELECT uas.*
    FROM user_article_states uas
    LEFT JOIN user_preferences p ON p.user_id = uas.user_id
    WHERE uas.user_id = target_user_id AND uas.state = 'picked'
    ORDER BY
        CASE WHEN p.feed_order = 'oldest_first' THEN uas.sort_at END ASC,
        CASE WHEN p.feed_order IS DISTINCT FROM 'oldest_first' THEN uas.sort_at END DESC,
        uas.article_id;
END;

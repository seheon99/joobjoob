-- Spring Modulith event_publication schema, kept verbatim from upstream.
CREATE TABLE event_publication
(
    id                     UUID                     NOT NULL PRIMARY KEY,
    listener_id            TEXT                     NOT NULL,
    event_type             TEXT                     NOT NULL,
    serialized_event       TEXT                     NOT NULL,
    publication_date       TIMESTAMP WITH TIME ZONE NOT NULL,
    completion_date        TIMESTAMP WITH TIME ZONE,
    status                 TEXT,
    completion_attempts    INT,
    last_resubmission_date TIMESTAMP WITH TIME ZONE
);
CREATE INDEX event_publication_serialized_event_hash_idx ON event_publication USING hash (serialized_event);
CREATE INDEX event_publication_by_completion_date_idx ON event_publication (completion_date);

CREATE TABLE users (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    created_at timestamptz NOT NULL DEFAULT now(),
    linked_at timestamptz
);

CREATE TABLE user_identities (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    provider text NOT NULL,
    subject text NOT NULL,
    -- Profile name from the provider's ID token, suggested as a display name. Apple ID tokens carry none.
    name text,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (provider, subject),
    UNIQUE (user_id, provider),
    CONSTRAINT user_identities_provider_check CHECK (provider IN ('google', 'apple'))
);

CREATE TABLE sessions (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash bytea NOT NULL UNIQUE,
    platform text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    last_seen_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    CONSTRAINT sessions_platform_check CHECK (platform IN ('web', 'ios', 'android')),
    CONSTRAINT sessions_token_hash_length CHECK (octet_length(token_hash) = 32)
);
CREATE INDEX sessions_user_id_idx ON sessions (user_id);

CREATE TABLE user_preferences (
    user_id uuid PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    feed_order text NOT NULL DEFAULT 'newest_first',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT user_preferences_feed_order_check CHECK (feed_order IN ('newest_first', 'oldest_first'))
);

CREATE TABLE rss_feeds (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    owner_id uuid REFERENCES users (id) ON DELETE CASCADE,
    title text NOT NULL,
    description text,
    site_url text,
    feed_url text NOT NULL,
    recommended boolean NOT NULL DEFAULT false,
    last_checked_at timestamptz,
    last_successful_fetch_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (owner_id, feed_url),
    CONSTRAINT rss_feeds_private_not_recommended CHECK (owner_id IS NULL OR NOT recommended)
);
CREATE INDEX rss_feeds_feed_url_idx ON rss_feeds (feed_url);
CREATE UNIQUE INDEX rss_feeds_official_feed_url_uq ON rss_feeds (feed_url) WHERE owner_id IS NULL;

CREATE TABLE rss_subscriptions (
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    feed_id uuid NOT NULL REFERENCES rss_feeds (id) ON DELETE CASCADE,
    subscribed_at timestamptz NOT NULL DEFAULT now(),
    unsubscribed_at timestamptz,
    PRIMARY KEY (user_id, feed_id)
);
CREATE INDEX rss_subscriptions_feed_id_idx ON rss_subscriptions (feed_id);

CREATE TABLE rss_snapshots (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    feed_id uuid NOT NULL REFERENCES rss_feeds (id) ON DELETE CASCADE,
    captured_at timestamptz NOT NULL,
    object_key text UNIQUE,
    content_hash bytea NOT NULL,
    content_size bigint NOT NULL,
    etag text,
    last_modified text,
    CONSTRAINT rss_snapshots_content_size_check CHECK (content_size >= 0),
    CONSTRAINT rss_snapshots_content_hash_length CHECK (octet_length(content_hash) = 32)
);
CREATE INDEX rss_snapshots_feed_captured_idx ON rss_snapshots (feed_id, captured_at);
CREATE INDEX rss_snapshots_feed_hash_idx ON rss_snapshots (feed_id, content_hash);

-- A subscription goes requested -> confirming -> active (first letter parsed), plus needs_action (manual signup or
-- failed confirmation), stale (no letter within twice the expected interval) and unsubscribed.
-- Each state records when it was last entered; last_error says why the last automatic step failed.
-- last_letter_at is when the newest letter of the subscription's newsletter arrived (drives STALE);
-- unsubscribe_url is the http(s) List-Unsubscribe link of that newest letter, shown as the unsubscribe action.
CREATE TABLE newsletter_subscriptions (
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    newsletter_id text NOT NULL,
    state text NOT NULL DEFAULT 'requested',
    last_error text,
    requested_at timestamptz NOT NULL DEFAULT now(),
    confirming_at timestamptz,
    active_at timestamptz,
    needs_action_at timestamptz,
    stale_at timestamptz,
    unsubscribed_at timestamptz,
    last_letter_at timestamptz,
    unsubscribe_url text,
    PRIMARY KEY (user_id, newsletter_id),
    CONSTRAINT newsletter_subscriptions_state_check CHECK (
        state IN ('requested', 'confirming', 'active', 'needs_action', 'stale', 'unsubscribed')
    )
);
CREATE INDEX newsletter_subscriptions_newsletter_id_idx ON newsletter_subscriptions (newsletter_id);
COMMENT ON COLUMN newsletter_subscriptions.newsletter_id IS 'NewsletterSource id from the code catalog (ADR 0001)';

-- A user's request for a newsletter outside the catalog. The operator answers with SQL:
--   update newsletter_requests set status = 'added', newsletter_id = '<catalog id>', decided_at = now() where id = ...;
--   update newsletter_requests set status = 'declined', reason = '<optional>', decided_at = now() where id = ...;
CREATE TABLE newsletter_requests (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name_or_url text NOT NULL CHECK (length(btrim(name_or_url)) BETWEEN 1 AND 500),
    status text NOT NULL DEFAULT 'requested' CHECK (status IN ('requested', 'added', 'declined')),
    newsletter_id text CHECK ((newsletter_id IS NOT NULL) = (status = 'added')),
    reason text CHECK (reason IS NULL OR status = 'declined'),
    requested_at timestamptz NOT NULL DEFAULT now(),
    decided_at timestamptz
);
CREATE INDEX newsletter_requests_user_id_idx ON newsletter_requests (user_id);

-- display_name is optional and passed to newsletters that ask for one.
-- stalwart_account_id is the JMAP accountId of the address's Stalwart account (e.g. 'b').
-- jmap_email_state is the JMAP Email state the account was last synced to; NULL means the next sync is a full resync.
CREATE TABLE personal_addresses (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    user_id uuid NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    handle text NOT NULL UNIQUE,
    display_name text,
    stalwart_account_id text NOT NULL UNIQUE,
    jmap_email_state text,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT personal_addresses_handle_check CHECK (handle ~ '^[a-z0-9]{3,20}-[a-z2-7]{6}$')
);

-- message_id is the RFC 5322 Message-ID header.
-- jmap_email_id and blob_id locate the mail in Stalwart; list_id is the List-Id header's <id> part.
-- in_mail_list marks mail that didn't become articles and is shown in the user's mail list.
CREATE TABLE mails (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    personal_address_id uuid NOT NULL REFERENCES personal_addresses (id) ON DELETE CASCADE,
    newsletter_id text,
    message_id text NOT NULL,
    jmap_email_id text,
    blob_id text,
    list_id text,
    from_address text NOT NULL,
    subject text,
    sent_at timestamptz,
    received_at timestamptz NOT NULL,
    raw_object_key text,
    content_hash bytea,
    content_size bigint,
    processing_status text NOT NULL DEFAULT 'pending',
    in_mail_list boolean NOT NULL DEFAULT false,
    retain_until timestamptz,
    UNIQUE (personal_address_id, message_id),
    CONSTRAINT mails_processing_status_check CHECK (processing_status IN ('pending', 'parsed', 'failed')),
    CONSTRAINT mails_content_size_check CHECK (content_size >= 0),
    CONSTRAINT mails_content_hash_length CHECK (octet_length(content_hash) = 32)
);
CREATE INDEX mails_personal_address_received_idx ON mails (personal_address_id, received_at);
CREATE INDEX mails_newsletter_received_idx ON mails (newsletter_id, received_at);
CREATE INDEX mails_status_received_idx ON mails (processing_status, received_at);
COMMENT ON COLUMN mails.newsletter_id IS 'NewsletterSource id from the code catalog (ADR 0001)';

-- ad marks an Ad (shown with the 광고 label). parser_version is the NewsletterSource parser that produced a letter's
-- article; source_title is that newsletter's name for the card. Both stay NULL for RSS articles.
-- A letter's pieces are unique by article_occurrences (mail_id, article_key = piece index), i.e. user + Message-ID + index.
CREATE TABLE articles (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    owner_id uuid REFERENCES users (id) ON DELETE CASCADE,
    title text NOT NULL,
    summary text,
    url text NOT NULL,
    url_hash bytea NOT NULL,
    image_url text,
    ad boolean NOT NULL DEFAULT false,
    parser_version text,
    source_title text,
    published_at timestamptz,
    collected_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT articles_url_hash_length CHECK (octet_length(url_hash) = 32)
);
CREATE INDEX articles_owner_id_idx ON articles (owner_id);
CREATE INDEX articles_url_hash_idx ON articles (url_hash);

CREATE TABLE article_occurrences (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    article_id uuid NOT NULL REFERENCES articles (id) ON DELETE CASCADE,
    snapshot_id uuid REFERENCES rss_snapshots (id) ON DELETE CASCADE,
    mail_id uuid REFERENCES mails (id) ON DELETE CASCADE,
    article_key text NOT NULL,
    observed_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (snapshot_id, article_key),
    UNIQUE (mail_id, article_key),
    CONSTRAINT article_occurrences_exactly_one_origin CHECK (num_nonnulls(snapshot_id, mail_id) = 1)
);
CREATE INDEX article_occurrences_article_id_idx ON article_occurrences (article_id);

CREATE TABLE user_article_states (
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    article_id uuid NOT NULL REFERENCES articles (id) ON DELETE CASCADE,
    url_hash bytea NOT NULL,
    sort_at timestamptz NOT NULL,
    state text NOT NULL DEFAULT 'received',
    read_at timestamptz,
    -- Set by the server on Pick or Discard and cleared on Undo; the Library's Picked and Discarded lists sort by it.
    decided_at timestamptz,
    -- Set by the server on each Pick, Discard, Undo or Read; guest merge compares it (so no trigger).
    changed_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, article_id),
    CONSTRAINT user_article_states_state_check CHECK (state IN ('received', 'picked', 'discarded')),
    CONSTRAINT user_article_states_decided_at_check CHECK ((state = 'received') = (decided_at IS NULL)),
    CONSTRAINT user_article_states_url_hash_length CHECK (octet_length(url_hash) = 32)
);
CREATE INDEX user_article_states_user_url_hash_idx ON user_article_states (user_id, url_hash);
CREATE INDEX user_article_states_user_state_sort_idx ON user_article_states (user_id, state, sort_at, article_id);
CREATE INDEX user_article_states_user_state_decided_idx ON user_article_states (user_id, state, decided_at, article_id);
CREATE INDEX user_article_states_article_id_idx ON user_article_states (article_id);

-- Keep the ownership paths stable once subscriptions, occurrences or article states can reference them.
CREATE FUNCTION reject_ownership_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = TG_TABLE_NAME || ' ownership is immutable';
END;
$$;

CREATE TRIGGER rss_feeds_owner_immutable BEFORE UPDATE ON rss_feeds
    FOR EACH ROW WHEN (OLD.owner_id IS DISTINCT FROM NEW.owner_id)
    EXECUTE FUNCTION reject_ownership_change();
CREATE TRIGGER rss_snapshots_feed_immutable BEFORE UPDATE ON rss_snapshots
    FOR EACH ROW WHEN (OLD.feed_id IS DISTINCT FROM NEW.feed_id)
    EXECUTE FUNCTION reject_ownership_change();
CREATE TRIGGER personal_addresses_owner_immutable BEFORE UPDATE ON personal_addresses
    FOR EACH ROW WHEN (OLD.user_id IS DISTINCT FROM NEW.user_id)
    EXECUTE FUNCTION reject_ownership_change();
CREATE TRIGGER mails_personal_address_immutable BEFORE UPDATE ON mails
    FOR EACH ROW WHEN (OLD.personal_address_id IS DISTINCT FROM NEW.personal_address_id)
    EXECUTE FUNCTION reject_ownership_change();
CREATE TRIGGER articles_owner_immutable BEFORE UPDATE ON articles
    FOR EACH ROW WHEN (OLD.owner_id IS DISTINCT FROM NEW.owner_id)
    EXECUTE FUNCTION reject_ownership_change();

CREATE FUNCTION check_rss_subscription_owner() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM rss_feeds
        WHERE id = NEW.feed_id AND (owner_id IS NULL OR owner_id = NEW.user_id)
        FOR KEY SHARE
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Private RSS subscriptions require the feed owner';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER rss_subscriptions_owner_check AFTER INSERT OR UPDATE OF user_id, feed_id ON rss_subscriptions
    FOR EACH ROW EXECUTE FUNCTION check_rss_subscription_owner();

CREATE FUNCTION check_article_occurrence_owner() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    origin_owner uuid;
    article_owner uuid;
BEGIN
    IF NEW.snapshot_id IS NOT NULL THEN
        SELECT f.owner_id INTO origin_owner
        FROM rss_snapshots s JOIN rss_feeds f ON f.id = s.feed_id
        WHERE s.id = NEW.snapshot_id
        FOR KEY SHARE OF s, f;
    ELSE
        SELECT a.user_id INTO origin_owner
        FROM mails m JOIN personal_addresses a ON a.id = m.personal_address_id
        WHERE m.id = NEW.mail_id
        FOR KEY SHARE OF m, a;
    END IF;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE = '23503', MESSAGE = 'Article occurrence requires an existing origin';
    END IF;

    SELECT owner_id INTO article_owner FROM articles WHERE id = NEW.article_id FOR KEY SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE = '23503', MESSAGE = 'Article occurrence requires an existing article';
    END IF;
    IF article_owner IS DISTINCT FROM origin_owner THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Article and origin owners must match';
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
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Private articles can only be accessed by their owner';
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
    WHERE uas.user_id = target_user_id AND uas.state = 'picked' AND uas.read_at IS NULL
    ORDER BY uas.decided_at DESC, uas.article_id;
END;

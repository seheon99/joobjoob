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

CREATE TABLE newsletters (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    title text NOT NULL,
    description text,
    site_url text,
    sender_address text NOT NULL,
    signup_url text,
    recommended boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (id, sender_address)
);
CREATE INDEX newsletters_sender_address_idx ON newsletters (sender_address);

CREATE TABLE newsletter_subscriptions (
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    newsletter_id uuid NOT NULL REFERENCES newsletters (id) ON DELETE RESTRICT,
    subscribed_at timestamptz NOT NULL DEFAULT now(),
    unsubscribed_at timestamptz,
    external_status text,
    PRIMARY KEY (user_id, newsletter_id),
    CONSTRAINT newsletter_subscriptions_external_status_check CHECK (
        external_status IN ('subscribing', 'action_required', 'active', 'unsubscribing', 'unsubscribed', 'failed')
    )
);
CREATE INDEX newsletter_subscriptions_newsletter_id_idx ON newsletter_subscriptions (newsletter_id);

CREATE TABLE mailboxes (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    user_id uuid NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    local_part text NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE newsletter_messages (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    mailbox_id uuid NOT NULL REFERENCES mailboxes (id) ON DELETE CASCADE,
    newsletter_id uuid,
    message_id text NOT NULL,
    from_address text NOT NULL,
    subject text,
    sent_at timestamptz,
    received_at timestamptz NOT NULL,
    raw_object_key text,
    content_hash bytea,
    content_size bigint,
    processing_status text NOT NULL DEFAULT 'received',
    retain_until timestamptz,
    UNIQUE (mailbox_id, message_id),
    CONSTRAINT newsletter_messages_sender_fk FOREIGN KEY (newsletter_id, from_address)
        REFERENCES newsletters (id, sender_address) ON DELETE SET NULL (newsletter_id),
    CONSTRAINT newsletter_messages_processing_status_check CHECK (processing_status IN ('received', 'parsed', 'failed')),
    CONSTRAINT newsletter_messages_content_size_check CHECK (content_size >= 0),
    CONSTRAINT newsletter_messages_content_hash_length CHECK (octet_length(content_hash) = 32)
);
CREATE INDEX newsletter_messages_mailbox_received_idx ON newsletter_messages (mailbox_id, received_at);
CREATE INDEX newsletter_messages_newsletter_received_idx ON newsletter_messages (newsletter_id, received_at);
CREATE INDEX newsletter_messages_status_received_idx ON newsletter_messages (processing_status, received_at);

CREATE TABLE items (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    owner_id uuid REFERENCES users (id) ON DELETE CASCADE,
    title text NOT NULL,
    summary text,
    url text NOT NULL,
    url_hash bytea NOT NULL,
    image_url text,
    published_at timestamptz,
    collected_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT items_url_hash_length CHECK (octet_length(url_hash) = 32)
);
CREATE INDEX items_owner_id_idx ON items (owner_id);
CREATE INDEX items_url_hash_idx ON items (url_hash);

CREATE TABLE item_occurrences (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    item_id uuid NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    snapshot_id uuid REFERENCES rss_snapshots (id) ON DELETE CASCADE,
    message_id uuid REFERENCES newsletter_messages (id) ON DELETE CASCADE,
    item_key text NOT NULL,
    observed_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (snapshot_id, item_key),
    UNIQUE (message_id, item_key),
    CONSTRAINT item_occurrences_exactly_one_source CHECK (num_nonnulls(snapshot_id, message_id) = 1)
);
CREATE INDEX item_occurrences_item_id_idx ON item_occurrences (item_id);

CREATE TABLE user_items (
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    item_id uuid NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    url_hash bytea NOT NULL,
    sort_at timestamptz NOT NULL,
    triage_state text NOT NULL DEFAULT 'received',
    read_at timestamptz,
    archived_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, item_id),
    CONSTRAINT user_items_triage_state_check CHECK (triage_state IN ('received', 'picked', 'discarded')),
    CONSTRAINT user_items_url_hash_length CHECK (octet_length(url_hash) = 32)
);
CREATE INDEX user_items_user_url_hash_idx ON user_items (user_id, url_hash);
CREATE INDEX user_items_user_triage_sort_idx ON user_items (user_id, triage_state, sort_at, item_id);
CREATE INDEX user_items_item_id_idx ON user_items (item_id);

-- Keep the ownership paths stable once subscriptions, occurrences or deliveries can reference them.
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
CREATE TRIGGER mailboxes_owner_immutable BEFORE UPDATE ON mailboxes
    FOR EACH ROW WHEN (OLD.user_id IS DISTINCT FROM NEW.user_id)
    EXECUTE FUNCTION reject_ownership_change();
CREATE TRIGGER newsletter_messages_mailbox_immutable BEFORE UPDATE ON newsletter_messages
    FOR EACH ROW WHEN (OLD.mailbox_id IS DISTINCT FROM NEW.mailbox_id)
    EXECUTE FUNCTION reject_ownership_change();
CREATE TRIGGER items_owner_immutable BEFORE UPDATE ON items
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

CREATE FUNCTION check_item_occurrence_owner() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    source_owner uuid;
    item_owner uuid;
BEGIN
    IF NEW.snapshot_id IS NOT NULL THEN
        SELECT f.owner_id INTO source_owner
        FROM rss_snapshots s JOIN rss_feeds f ON f.id = s.feed_id
        WHERE s.id = NEW.snapshot_id
        FOR KEY SHARE OF s, f;
    ELSE
        SELECT b.user_id INTO source_owner
        FROM newsletter_messages m JOIN mailboxes b ON b.id = m.mailbox_id
        WHERE m.id = NEW.message_id
        FOR KEY SHARE OF m, b;
    END IF;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE = '23503', MESSAGE = 'Item occurrence requires an existing source';
    END IF;

    SELECT owner_id INTO item_owner FROM items WHERE id = NEW.item_id FOR KEY SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE = '23503', MESSAGE = 'Item occurrence requires an existing item';
    END IF;
    IF item_owner IS DISTINCT FROM source_owner THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Item and source owners must match';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER item_occurrences_owner_check AFTER INSERT OR UPDATE OF item_id, snapshot_id, message_id ON item_occurrences
    FOR EACH ROW EXECUTE FUNCTION check_item_occurrence_owner();

CREATE FUNCTION check_user_item_owner() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM items
        WHERE id = NEW.item_id AND (owner_id IS NULL OR owner_id = NEW.user_id)
        FOR KEY SHARE
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Private items can only be delivered to their owner';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER user_items_owner_check AFTER INSERT OR UPDATE OF user_id, item_id ON user_items
    FOR EACH ROW EXECUTE FUNCTION check_user_item_owner();

CREATE FUNCTION list_picked_items(reader_id uuid) RETURNS SETOF user_items
LANGUAGE sql STABLE
BEGIN ATOMIC
    SELECT ui.*
    FROM user_items ui
    LEFT JOIN user_preferences p ON p.user_id = ui.user_id
    WHERE ui.user_id = reader_id AND ui.triage_state = 'picked'
    ORDER BY
        CASE WHEN p.feed_order = 'oldest_first' THEN ui.sort_at END ASC,
        CASE WHEN p.feed_order IS DISTINCT FROM 'oldest_first' THEN ui.sort_at END DESC,
        ui.item_id;
END;

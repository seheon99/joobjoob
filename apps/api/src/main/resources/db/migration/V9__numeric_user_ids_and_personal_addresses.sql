-- This release intentionally resets users; the Catalog and its shared articles survive.
-- The production deletion inventory and approval are a separate rollout gate (see the checklist).
DELETE FROM users;
DELETE FROM event_publication;

CREATE SEQUENCE user_id_seq AS bigint START WITH 1;

ALTER TABLE users ALTER COLUMN id DROP DEFAULT;

DO $$
DECLARE
    foreign_key record;
BEGIN
    FOR foreign_key IN
        SELECT conrelid::regclass AS table_name, conname
        FROM pg_constraint
        WHERE contype = 'f' AND confrelid = 'users'::regclass
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', foreign_key.table_name, foreign_key.conname);
    END LOOP;
END;
$$;

DROP FUNCTION list_picked_articles(uuid);
DROP TRIGGER rss_feeds_owner_immutable ON rss_feeds;
DROP TRIGGER articles_owner_immutable ON articles;
DROP TRIGGER personal_addresses_owner_immutable ON personal_addresses;
DROP TRIGGER personal_addresses_identity_immutable ON personal_addresses;
DROP TRIGGER user_article_states_owner_check ON user_article_states;
DROP TRIGGER rss_subscriptions_owner_check ON rss_subscriptions;
DROP TRIGGER article_occurrences_owner_check ON article_occurrences;
ALTER TABLE users DROP CONSTRAINT users_pkey;

ALTER TABLE users ALTER COLUMN id TYPE bigint USING NULL::bigint;
ALTER TABLE users ALTER COLUMN id SET DEFAULT nextval('user_id_seq');
ALTER TABLE users ADD PRIMARY KEY (id);
ALTER SEQUENCE user_id_seq OWNED BY users.id;

ALTER TABLE user_identities ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE sessions ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE sign_in_nonces ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE sign_in_emails ALTER COLUMN requester_id TYPE bigint USING NULL::bigint;
ALTER TABLE user_preferences ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE rss_feeds ALTER COLUMN owner_id TYPE bigint USING NULL::bigint;
ALTER TABLE rss_subscriptions ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE newsletter_subscriptions ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE newsletter_requests ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE personal_addresses ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE personal_address_issuance_reservations ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE articles ALTER COLUMN owner_id TYPE bigint USING NULL::bigint;
ALTER TABLE article_state_changes DROP CONSTRAINT article_state_changes_user_id_article_id_fkey;
ALTER TABLE user_article_states ALTER COLUMN user_id TYPE bigint USING NULL::bigint;
ALTER TABLE article_state_changes ALTER COLUMN user_id TYPE bigint USING NULL::bigint;

ALTER TABLE user_identities ADD CONSTRAINT user_identities_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE sessions ADD CONSTRAINT sessions_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE sign_in_nonces ADD CONSTRAINT sign_in_nonces_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE sign_in_emails ADD CONSTRAINT sign_in_emails_requester_id_fkey FOREIGN KEY (requester_id) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE user_preferences ADD CONSTRAINT user_preferences_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE rss_feeds ADD CONSTRAINT rss_feeds_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE rss_subscriptions ADD CONSTRAINT rss_subscriptions_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE newsletter_subscriptions ADD CONSTRAINT newsletter_subscriptions_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE newsletter_requests ADD CONSTRAINT newsletter_requests_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE personal_addresses ADD CONSTRAINT personal_addresses_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE personal_address_issuance_reservations ADD CONSTRAINT personal_address_issuance_reservations_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE articles ADD CONSTRAINT articles_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE user_article_states ADD CONSTRAINT user_article_states_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
ALTER TABLE article_state_changes ADD CONSTRAINT article_state_changes_user_id_article_id_fkey FOREIGN KEY (user_id, article_id) REFERENCES user_article_states (user_id, article_id) ON DELETE CASCADE;

CREATE TRIGGER rss_feeds_owner_immutable BEFORE UPDATE ON rss_feeds
    FOR EACH ROW WHEN (OLD.owner_id IS DISTINCT FROM NEW.owner_id)
    EXECUTE FUNCTION reject_ownership_change();
CREATE TRIGGER articles_owner_immutable BEFORE UPDATE ON articles
    FOR EACH ROW WHEN (OLD.owner_id IS DISTINCT FROM NEW.owner_id)
    EXECUTE FUNCTION reject_ownership_change();
CREATE TRIGGER personal_addresses_owner_immutable BEFORE UPDATE ON personal_addresses
    FOR EACH ROW WHEN (OLD.user_id IS DISTINCT FROM NEW.user_id)
    EXECUTE FUNCTION reject_personal_address_identity_change();
CREATE TRIGGER user_article_states_owner_check AFTER INSERT OR UPDATE OF user_id, article_id ON user_article_states
    FOR EACH ROW EXECUTE FUNCTION check_user_article_state_owner();
CREATE TRIGGER rss_subscriptions_owner_check AFTER INSERT OR UPDATE OF user_id, feed_id ON rss_subscriptions
    FOR EACH ROW EXECUTE FUNCTION check_rss_subscription_owner();
CREATE TRIGGER article_occurrences_owner_check AFTER INSERT OR UPDATE OF article_id, snapshot_id, mail_id ON article_occurrences
    FOR EACH ROW EXECUTE FUNCTION check_article_occurrence_owner();

CREATE OR REPLACE FUNCTION check_article_occurrence_owner() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    origin_owner bigint;
    article_owner bigint;
BEGIN
    IF NEW.snapshot_id IS NOT NULL THEN
        SELECT f.owner_id INTO origin_owner
        FROM rss_snapshots s JOIN rss_feeds f ON f.id = s.feed_id
        WHERE s.id = NEW.snapshot_id
        FOR KEY SHARE OF s, f;
    ELSE
        SELECT p.user_id INTO origin_owner
        FROM mails m JOIN personal_addresses p ON p.id = m.personal_address_id
        WHERE m.id = NEW.mail_id
        FOR KEY SHARE OF m, p;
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

DROP SEQUENCE personal_address_number_seq;
ALTER TABLE personal_addresses DROP CONSTRAINT personal_addresses_address_number_check;
DROP INDEX personal_addresses_address_number_key;
ALTER TABLE personal_addresses DROP COLUMN address_number, DROP COLUMN user_handle;
ALTER TABLE personal_addresses ADD CONSTRAINT personal_addresses_handle_check CHECK (handle ~ '^[1-9][0-9]*\+[a-z0-9]{3,20}$');
DROP TABLE personal_address_issuance_reservations;
CREATE TABLE personal_address_issuance_reservations (
    user_id bigint PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    user_handle text NOT NULL CHECK (user_handle ~ '^[a-z0-9]{3,20}$'),
    display_name text,
    reservation_marker uuid NOT NULL UNIQUE DEFAULT gen_random_uuid()
);
CREATE OR REPLACE FUNCTION reject_personal_address_identity_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.handle IS DISTINCT FROM NEW.handle OR OLD.user_id IS DISTINCT FROM NEW.user_id THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'personal address is immutable';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER personal_addresses_identity_immutable BEFORE UPDATE ON personal_addresses
    FOR EACH ROW EXECUTE FUNCTION reject_personal_address_identity_change();

CREATE FUNCTION list_picked_articles(target_user_id bigint) RETURNS SETOF user_article_states
LANGUAGE sql STABLE
BEGIN ATOMIC
    SELECT uas.*
    FROM user_article_states uas
    WHERE uas.user_id = target_user_id AND uas.state = 'picked' AND uas.read_at IS NULL
    ORDER BY uas.decided_at DESC, uas.article_id;
END;

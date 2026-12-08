-- A user's request for a newsletter outside the catalog. The operator answers with SQL:
--   update newsletter_requests set status = 'added', newsletter_id = '<catalog id>', decided_at = now() where id = ...;
--   update newsletter_requests set status = 'declined', reason = '<optional>', decided_at = now() where id = ...;
CREATE TABLE newsletter_requests (
    id            uuid PRIMARY KEY DEFAULT uuidv7(),
    user_id       uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name_or_url   text NOT NULL CHECK (length(btrim(name_or_url)) BETWEEN 1 AND 500),
    status        text NOT NULL DEFAULT 'requested' CHECK (status IN ('requested', 'added', 'declined')),
    newsletter_id text CHECK ((newsletter_id IS NOT NULL) = (status = 'added')),
    reason        text CHECK (reason IS NULL OR status = 'declined'),
    requested_at  timestamptz NOT NULL DEFAULT now(),
    decided_at    timestamptz
);

CREATE INDEX newsletter_requests_user_id_idx ON newsletter_requests (user_id);

-- A subscription goes requested -> confirming -> active (first letter parsed), plus needs_action (manual signup or
-- failed confirmation), stale (no letter within twice the expected interval) and unsubscribed.
-- Each state records when it was last entered; last_error says why the last automatic step failed.
ALTER TABLE newsletter_subscriptions DROP CONSTRAINT newsletter_subscriptions_external_status_check;
ALTER TABLE newsletter_subscriptions DROP COLUMN external_status;
ALTER TABLE newsletter_subscriptions RENAME COLUMN subscribed_at TO requested_at;
ALTER TABLE newsletter_subscriptions
    ADD COLUMN state text NOT NULL DEFAULT 'requested'
        CONSTRAINT newsletter_subscriptions_state_check CHECK (
            state IN ('requested', 'confirming', 'active', 'needs_action', 'stale', 'unsubscribed')
        ),
    ADD COLUMN last_error text,
    ADD COLUMN confirming_at timestamptz,
    ADD COLUMN active_at timestamptz,
    ADD COLUMN needs_action_at timestamptz,
    ADD COLUMN stale_at timestamptz;

-- last_letter_at is when the newest letter of the subscription's newsletter arrived (drives STALE);
-- unsubscribe_url is the http(s) List-Unsubscribe link of that newest letter, shown as the unsubscribe action.
ALTER TABLE newsletter_subscriptions
    ADD COLUMN last_letter_at timestamptz,
    ADD COLUMN unsubscribe_url text;

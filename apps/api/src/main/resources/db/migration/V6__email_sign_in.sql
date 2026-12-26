-- A sign-in link is one more way to sign in, beside Google and Apple (docs/adr/0005-email-sign-in-link.md). Its subject
-- is the email address. A user has one Google and one Apple identity, but may hold two addresses for a while: changing
-- the sign-in address means linking the new one and then unlinking the old.
ALTER TABLE user_identities DROP CONSTRAINT user_identities_provider_check;
ALTER TABLE user_identities ADD CONSTRAINT user_identities_provider_check CHECK (provider IN ('google', 'apple', 'email'));
ALTER TABLE user_identities DROP CONSTRAINT user_identities_user_id_provider_key;
CREATE UNIQUE INDEX user_identities_user_id_social_provider_key ON user_identities (user_id, provider)
    WHERE provider <> 'email';
CREATE INDEX user_identities_user_id_idx ON user_identities (user_id);

-- Sign-in mails. The link token and the 6-digit code are kept only as SHA-256 hashes. A row outlives its use for a day,
-- because the sending limits count rows.
CREATE TABLE sign_in_emails (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    email text NOT NULL,
    -- 'sign_in' signs in whoever presents it; 'link' adds the address to the requester's account and nothing else.
    purpose text NOT NULL,
    -- Who asked. Kept NULL rather than deleting the row, so deleting a user doesn't reset an address's sending limit.
    requester_id uuid REFERENCES users (id) ON DELETE SET NULL,
    token_hash bytea NOT NULL UNIQUE,
    code_hash bytea NOT NULL,
    code_attempts integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz,
    CONSTRAINT sign_in_emails_purpose_check CHECK (purpose IN ('sign_in', 'link'))
);
CREATE INDEX sign_in_emails_email_idx ON sign_in_emails (email, created_at);
CREATE INDEX sign_in_emails_requester_id_idx ON sign_in_emails (requester_id);
CREATE INDEX sign_in_emails_created_at_idx ON sign_in_emails (created_at);

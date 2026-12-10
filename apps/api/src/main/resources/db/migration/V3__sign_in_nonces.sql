-- Nonces the server issued for a Google or Apple sign-in. Only the SHA-256 hash is kept. Each one is bound to the user
-- who asked for it and is deleted when an ID token presents it, so a captured ID token can't be replayed.
CREATE TABLE sign_in_nonces (
    nonce_hash bytea PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL,
    CONSTRAINT sign_in_nonces_hash_length CHECK (octet_length(nonce_hash) = 32)
);
CREATE INDEX sign_in_nonces_user_id_idx ON sign_in_nonces (user_id);

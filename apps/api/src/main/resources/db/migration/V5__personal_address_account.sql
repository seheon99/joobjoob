-- display_name is optional and passed to newsletters that ask for one.
-- stalwart_account_id is the JMAP accountId of the address's Stalwart account (e.g. 'b').
ALTER TABLE personal_addresses
    ADD COLUMN display_name text,
    ADD COLUMN stalwart_account_id text NOT NULL UNIQUE,
    ADD CONSTRAINT personal_addresses_handle_check CHECK (handle ~ '^[a-z0-9]{3,20}-[a-z2-7]{6}$');

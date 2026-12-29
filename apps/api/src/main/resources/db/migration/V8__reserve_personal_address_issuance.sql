-- Keep a durable, per-user intent across the Stalwart call. If the provider succeeds but the
-- database commit fails, later requests must not allocate another address or adopt that account.
CREATE TABLE personal_address_issuance_reservations (
    user_id uuid PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    address_number bigint NOT NULL UNIQUE CHECK (address_number > 0),
    user_handle text NOT NULL CHECK (user_handle ~ '^[a-z0-9]{3,20}$'),
    display_name text,
    reservation_marker uuid NOT NULL UNIQUE DEFAULT gen_random_uuid()
);

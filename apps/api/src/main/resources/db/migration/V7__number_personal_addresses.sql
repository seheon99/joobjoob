-- Keep existing handles intact; only addresses issued after this migration get a number.
CREATE SEQUENCE personal_address_number_seq AS bigint START WITH 1;

ALTER TABLE personal_addresses
    ADD COLUMN address_number bigint,
    ADD COLUMN user_handle text;

ALTER TABLE personal_addresses
    DROP CONSTRAINT personal_addresses_handle_check,
    ADD CONSTRAINT personal_addresses_address_number_check CHECK (
        (address_number IS NULL AND user_handle IS NULL AND handle ~ '^[a-z0-9]{3,20}-[a-z2-7]{6}$') OR
        (address_number > 0 AND user_handle IS NOT NULL AND user_handle ~ '^[a-z0-9]{3,20}$' AND
            handle = address_number::text || '-' || user_handle)
    );

CREATE UNIQUE INDEX personal_addresses_address_number_key ON personal_addresses (address_number)
    WHERE address_number IS NOT NULL;

CREATE FUNCTION reject_personal_address_identity_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.address_number IS DISTINCT FROM NEW.address_number OR OLD.handle IS DISTINCT FROM NEW.handle OR
        OLD.user_handle IS DISTINCT FROM NEW.user_handle THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'personal address is immutable';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER personal_addresses_identity_immutable BEFORE UPDATE ON personal_addresses
    FOR EACH ROW EXECUTE FUNCTION reject_personal_address_identity_change();

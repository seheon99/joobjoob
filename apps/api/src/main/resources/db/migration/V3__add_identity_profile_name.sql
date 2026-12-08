-- Profile name from the provider's ID token, which #68 suggests as a display name. Apple ID tokens carry none.
ALTER TABLE user_identities ADD COLUMN name text;

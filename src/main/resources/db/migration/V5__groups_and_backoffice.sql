-- Groups from a provider, and the backoffice. Only adds to what is there.

-- When the provider last let this person in. Empty: the last time, they weren't in the users' group. Only matters where a group decides
-- who may use the app, see Membership. Those who are here already count from when they came.
ALTER TABLE identity ADD COLUMN confirmed_at BIGINT;
UPDATE identity SET confirmed_at = created_at;
-- Did the provider give a refresh token the last time? Then each session is asked about by itself, and a password doesn't make a new one.
ALTER TABLE identity ADD COLUMN refreshes BOOLEAN NOT NULL DEFAULT FALSE;

-- The provider's refresh token, for a session that has one. It can only be read with the session's key, which isn't here: see SealedTokens.
ALTER TABLE session ADD COLUMN identity_id TEXT REFERENCES identity (id) ON DELETE SET NULL; -- whose it is
ALTER TABLE session ADD COLUMN token_provider TEXT; -- the provider in the settings that gave it
ALTER TABLE session ADD COLUMN refresh_token TEXT;
ALTER TABLE session ADD COLUMN token_key TEXT;      -- opens the token, and is itself opened by the key of key_hash
ALTER TABLE session ADD COLUMN next_token_key TEXT; -- the same by the key of next_hash
ALTER TABLE session ADD COLUMN confirmed_at BIGINT; -- the provider's last good answer for this session
ALTER TABLE session ADD COLUMN ask_at BIGINT;       -- not before this is the provider asked again

-- Where a sign-in was begun, so that it can't be finished as the other kind.
ALTER TABLE oidc_attempt ADD COLUMN backoffice BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE oidc_attempt ADD COLUMN in_users_group BOOLEAN; -- empty: no group decides
ALTER TABLE oidc_attempt ADD COLUMN refresh_token TEXT;     -- can only be read with the code of code_hash

-- Somebody who is signed in to the backoffice. Not tied to a user: an administrator doesn't need to use the app.
CREATE TABLE backoffice_session (
    id           TEXT PRIMARY KEY,
    key_hash     TEXT NOT NULL UNIQUE,
    provider     TEXT NOT NULL,
    issuer       TEXT NOT NULL,
    subject      TEXT NOT NULL,
    admins_group TEXT NOT NULL, -- the group that let them in: another one in the settings ends the session
    name         TEXT NOT NULL,
    signed_in_at BIGINT NOT NULL,
    expires_at   BIGINT NOT NULL
);
CREATE INDEX backoffice_session_of ON backoffice_session (issuer, subject);

-- When something was last delivered, also when nothing in it was new.
CREATE TABLE last_delivery (
    kind TEXT PRIMARY KEY, -- 'sets', 'cards', 'prices' or 'images'
    at   BIGINT NOT NULL
);
-- From before this was remembered: the last time something in it was new. Nothing says when prices came.
INSERT INTO last_delivery (kind, at) SELECT 'sets', MAX(updated_at) FROM card_set HAVING COUNT(*) > 0;
INSERT INTO last_delivery (kind, at) SELECT 'cards', MAX(updated_at) FROM card HAVING COUNT(*) > 0;
INSERT INTO last_delivery (kind, at) SELECT 'images', MAX(updated_at) FROM card_image HAVING COUNT(*) > 0;

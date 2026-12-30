-- Where a user's picture is, as the provider said it the last time. Only adds to what is there, and only the user is told. Empty: none.
-- Those who are here already get theirs the next time the provider is heard from.
ALTER TABLE identity ADD COLUMN picture TEXT;
-- For somebody who isn't known yet, until the app has finished the sign-in.
ALTER TABLE oidc_attempt ADD COLUMN picture TEXT;

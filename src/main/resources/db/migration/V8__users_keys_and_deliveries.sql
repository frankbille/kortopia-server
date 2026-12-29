-- What the backoffice needs to look after users, keys and deliveries. Only adds to what is there, and the app gets nothing from it.

-- When somebody last used the app, to within an hour. Their sessions say it too, but go away when they sign out.
CREATE TABLE user_activity (
    user_id TEXT PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    at      BIGINT NOT NULL
);
INSERT INTO user_activity (user_id, at) SELECT user_id, MAX(last_used_at) FROM session GROUP BY user_id;

-- Whom a provider's group has let into the backoffice. The provider's word is what counts, each time: this is only to show who they are. They go when the
-- provider says that they are no longer in the group.
CREATE TABLE backoffice_administrator (
    issuer       TEXT NOT NULL,
    subject      TEXT NOT NULL,
    name         TEXT NOT NULL, -- never a whole email
    signed_in_at BIGINT NOT NULL, -- the last time
    PRIMARY KEY (issuer, subject)
);
INSERT INTO backoffice_administrator (issuer, subject, name, signed_in_at)
    SELECT issuer, subject, CASE WHEN name LIKE '%@%' THEN 'administrator' ELSE name END, signed_in_at FROM backoffice_session s WHERE NOT EXISTS (
        SELECT 1 FROM backoffice_session n WHERE n.issuer = s.issuer AND n.subject = s.subject AND (n.signed_in_at, n.id) > (s.signed_in_at, s.id));

-- Whom a user was at a provider, until that was undone. Somebody who is turned off, or may not turn off themselves, is the same person afterwards.
CREATE TABLE identity_past (
    user_id TEXT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    issuer  TEXT NOT NULL,
    subject TEXT NOT NULL,
    PRIMARY KEY (issuer, subject, user_id)
);
CREATE INDEX identity_past_of_user ON identity_past (user_id);

-- Each delivery, also those where nothing was saved. Pictures are sent a few at a time, so those that follow each other are one row: see DeliveryLog.
CREATE TABLE delivery (
    id        TEXT PRIMARY KEY,
    kind      TEXT NOT NULL,    -- 'sets', 'cards', 'prices' or 'images'
    about     TEXT,             -- of prices: the source, the currency and the day
    key_id    TEXT NOT NULL,    -- not a reference, and the name as it was: a key can be withdrawn
    key_name  TEXT NOT NULL,
    began_at  BIGINT NOT NULL,
    ended_at  BIGINT NOT NULL,  -- of the last request
    requests  INTEGER NOT NULL,
    outcome   TEXT NOT NULL,    -- 'saved', or why nothing was
    note      TEXT,             -- the same in words, when there is more to say
    added     INTEGER NOT NULL, -- if nothing was saved: what would have been
    changed   INTEGER NOT NULL,
    unchanged INTEGER NOT NULL,
    removed   INTEGER NOT NULL,
    refused   INTEGER NOT NULL
);
CREATE INDEX delivery_newest ON delivery (began_at, id);

-- The first 100 refused lines of each.
CREATE TABLE delivery_refused (
    delivery_id TEXT NOT NULL REFERENCES delivery (id) ON DELETE CASCADE,
    number      INTEGER NOT NULL,
    line        INTEGER NOT NULL,
    item        TEXT,           -- the id of the card or set
    code        TEXT NOT NULL,
    detail      TEXT NOT NULL,
    PRIMARY KEY (delivery_id, number)
);

-- What administrators did, here and through the API. Never an email, a key or a session.
CREATE TABLE administrator_action (
    number INTEGER PRIMARY KEY,  -- in the order they were done
    at     BIGINT NOT NULL,
    who    TEXT NOT NULL,        -- the name as it was
    way    TEXT NOT NULL,        -- 'backoffice' or 'api': the same name can be two people
    what   TEXT NOT NULL,        -- as in Deed
    about  TEXT                  -- the name of the user or the key
);

-- One set of migrations for PostgreSQL and SQLite, so only what both understand:
--   times are milliseconds and days are days since 1970, both as whole numbers; structures are JSON in TEXT;
--   ids are made by the program. A migration that has been released is never edited.

-- One row, made at the first start. The epoch is part of every cursor: a new one makes every app fetch everything again,
-- which is needed after a backup has been restored.
CREATE TABLE server_state (
    id    INTEGER PRIMARY KEY CHECK (id = 1),
    epoch TEXT NOT NULL
);

-- The number of the last change. A writer raises it first and so holds the row until it commits: changes become visible in
-- the order of their numbers, and a reader can never miss one.
CREATE TABLE feed (
    name TEXT PRIMARY KEY, -- 'cards' or 'prices'
    rev  BIGINT NOT NULL
);
INSERT INTO feed (name, rev) VALUES ('cards', 0);
INSERT INTO feed (name, rev) VALUES ('prices', 0);

-- Cards ---------------------------------------------------------------------------------------------------------------

CREATE TABLE card_set (
    id         TEXT PRIMARY KEY, -- language + "/" + the source's id: "en/moss1"
    language   TEXT NOT NULL,
    body       TEXT NOT NULL,    -- what the app gets, as JSON
    removed    BOOLEAN NOT NULL,
    rev        BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);
CREATE INDEX card_set_rev ON card_set (rev, id);

CREATE TABLE card (
    id          TEXT PRIMARY KEY, -- "en/moss1-001"
    set_id      TEXT NOT NULL REFERENCES card_set (id),
    language    TEXT NOT NULL,
    position    INTEGER NOT NULL, -- order within the set
    body        TEXT NOT NULL,    -- what the app gets, as JSON, without the images
    details     TEXT NOT NULL,    -- what only the page of one card and the sync get, as JSON
    small_image TEXT,             -- checksums of the pictures, as in card_image
    large_image TEXT,
    removed     BOOLEAN NOT NULL,
    rev         BIGINT NOT NULL,
    updated_at  BIGINT NOT NULL
);
CREATE INDEX card_rev ON card (rev, id);
CREATE INDEX card_in_set ON card (set_id, position, id);

CREATE TABLE card_image (
    card_id      TEXT NOT NULL REFERENCES card (id),
    size         TEXT NOT NULL, -- 'small' or 'large'
    sha256       TEXT NOT NULL, -- of the content, and the name of the file
    content_type TEXT NOT NULL,
    bytes        INTEGER NOT NULL,
    width        INTEGER NOT NULL,
    height       INTEGER NOT NULL,
    derived      BOOLEAN NOT NULL, -- made by the server from the large one
    updated_at   BIGINT NOT NULL,
    PRIMARY KEY (card_id, size)
);
CREATE INDEX card_image_file ON card_image (sha256);

-- Prices --------------------------------------------------------------------------------------------------------------

-- What a price is for, and the latest one. Amounts are in hundredths of the currency.
CREATE TABLE price_series (
    id       INTEGER PRIMARY KEY,
    card_id  TEXT NOT NULL REFERENCES card (id),
    language TEXT NOT NULL,
    version  TEXT NOT NULL, -- "normal", "reverse", and any other
    source   TEXT NOT NULL, -- "cardmarket"...
    currency TEXT NOT NULL, -- "EUR"
    day      INTEGER NOT NULL, -- the last day the source gave it
    market   INTEGER,
    low      INTEGER,          -- both empty: the source no longer has a price
    rev      BIGINT NOT NULL,  -- only raised when an amount changes
    UNIQUE (card_id, version, source, currency)
);
CREATE INDEX price_series_rev ON price_series (rev, id);

-- One row for each day. By far the biggest table, so its rows are small.
CREATE TABLE price_point (
    series_id INTEGER NOT NULL REFERENCES price_series (id),
    day       INTEGER NOT NULL,
    market    INTEGER,
    low       INTEGER,
    PRIMARY KEY (series_id, day)
);

CREATE TABLE price_source (
    source   TEXT NOT NULL,
    currency TEXT NOT NULL,
    day      INTEGER NOT NULL, -- of the newest delivery
    PRIMARY KEY (source, currency)
);

-- Users ---------------------------------------------------------------------------------------------------------------

CREATE TABLE app_user (
    id            TEXT PRIMARY KEY,
    username      TEXT NOT NULL,
    username_key  TEXT NOT NULL UNIQUE, -- lower case, for comparing
    email         TEXT,
    email_key     TEXT UNIQUE,
    email_trusted BOOLEAN NOT NULL,     -- written by an administrator, so a provider's verified email may be matched with it
    password_hash TEXT,                 -- empty: signs in with a provider only
    administrator BOOLEAN NOT NULL,
    disabled      BOOLEAN NOT NULL,
    portfolio_rev BIGINT NOT NULL,      -- the number of the last change to the portfolio, as in feed
    created_at    BIGINT NOT NULL
);

-- Keys are random, and only their checksums are stored.
CREATE TABLE session (
    id           TEXT PRIMARY KEY,
    user_id      TEXT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    key_hash     TEXT NOT NULL UNIQUE,
    next_hash    TEXT UNIQUE,        -- from a renewal, until it is used the first time
    device       TEXT NOT NULL,
    signed_in_at BIGINT NOT NULL,
    last_used_at BIGINT NOT NULL,
    expires_at   BIGINT NOT NULL
);
CREATE INDEX session_of_user ON session (user_id);

CREATE TABLE identity (
    id         TEXT PRIMARY KEY,
    user_id    TEXT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    issuer     TEXT NOT NULL,
    subject    TEXT NOT NULL, -- the provider's id for the person; never the email
    provider   TEXT NOT NULL,
    email      TEXT,
    created_at BIGINT NOT NULL,
    UNIQUE (issuer, subject)
);
CREATE INDEX identity_of_user ON identity (user_id);

-- A sign-in at a provider that has been started, and then the code the app swaps for a session.
CREATE TABLE oidc_attempt (
    state_hash    TEXT PRIMARY KEY,
    provider      TEXT NOT NULL,
    nonce         TEXT NOT NULL,
    verifier      TEXT NOT NULL, -- PKCE between the server and the provider
    browser_hash  TEXT NOT NULL, -- the browser that began must be the one that comes back
    app_challenge TEXT NOT NULL, -- PKCE between the app and the server
    app_state     TEXT NOT NULL,
    code_hash     TEXT UNIQUE,   -- from here on: who it was
    issuer        TEXT,
    subject       TEXT,
    email         TEXT,
    email_verified BOOLEAN,
    preferred_name TEXT,
    expires_at    BIGINT NOT NULL
);

-- Keys for the program that delivers cards, prices and images.
CREATE TABLE sync_key (
    id           TEXT PRIMARY KEY,
    name         TEXT NOT NULL,
    key_hash     TEXT NOT NULL UNIQUE,
    created_at   BIGINT NOT NULL,
    last_used_at BIGINT
);

-- Portfolios ----------------------------------------------------------------------------------------------------------

-- One row for each physical copy. The phone makes the id.
CREATE TABLE portfolio_copy (
    user_id    TEXT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    id         TEXT NOT NULL,
    card_id    TEXT NOT NULL, -- not a reference: a portfolio may hold a card the server doesn't know
    card       TEXT NOT NULL, -- the app's own copy of name, number and set, as JSON
    version    TEXT NOT NULL,
    condition  TEXT NOT NULL, -- '' when not set
    added_at   BIGINT NOT NULL,
    removed_at BIGINT,        -- kept, so that other devices hear of it and the value of a past day can be worked out
    rev        BIGINT NOT NULL,
    PRIMARY KEY (user_id, id)
);
CREATE INDEX portfolio_copy_rev ON portfolio_copy (user_id, rev, id);

-- Changes that have been taken in, so that one sent twice does nothing the second time.
CREATE TABLE portfolio_change (
    user_id     TEXT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    id          TEXT NOT NULL,
    received_at BIGINT NOT NULL,
    PRIMARY KEY (user_id, id)
);
CREATE INDEX portfolio_change_age ON portfolio_change (received_at);

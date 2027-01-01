-- Prices for a company and a grade, and the value of each day with them. Only adds to what is there. They have tables of their own, so that nothing that reads the
-- ordinary prices can take one of these for one, and neither can an older version of the server.

INSERT INTO feed (name, rev) VALUES ('graded_prices', 0);

-- As price_series, but for copies with this grade from this company. The codes are those in GradingCompany.kt.
CREATE TABLE graded_price_series (
    id       INTEGER PRIMARY KEY,
    card_id  TEXT NOT NULL REFERENCES card (id),
    version  TEXT NOT NULL,
    company  TEXT NOT NULL, -- "psa"
    grade    TEXT NOT NULL, -- "9", "pristine-10"
    source   TEXT NOT NULL,
    currency TEXT NOT NULL,
    day      INTEGER NOT NULL, -- the last day the source gave it
    market   INTEGER,
    low      INTEGER,          -- both empty: the source no longer has a price
    rev      BIGINT NOT NULL,  -- also raised when only the day is another, as these don't come every day and the app says which day one is from
    UNIQUE (card_id, version, company, grade, source, currency)
);

CREATE TABLE graded_price_point (
    series_id INTEGER NOT NULL REFERENCES graded_price_series (id),
    day       INTEGER NOT NULL,
    market    INTEGER,
    low       INTEGER,
    PRIMARY KEY (series_id, day)
);

-- As portfolio_value, which stays as it is for apps that know nothing of these prices. Here a graded copy with a price of its own isn't in value, but in graded.
CREATE TABLE portfolio_graded_value (
    user_id     TEXT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    source      TEXT NOT NULL,
    currency    TEXT NOT NULL,
    day         INTEGER NOT NULL,
    value       BIGINT NOT NULL,
    copies      INTEGER NOT NULL,
    unpriced    INTEGER NOT NULL,
    older_price INTEGER NOT NULL,
    from_prices BIGINT,
    from_cards  BIGINT,
    graded      TEXT NOT NULL,   -- as JSON: what those copies are worth, for each source and currency of their prices
    rev         BIGINT NOT NULL, -- as portfolio_value_work.graded_rev
    PRIMARY KEY (user_id, source, currency, day)
);
CREATE INDEX portfolio_graded_value_rev ON portfolio_graded_value (user_id, rev, day, source, currency);

-- A number of its own, so that an app that knows nothing of these prices hears nothing when one of them changes.
ALTER TABLE portfolio_value_work ADD COLUMN graded_rev BIGINT NOT NULL DEFAULT 0;

-- There are no such prices yet, so the days there are stay as they are.
INSERT INTO portfolio_graded_value
    (user_id, source, currency, day, value, copies, unpriced, older_price, from_prices, from_cards, graded, rev)
SELECT user_id, source, currency, day, value, copies, unpriced, older_price, from_prices, from_cards, '[]', rev FROM portfolio_value;
UPDATE portfolio_value_work SET graded_rev = rev;

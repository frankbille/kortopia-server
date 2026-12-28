-- What a portfolio was worth on each day. Only adds to what is there.

-- What a copy was before it was changed: this version and condition, until then. What it is now is in portfolio_copy. A copy
-- without rows here has always been what it is, as far as anybody knows.
CREATE TABLE portfolio_copy_past (
    user_id   TEXT NOT NULL,
    copy_id   TEXT NOT NULL,
    until_at  BIGINT NOT NULL,
    version   TEXT NOT NULL,
    condition TEXT NOT NULL,
    PRIMARY KEY (user_id, copy_id, until_at),
    FOREIGN KEY (user_id, copy_id) REFERENCES portfolio_copy (user_id, id) ON DELETE CASCADE
);

-- One row for each day, for each source and currency. Worked out from the copies and price_point, so it can always be made again.
CREATE TABLE portfolio_value (
    user_id     TEXT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    source      TEXT NOT NULL,
    currency    TEXT NOT NULL,
    day         INTEGER NOT NULL,
    value       BIGINT NOT NULL,
    copies      INTEGER NOT NULL,
    unpriced    INTEGER NOT NULL,
    older_price INTEGER NOT NULL,
    from_prices BIGINT,          -- both empty on the first day
    from_cards  BIGINT,
    rev         BIGINT NOT NULL, -- of the last change to the row, as in feed
    PRIMARY KEY (user_id, source, currency, day)
);
CREATE INDEX portfolio_value_rev ON portfolio_value (user_id, rev, day, source, currency);

-- What has to be worked out. Whoever changes a portfolio or its prices says so here in the same transaction, so that it is done
-- also when the server stops in between.
CREATE TABLE portfolio_value_work (
    user_id  TEXT PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    rev      BIGINT NOT NULL, -- the number of the last change to portfolio_value
    from_day INTEGER,         -- this day and all after it. Empty: nothing to do
    marks    BIGINT NOT NULL  -- how many times it was said, to see whether something changed while it was worked out
);

-- To find who has a card whose price changed.
CREATE INDEX portfolio_copy_card ON portfolio_copy (card_id);

-- The portfolios that are there already: all their days, when the server starts.
INSERT INTO portfolio_value_work (user_id, rev, from_day, marks)
SELECT DISTINCT user_id, 0, 0, 1 FROM portfolio_copy;

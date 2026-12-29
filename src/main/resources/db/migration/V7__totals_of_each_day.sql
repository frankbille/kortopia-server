-- What there was of prices on each day, for the backoffice. Only adds to what is there. The tables are empty at first and filled when the server
-- has started, and can always be made again: see PriceDays.

-- To read one day without going through all of them. With 15 million prices it takes some seconds, and only this once.
CREATE INDEX price_point_day ON price_point (day);

-- A row for each day with prices. Cards that are removed don't count, on any day.
CREATE TABLE price_day (
    source      TEXT NOT NULL,
    currency    TEXT NOT NULL,
    day         INTEGER NOT NULL,
    language    TEXT NOT NULL,
    prices      INTEGER NOT NULL, -- versions of cards with an amount
    value       BIGINT NOT NULL,  -- one of each: the usual price, else the lowest offer
    day_before  INTEGER,          -- the last one before this with prices from the source, in any language. Empty on the first
    compared    INTEGER NOT NULL, -- how many had a price on both days, and of those:
    rose        INTEGER NOT NULL,
    fell        INTEGER NOT NULL,
    from_prices BIGINT NOT NULL,  -- how much more they cost together
    PRIMARY KEY (source, currency, day, language)
);

-- Prices that look like faults: many times what they were the day before, or the other way around.
CREATE TABLE price_jump (
    day           INTEGER NOT NULL,
    series_id     INTEGER NOT NULL,
    day_before    INTEGER NOT NULL,
    amount_before INTEGER NOT NULL,
    offer_before  BOOLEAN NOT NULL, -- there was no usual price, so it is the lowest offer
    amount        INTEGER NOT NULL,
    offer         BOOLEAN NOT NULL,
    PRIMARY KEY (day, series_id)
);
CREATE INDEX price_jump_series ON price_jump (series_id, day);

-- Every day there are prices for, and whether it has to be worked out. Whoever changes a price of a day says so here in the same transaction, so that it is
-- done also when the server stops in between.
CREATE TABLE price_day_work (
    day     INTEGER PRIMARY KEY,
    todo    BOOLEAN NOT NULL,
    follow  BOOLEAN NOT NULL, -- its prices are others, so the next day has to be compared with it again
    marks   BIGINT NOT NULL,  -- how many times it was said, to see whether something changed while it was worked out
    done_at BIGINT NOT NULL   -- 0: never
);

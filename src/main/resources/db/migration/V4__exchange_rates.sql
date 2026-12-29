-- What one euro was worth on each day. Only adds to what is there, and doesn't need V3, which may come later.
CREATE TABLE exchange_rate (
    day   INTEGER PRIMARY KEY, -- the day the source gives them for. None on weekends and some holidays
    rates TEXT NOT NULL        -- what the app gets, as JSON: {"DKK":7.5012,"EUR":1,"USD":1.25}
);

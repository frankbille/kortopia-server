-- What the scanner in the app compares its picture with. Only adds to what is there, and all of it can be delivered again.

-- One row for each card and method, with all the fingerprints the card has. The method is how they were made, as in FingerprintMethod: those made in
-- two ways can't be compared, so nothing ever reads two methods together.
CREATE TABLE card_fingerprint (
    method   TEXT NOT NULL,
    card_id  TEXT NOT NULL REFERENCES card (id),
    language TEXT NOT NULL,
    amount   INTEGER NOT NULL, -- how many. 0: it no longer has any, and the row stays so that phones hear of it
    pictures TEXT NOT NULL,    -- the checksum of the picture that each was made from, as JSON
    content  BYTEA NOT NULL,   -- the fingerprints, one after the other
    rev      BIGINT NOT NULL,
    PRIMARY KEY (method, card_id)
);
-- Beside the row, and without trying to compress it, which doesn't help.
ALTER TABLE card_fingerprint ALTER COLUMN content SET STORAGE EXTERNAL;
CREATE INDEX card_fingerprint_rev ON card_fingerprint (method, rev, card_id);

INSERT INTO feed (name, rev) VALUES ('fingerprints', 0);

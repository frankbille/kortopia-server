-- What came of the scans that people sent from the app: never a picture, and no text but card numbers. Only adds to what is there.
-- Each table belongs to the one before it, so when a user is deleted, all of it goes.

-- Whoever writes a user's scans takes this row first, and not the user's own, so that the portfolio never waits for it.
CREATE TABLE scan_collection (
    user_id TEXT PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    number  BIGINT NOT NULL -- one more each time the user deletes their scans: what was on its way is for the old one, and is refused
);

CREATE TABLE scan (
    user_id        TEXT NOT NULL REFERENCES scan_collection (user_id) ON DELETE CASCADE,
    id             TEXT NOT NULL,    -- made by the phone
    revision       INTEGER NOT NULL, -- of what is said about it. A lower one that comes later changes nothing
    scanned_at     BIGINT NOT NULL,
    device         TEXT NOT NULL,
    app            TEXT NOT NULL,
    data           TEXT NOT NULL,    -- the method of the fingerprints, and how many cards there were
    -- What the scanner answered. It is never changed.
    system         TEXT NOT NULL,
    answer         TEXT NOT NULL,    -- as in AnswerKind
    card_id        TEXT,
    rule           TEXT,             -- as the scanner names it: the server needn't know it
    frames         INTEGER,
    offered        TEXT NOT NULL,    -- the cards it asked about, a line for each
    considered     TEXT NOT NULL,    -- the cards it compared with, the most alike first: a line for each, with how alike it was
    numbers        TEXT NOT NULL,    -- that were read, a line for each
    similarity     INTEGER,          -- of the card it answered with, or else the most alike one, in ten-thousandths
    margin         INTEGER,          -- how far that is ahead of the next one
    -- What is known about it by now.
    truth          TEXT NOT NULL,    -- as in Truth
    right_card_id  TEXT,
    about_card_id  TEXT,             -- the right card, or else the best guess: where the scan is counted
    -- What follows from the two, worked out by JudgementService when either is written.
    outcome        TEXT NOT NULL,    -- as in ScanOutcome
    right_place    INTEGER,          -- of the right card among those considered, from 1
    mixed_card_id  TEXT,             -- the other card, when the scanner answered with it or asked about it
    same_picture   BOOLEAN NOT NULL, -- that one looks the same
    number_reading TEXT NOT NULL,    -- as in NumberReading
    PRIMARY KEY (user_id, id)
);
CREATE INDEX scan_oldest ON scan (user_id, scanned_at, id);

-- What a version of the scanner answered for the picture that the phone has saved of a scan. The columns are as above.
CREATE TABLE scan_replay (
    user_id        TEXT NOT NULL,
    scan_id        TEXT NOT NULL,
    app            TEXT NOT NULL,
    data           TEXT NOT NULL,
    received_at    BIGINT NOT NULL,
    system         TEXT NOT NULL,
    answer         TEXT NOT NULL,
    card_id        TEXT,
    rule           TEXT,
    frames         INTEGER,
    offered        TEXT NOT NULL,
    considered     TEXT NOT NULL,
    numbers        TEXT NOT NULL,
    similarity     INTEGER,
    margin         INTEGER,
    outcome        TEXT NOT NULL,
    right_place    INTEGER,
    mixed_card_id  TEXT,
    same_picture   BOOLEAN NOT NULL,
    number_reading TEXT NOT NULL,
    PRIMARY KEY (user_id, scan_id, app, data),
    FOREIGN KEY (user_id, scan_id) REFERENCES scan (user_id, id) ON DELETE CASCADE
);
CREATE INDEX scan_replay_oldest ON scan_replay (user_id, received_at, scan_id, app, data);

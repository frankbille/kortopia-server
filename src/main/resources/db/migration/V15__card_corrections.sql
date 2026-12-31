-- Corrections of single cards, made by an administrator in the backoffice. They are kept beside what was delivered,
-- field by field: card.body stays what the source delivered, and a correction is applied when the card is given out.
-- An older version of the server ignores this table and works on as before.
CREATE TABLE card_correction (
    card_id    TEXT PRIMARY KEY REFERENCES card (id) ON DELETE CASCADE,
    fields     TEXT NOT NULL, -- JSON: each corrected field with its value, who made it and when; "versions" holds the added ones
    rev        BIGINT NOT NULL, -- the number of the last change in the feed of the cards, to see whether a page is out of date
    updated_at BIGINT NOT NULL  -- when the last correction was made
);

-- What the backoffice searches and counts cards by, taken out of card.body by the program: see CardIndex. Only adds to what is there.
-- It is empty at first, and filled when the server has started. It can always be made again.
CREATE TABLE card_index (
    card_id TEXT PRIMARY KEY REFERENCES card (id) ON DELETE CASCADE,
    names   TEXT NOT NULL, -- in all languages, without accents and capitals, each between line feeds
    keys    TEXT NOT NULL, -- its numbers, each between spaces, and then its ids, each after a line feed
    number  INTEGER        -- when it is only digits, to compare with the printed size of the set
);

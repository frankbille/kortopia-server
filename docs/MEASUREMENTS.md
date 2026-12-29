# Measurements

28 December 2026, with `scripts/measure.py`: 250 sets, 25,000 cards, 40,000 prices a day, a year of prices (14.6 million rows) and a portfolio of 1,000 copies. All of it is generated.

The machine is a MacBook Pro with an M2 Max and 64 GB, with Docker 29. The server had 2 processors and its ordinary memory setting, and PostgreSQL 2 processors.
The program that asked was on the same machine, so **the time on the network isn't in the numbers**, and a small server has a slower processor and disk.

| What | PostgreSQL | SQLite | Sent, compressed |
|---|---|---|---|
| Start with an empty database, until it answers | 2.5 s | 2.4 s |  |
| Deliver all sets | 230 ms | 221 ms | 6 KB |
| Deliver all cards | 1.1 s | 944 ms | 2,314 KB |
| The same cards again | 309 ms | 367 ms | 2,314 KB |
| Deliver the first day's prices | 1.2 s | 337 ms | 261 KB |
| A phone's first sync: all cards | 226 ms | 274 ms | 549 KB |
| A phone's first sync: all prices | 224 ms | 273 ms | 290 KB |
| Move a portfolio of 1,000 copies up | 127 ms | 276 ms | 288 KB |
| Get it on a new phone | 14 ms | 19 ms | 45 KB |
| The next day's prices, with a year in the database | 1.6 s | 1.3 s | 261 KB |
| The same day again | 551 ms | 243 ms | 261 KB |
| Daily sync: prices | 61 ms | 66 ms | 132 KB |
| Daily sync: cards, when nothing changed | 3 ms | 3 ms | 0 KB |
| Daily sync: portfolio, when nothing changed | 4 ms | 3 ms | 0 KB |
| A full set of 100 cards (median of 100) | 3 ms | 3 ms | 3 KB |
| A year of prices for a card (median of 100) | 4 ms | 5 ms | 2 KB |
| Five phones' first sync at the same time | 800 ms | 746 ms |  |
| Start with all this in the database | 2.3 s | 2.2 s |  |

| | PostgreSQL | SQLite |
|---|---|---|
| Memory of the server after the start | 251 MB | 243 MB |
| Memory of the server after all of the above | 307 MB, and PostgreSQL 155 MB | 303 MB |
| A year of prices on the disk | 0.98 GB, 67 bytes a row | 0.53 GB, 36 bytes a row |
| The image, compressed | 132 MB | the same |

What it means:

- **A phone's first sync is less than 1 MB and half a second of work.** The daily one is about 130 KB on a day when half of the prices move, and a few hundred bytes when nothing did.
- The generated cards have no pictures. Each card with pictures has two checksums that can't be compressed, so real cards take some hundred KB more.
- Give the server 512 MB, and PostgreSQL 256 MB or more. The most it was seen to use was 433 MB, while somebody tried to bring it down: 32,000 sign-ins with long names, eight
  pictures of 3000x3000 at once, a gzip bomb, and six phones with 50,000 of the largest copies. It kept answering and didn't restart.
- The largest delivery, 500,000 prices, took 3 seconds with SQLite.
- The time for "a year in the database" is with a year of rows put straight into the database. Delivering 365 days through the API wasn't measured.

## The value of each day

29 December 2026, the same way, with 1,000 different cards added evenly over the whole time. With three years, only those cards have prices further back than one year (15.8 million rows).

| What | PostgreSQL, 1 year | PostgreSQL, 3 years | SQLite, 1 year | SQLite, 3 years | Sent, compressed |
|---|---|---|---|---|---|
| All days worked out from nothing, after the portfolio was moved up | 309 ms | 658 ms | 396 ms | 1.1 s |  |
| A phone's first sync: all days | 5 ms | 7 ms | 5 ms | 7 ms | 6 KB, or 18 KB for 3 years |
| The next day's prices | 1.7 s | 1.5 s | 1.3 s | 1.2 s | 261 KB |
| The new day's value, after the answer to that delivery | 56 ms | 31 ms | 34 ms | 35 ms |  |
| Daily sync: the new day | 3 ms | 3 ms | 4 ms | 3 ms | 209 bytes |
| Daily sync: when nothing changed | 5 ms | 2 ms | 3 ms | 3 ms | 63 bytes |
| A card added a year ago, late from a phone: the sync | 8 ms | 8 ms | 7 ms | 7 ms |  |
| The same: until the 366 days are right | 448 ms | 456 ms | 471 ms | 461 ms |  |

- **Delivering the day's prices takes as long as before.** The version before took 1.7 s with PostgreSQL and 1.2 s with SQLite, with three years. The days are worked out after the answer.
- The memory of the server is as before.
- Not measured: many users with large portfolios. They are worked out one after the other.

## The backoffice

| Page | PostgreSQL | SQLite | The first time, PostgreSQL | Sent, compressed |
|---|---|---|---|---|
| Overview | 53 ms | 61 ms | 89 ms | 1 KB |
| Cards: all languages | 116 ms | 88 ms | 125 ms | 1 KB |
| A language | 89 ms | 70 ms | 150 ms | 8 KB |
| A language, least complete first | 83 ms | 65 ms | 88 ms | 7 KB |
| A set | 8 ms | 6 ms | 58 ms | 3 KB |
| A card | 4 ms | 3 ms | 31 ms | 1 KB |
| Search for part of a name that thousands of cards have | 132 ms | 107 ms | 148 ms | 4 KB |
| Search that finds nothing | 127 ms | 102 ms | 127 ms | 864 B |
| Missing | 120 ms | 88 ms | 133 ms | 1 KB |
| Cards without a picture | 119 ms | 89 ms | 188 ms | 2 KB |
| Cards without a price | 194 ms | 128 ms | 200 ms | 3 KB |
| All 15,000 cards without a price, the last page | 178 ms | 132 ms | 180 ms | 2 KB |
| Sets where no card has a price | 110 ms | 82 ms | 113 ms | 888 B |
| Sets without cards | 110 ms | 82 ms | 113 ms | 1 KB |
| Removed cards | 126 ms | 94 ms | 131 ms | 2 KB |
| All 15,000 cards without a price as CSV | 803 ms | 548 ms | | 1,425 KB |

29 December 2026, the median of 30, with `scripts/measure.py` as at the top and more in the database: 47,000 cards in three languages, 475 sets, 14.6 million rows of prices, and pictures for 29,000 cards (only what the database knows of them).
`scripts/measure.py` has a list to add new pages to.

- **What costs is counting through all cards and their latest prices**, not the history of prices. A set or a card doesn't need that.
- A price that is empty now is looked up in the history. With 5,000 cards that got an empty price every day for a year and never had one, which the program that fetches prices doesn't send, that part of the counting took 0.2 instead of 0.05 second.
- The app doesn't notice on PostgreSQL: a sync still takes 2 to 3 ms while four people ask for pages all the time. **On SQLite it does**: 0.2 second instead of 2 ms, as the counting then uses the server's own two processors.
- The first start with `card_index` took no longer than others. It was filled with 47,000 cards 1.1 seconds after the server began to answer. At later starts it takes about a second to compare them.
- The server used 316 MB after all pages, and 317 MB before them.

## The pages about prices

29 December 2026, with `scripts/measure.py`: the same 47,000 cards and a year of prices, now 14.5 million rows, as two days are missing, one came only in part and some prices look like faults.
"Before" is the version without these pages, measured the same way on the same day.

| Page | PostgreSQL | SQLite | The first time, PostgreSQL | Sent, compressed |
|---|---|---|---|---|
| Prices | 195 ms | 281 ms | 202 ms | 10 KB |
| Prices, over all days | 192 ms | 281 ms | 193 ms | 10 KB |
| Day by day | 8 ms | 7 ms | 29 ms | 3 KB |
| Largest changes since the day before | 46 ms | 107 ms | 63 ms | 4 KB |
| Largest changes in a month, by percent | 109 ms | 166 ms | 87 ms | 3 KB |
| Look like faults | 7 ms | 5 ms | 17 ms | 3 KB |
| A card, with a chart for each version | 12 ms, before 4 ms | 12 ms, before 4 ms | 39 ms | 12 KB, before 1 KB |
| Overview | 47 ms, before 55 ms | 57 ms, before 63 ms | 75 ms | 1 KB |

| What | PostgreSQL | before | SQLite | before |
|---|---|---|---|---|
| The next day's prices | 1.7 s | 1.6 s | 1.3 s | 1.2 s |
| The same day again | 334 ms | 368 ms | 256 ms | 246 ms |
| An old day that is imported, each of 5 | 1.0 s | 0.9 s | 0.9 s | 0.9 s |
| Daily sync: prices | 61 ms | 65 ms | 60 ms | 60 ms |
| The whole database | 1,196 MB | 1,093 MB | 746 MB | 576 MB |
| A year of prices, for each row | 74 bytes | 67 bytes | 48 bytes | 36 bytes |
| The totals of all 365 days, worked out from nothing | 48 s |  | 111 s |  |

- **A delivery takes about 0.1 second longer at most**, which is no more than two measurements of the same version differ. The totals are worked out after the answer.
- **What takes room is the index on the day**: 102 MB with PostgreSQL and 170 MB with SQLite for a year. The totals themselves are less than 0.3 MB.
- The first start with this version makes that index: PostgreSQL answered after 4.4 seconds and SQLite after 5.9, instead of about 2.5. After that the totals fill in while the server is in use.
- "Prices" takes the longest because it compares the newest day with three others, price by price, and counts the cards without a price. How many days there are in the database matters little.
- While the totals of old days are worked out, SQLite answers slower: a daily sync of prices took 0.15 to 0.2 second right after an import of old days, instead of 0.06.
- The server used 336 MB after all pages, and 314 MB before this version.

## The pages about users, keys and deliveries

| Page | PostgreSQL | SQLite | Sent, compressed |
|---|---|---|---|
| Users | 2 ms | 2 ms | 882 B |
| A user with 1,000 cards | 10 ms | 8 ms | 1 KB |
| Sync keys | 2 ms | 2 ms | 1 KB |
| Deliveries | 2 ms | 2 ms | 2 KB |
| Maintenance | 2 ms | 2 ms | 989 B |

29 December 2026, as above.

**What it costs to remember a delivery**, compared with the version before, which took the same deliveries in turns:

| What | PostgreSQL, before | After | SQLite, before | After |
|---|---|---|---|---|
| A day of 40,000 prices (median of 10) | 3.24 s | 3.23 s | 342 ms | 343 ms |
| A picture in a request of its own (median of 2,000) | 7.6 ms | 7.8 ms | 6.5 ms | 6.7 ms |
| 2,000 pictures from four at the same time | 10.2 s | 11.1 s | 9.0 s | 9.7 s |

- An import of 20,000 pictures one by one is 2 to 4 seconds longer than about 2½ minutes. With four at the same time it is 7 to 9% longer, as they write to the same row.
- 6,400 pictures became one row in the list.
- Both servers ran on the machine at the same time here, so compare these numbers with each other and not with those at the top.

## Asking the provider while the app is in use

29 December 2026: `GET /me` from one program, one after the other, with the image, PostgreSQL and a Pocket ID on the same Mac.

| | Median | 90% are faster than |
|---|---|---|
| Nothing to ask | 0.9 ms | 2.3 ms |
| The request that makes the server ask, once an hour, for ten sessions in a row | 1.8 ms | 3.3 ms |
| While Pocket ID hangs | 0.6 ms | 1.1 ms |

The request doesn't wait for the answer. What it costs is that the server does the asking at the same moment.

## Exchange rates

29 December 2026, with 30 currencies, asked of the program itself with SQLite and not in Docker.

| What | Time | Sent |
|---|---|---|
| The latest rates | 2 ms | 449 bytes |
| The same again, with the ETag | 1 ms | 0 bytes, and the headers |
| All days of the first 90 (63 days) | 3 ms | 6 KB, compressed |
| All days of a year | not measured | 24 KB, compressed |

## What was tried

**Starting faster was tried and turned down.** With Java's AOT cache the server started in 1.1 instead of 1.9 seconds, but used 270 instead of 237 MB of memory, and the image grew from 132 to 156 MB.
The cache also has to be made on each platform. A server that starts once a week doesn't need it.

Measure again: `scripts/measure.py postgres` or `sqlite`: about 3 minutes with PostgreSQL and 5 with SQLite, most of it for filling in a year of prices and their totals. It starts its own containers on port 18099 (SQLite: 18098) and removes them. A third argument is the number of days of prices: `scripts/measure.py sqlite <image> 1095` for three years, where only the cards of the portfolio have prices further back than a year.

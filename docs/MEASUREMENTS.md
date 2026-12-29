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

| Page | The first time | Median of 30 |
|---|---|---|
| Overview, PostgreSQL | 179 ms | 23 ms |
| Overview, SQLite | 256 ms | 46 ms |

29 December 2026. PostgreSQL with `scripts/measure.py`, as at the top. SQLite with more in it, 45,000 cards with pictures and 16.1 million rows of prices, and the program started directly on the same Mac with the memory setting of the image.
So the two can't be compared. `scripts/measure.py` has a list to add new pages to. The server used 307 MB after everything, as before the backoffice.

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

Measure again: `scripts/measure.py postgres` or `sqlite`, about a minute each. It starts its own containers on port 18099 (SQLite: 18098) and removes them. A third argument is the number of days of prices: `scripts/measure.py sqlite <image> 1095` for three years, where only the cards of the portfolio have prices further back than a year.

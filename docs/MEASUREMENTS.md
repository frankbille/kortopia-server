# Measurements

28 December 2026, with `scripts/measure.py`: 250 sets, 25,000 cards, 40,000 prices a day, a year of prices (14.6 million rows) and a portfolio of 1,000 copies. All of it is generated.

The machine is a MacBook Pro with an M2 Max and 64 GB, with Docker 29. The server had 2 processors and its ordinary memory setting, and PostgreSQL 2 processors.
The program that asked was on the same machine, so **the time on the network isn't in the numbers**, and a small server has a slower processor and disk.

| What | Time | Sent, compressed |
|---|---|---|
| Start with an empty database, until it answers | 2.5 s |  |
| Deliver all sets | 230 ms | 6 KB |
| Deliver all cards | 1.1 s | 2,314 KB |
| The same cards again | 309 ms | 2,314 KB |
| Deliver the first day's prices | 1.2 s | 261 KB |
| A phone's first sync: all cards | 226 ms | 549 KB |
| A phone's first sync: all prices | 224 ms | 290 KB |
| Move a portfolio of 1,000 copies up | 127 ms | 288 KB |
| Get it on a new phone | 14 ms | 45 KB |
| The next day's prices, with a year in the database | 1.6 s | 261 KB |
| The same day again | 551 ms | 261 KB |
| Daily sync: prices | 61 ms | 132 KB |
| Daily sync: cards, when nothing changed | 3 ms | 0 KB |
| Daily sync: portfolio, when nothing changed | 4 ms | 0 KB |
| A full set of 100 cards (median of 100) | 3 ms | 3 KB |
| A year of prices for a card (median of 100) | 4 ms | 2 KB |
| Five phones' first sync at the same time | 800 ms |  |
| Start with all this in the database | 2.3 s |  |

| | |
|---|---|
| Memory of the server after the start | 251 MB |
| Memory of the server after all of the above | 307 MB, and PostgreSQL 155 MB |
| A year of prices on the disk | 0.98 GB, 67 bytes a row |
| The image, compressed | 132 MB |

What it means:

- **A phone's first sync is less than 1 MB and half a second of work.** The daily one is about 130 KB on a day when half of the prices move, and a few hundred bytes when nothing did.
- The generated cards have no pictures. Each card with pictures has two checksums that can't be compressed, so real cards take some hundred KB more.
- Give the server 512 MB, or better 640, and PostgreSQL 256 MB or more. The most the server was seen to use is 492 MB, see [With JPA](#with-jpa).
- The time for "a year in the database" is with a year of rows put straight into the database. Delivering 365 days through the API wasn't measured.

## With JPA

29 December 2026: the version with Hibernate and Spring Data JPA, and the one before it, measured one after the other in the same way. The two with 500,000 prices and 50,000 copies are from another program, which made much of everything.

| What | Before | After |
|---|---|---|
| Start with an empty database, until it answers | 2.7 s | 5.6 s |
| Start with a year of prices and 47,000 cards | 2.6 s | 5.4 s |
| Memory after the start | 282 MB | 380 MB |
| Memory after all of the measurement | 383 MB | 457 MB |
| Deliver 25,000 cards | 1.5 s | 1.7 s |
| The same cards again | 320 ms | 393 ms |
| The next day's prices, 40,000 | 1.5 s | 1.7 s |
| The same day again | 332 ms | 413 ms |
| An old day that is imported, each of 5 | 0.9 s | 0.9 s |
| 500,000 prices in one delivery | 24.5 s | 25.9 s |
| A phone's first sync: all cards | 220 ms | 381 ms |
| A phone's first sync: all prices | 227 ms | 290 ms |
| Five phones' first sync at the same time | 691 ms | 785 ms |
| Daily sync: prices | 65 ms | 85 ms |
| Daily sync: cards, when nothing changed | 5 ms | 7 ms |
| Daily sync: portfolio, when nothing changed | 4 ms | 4 ms |
| 1,000 copies up, the first time after a start | 104 ms | 222 ms |
| The value of all days after that | 315 ms | 829 ms |
| A copy added a year ago: until all days are right | 448 ms | 450 ms |
| An import of 50,000 copies | 1.9 s | 2.0 s |
| A full set, and a year of prices for a card | 4 and 5 ms | 4 and 5 ms |
| All 365 days of totals, worked out from nothing | 51 s | 52 s |
| The backoffice: overview, search, cards without a price | 51, 131, 195 ms | 51, 131, 193 ms |

- **The start takes twice as long, and the server needs 75 to 100 MB more.** Hibernate and Spring Data are 9,000 more classes, and all queries are checked at the start.
- **The first request of a kind after a start is slower**, as more code has to warm up. The sixth portfolio of 1,000 copies in a row took 54 ms to move up, and 47 before.
- **It fits in 512 MB, but with little to spare**: 474 MB at most during this measurement, and 492 MB with the worst that is allowed at the same time: two deliveries of 500,000 prices, five users who each
  import 50,000 of the largest copies, eight pictures of 3000x3000 and 200 sign-ins. The version before used 437 MB for that. For this the `Dockerfile` gives 224 MB for data (192 was too little, and with 256 the server was stopped),
  and 48 MB for compiled code, which otherwise grew to 74.
- Thousands of ids in an `IN` made a delivery of 500,000 prices take 34.5 seconds. With `anyOf` it is 25.

## The value of each day

29 December 2026, the same way, with 1,000 different cards added evenly over the whole time. With three years, only those cards have prices further back than one year (15.8 million rows).

| What | 1 year | 3 years | Sent, compressed |
|---|---|---|---|
| All days worked out from nothing, after the portfolio was moved up | 309 ms | 658 ms |  |
| A phone's first sync: all days | 5 ms | 7 ms | 6 KB, or 18 KB for 3 years |
| The next day's prices | 1.7 s | 1.5 s | 261 KB |
| The new day's value, after the answer to that delivery | 56 ms | 31 ms |  |
| Daily sync: the new day | 3 ms | 3 ms | 209 bytes |
| Daily sync: when nothing changed | 5 ms | 2 ms | 63 bytes |
| A card added a year ago, late from a phone: the sync | 8 ms | 8 ms |  |
| The same: until the 366 days are right | 448 ms | 456 ms |  |

- **Delivering the day's prices takes as long as before.** The version before took 1.7 s, with three years. The days are worked out after the answer.
- The memory of the server is as before.
- Not measured: many users with large portfolios. They are worked out one after the other.

### When the rule for them changes

29 December 2026, the first start with prices that follow the condition: a year of prices, and 21 users with 1,000 copies each in all conditions. The server and the database had two processors each.

| What | Before | At the update |
|---|---|---|
| The server answers after the start | 5.4 s | 5.4 s, of which 5 ms for the migration |
| All days of all users are right, after that | | 12 s, so 0.6 s for each |
| `/portfolio/sync` without anything new, median and 95 of 100 | 3 and 5 ms | 6 and 14 ms meanwhile |
| Prices of a set | 5 and 7 ms | 7 and 14 ms meanwhile |
| A phone gets the 364 days that became another | | 19 ms, 6 KB |

- The slowest single answer meanwhile took 0.4 seconds, right after the start. After a start without anything to work out it was 0.15.
- The shares make an answer to `/portfolio/sync` without anything new 203 bytes instead of 91, compressed.
- The companies and grades (31 December 2026) make it 926 bytes instead of 203. It still fits in one packet.
- The migration for gradings took 38 ms with 200,000 copies and as many rows of what they were.

## The backoffice

| Page | Time | The first time | Sent, compressed |
|---|---|---|---|
| Overview | 53 ms | 89 ms | 1 KB |
| Cards: all languages | 116 ms | 125 ms | 1 KB |
| A language | 89 ms | 150 ms | 8 KB |
| A language, least complete first | 83 ms | 88 ms | 7 KB |
| A set | 8 ms | 58 ms | 3 KB |
| A card | 4 ms | 31 ms | 1 KB |
| Search for part of a name that thousands of cards have | 132 ms | 148 ms | 4 KB |
| Search that finds nothing | 127 ms | 127 ms | 864 B |
| Missing | 120 ms | 133 ms | 1 KB |
| Cards without a picture | 119 ms | 188 ms | 2 KB |
| Cards without a price | 194 ms | 200 ms | 3 KB |
| All 15,000 cards without a price, the last page | 178 ms | 180 ms | 2 KB |
| Sets where no card has a price | 110 ms | 113 ms | 888 B |
| Sets without cards | 110 ms | 113 ms | 1 KB |
| Removed cards | 126 ms | 131 ms | 2 KB |
| All 15,000 cards without a price as CSV | 803 ms | | 1,425 KB |

29 December 2026, the median of 30, with `scripts/measure.py` as at the top and more in the database: 47,000 cards in three languages, 475 sets, 14.6 million rows of prices, and pictures for 29,000 cards (only what the database knows of them).
`scripts/measure.py` has a list to add new pages to.

- **What costs is counting through all cards and their latest prices**, not the history of prices. A set or a card doesn't need that.
- A price that is empty now is looked up in the history. With 5,000 cards that got an empty price every day for a year and never had one, which the program that fetches prices doesn't send, that part of the counting took 0.2 instead of 0.05 second.
- The app doesn't notice: a sync still takes 2 to 3 ms while four people ask for pages all the time.
- The first start with `card_index` took no longer than others. It was filled with 47,000 cards 1.1 seconds after the server began to answer. At later starts it takes about a second to compare them.
- The server used 316 MB after all pages, and 317 MB before them.

## The pages about prices

29 December 2026, with `scripts/measure.py`: the same 47,000 cards and a year of prices, now 14.5 million rows, as two days are missing, one came only in part and some prices look like faults.
"Before" is the version without these pages, measured the same way on the same day.

| Page | Time | The first time | Sent, compressed |
|---|---|---|---|
| Prices | 195 ms | 202 ms | 10 KB |
| Prices, over all days | 192 ms | 193 ms | 10 KB |
| Day by day | 8 ms | 29 ms | 3 KB |
| Largest changes since the day before | 46 ms | 63 ms | 4 KB |
| Largest changes in a month, by percent | 109 ms | 87 ms | 3 KB |
| Look like faults | 7 ms | 17 ms | 3 KB |
| A card, with a chart for each version | 12 ms, before 4 ms | 39 ms | 12 KB, before 1 KB |
| Overview | 47 ms, before 55 ms | 75 ms | 1 KB |

| What | After | Before |
|---|---|---|
| The next day's prices | 1.7 s | 1.6 s |
| The same day again | 334 ms | 368 ms |
| An old day that is imported, each of 5 | 1.0 s | 0.9 s |
| Daily sync: prices | 61 ms | 65 ms |
| The whole database | 1,196 MB | 1,093 MB |
| A year of prices, for each row | 74 bytes | 67 bytes |
| The totals of all 365 days, worked out from nothing | 48 s |  |

- **A delivery takes about 0.1 second longer at most**, which is no more than two measurements of the same version differ. The totals are worked out after the answer.
- **What takes room is the index on the day**: 102 MB for a year. The totals themselves are less than 0.3 MB.
- The first start with this version makes that index: the server answered after 4.4 seconds instead of about 2.5. After that the totals fill in while the server is in use.
- "Prices" takes the longest because it compares the newest day with three others, price by price, and counts the cards without a price. How many days there are in the database matters little.
- The server used 336 MB after all pages, and 314 MB before this version.

## The pages about users, keys and deliveries

| Page | Time | Sent, compressed |
|---|---|---|
| Users | 2 ms | 882 B |
| A user with 1,000 cards | 10 ms | 1 KB |
| Sync keys | 2 ms | 1 KB |
| Deliveries | 2 ms | 2 KB |
| Maintenance | 2 ms | 989 B |

29 December 2026, as above.

**What it costs to remember a delivery**, compared with the version before, which took the same deliveries in turns:

| What | Before | After |
|---|---|---|
| A day of 40,000 prices (median of 10) | 3.24 s | 3.23 s |
| A picture in a request of its own (median of 2,000) | 7.6 ms | 7.8 ms |
| 2,000 pictures from four at the same time | 10.2 s | 11.1 s |

- An import of 20,000 pictures one by one is 2 to 4 seconds longer than about 2½ minutes. With four at the same time it is 7 to 9% longer, as they write to the same row.
- 6,400 pictures became one row in the list.
- Both servers ran on the machine at the same time here, so compare these numbers with each other and not with those at the top.

## Fingerprints for the scanner

30 December 2026, with `scripts/measure_fingerprints.py`: 40,000 cards in three languages with one fingerprint each, 124 MB of random numbers. The server had 2 processors and **512 MB as a hard limit**. The memory is what the program itself used, at most.

| What | Time | Sent, compressed | Memory |
|---|---|---|---|
| Deliver all, 2,000 at a time | 7.3 s | 121.6 MB | 448 MB |
| The same again | 2.2 s | 121.6 MB |  |
| The list of what the server has | 135 ms | 0.2 MB |  |
| A phone's first download: all | 2.2 s | 121.5 MB | 430 MB |
| A phone's first download: English, 22,000 cards | 1.3 s | 66.8 MB |  |
| Daily sync: when nothing changed | 4 ms | less than 1 KB |  |
| Five phones' first download at the same time | 5.1 s | 608 MB | 440 MB |
| New ones for all cards | 7.9 s | 121.6 MB |  |
| Five phones, new ones for all cards and five deliveries of prices at the same time | 12.5 s |  | 474 MB |

The ordinary sync of an app meanwhile: cards, prices, the portfolio and a set, each request by itself.

| | Median | 95 of 100 are faster than | The slowest |
|---|---|---|---|
| Nothing else going on | 3 ms | 6 ms | 129 ms |
| While five phones download all | 25 ms | 47 ms | 73 ms |
| While new ones are delivered | 3 ms | 5 ms | 134 ms |

| | With 40,000 | Without |
|---|---|---|
| In the database | 178 MB more |  |
| A backup of this database, which has no history of prices | 132.0 MB, 9.2 s | 1.3 MB, 0.3 s |
| The start | 5.8 to 6.1 s | the version before, with the same database: 5.5 to 6.2 s |
| The migration, at the update | 6 ms |  |

- **For a phone it is the network that takes time**, not the server: 67 MB is about 11 seconds at 50 Mbit/s. That is worked out and not measured.
- **The server was never stopped for its memory**, and an answer with 500 cards is made a card at a time.
- **While phones download all they can, a delivery hardly moves.** The first 2,000 took 6.7 seconds beside five phones, and 0.35 after them. No lock is involved: compressing keeps both processors busy, and the delivery stands in the queue again after each question to
  the database. Real phones wait for the network in between.
- With Tomcat's compression, five phones took 16.7 seconds instead of about 5, and an ordinary request 119 ms (median) meanwhile. That is why there is a `PackedJsonWriter`. The other forms are in [DECISIONS.md](DECISIONS.md#fingerprints).
- **When all are made again, the table takes about twice as much room for a while.** PostgreSQL uses it again later. The same goes for keeping two methods side by side.
- `scripts/measure.py` gives each card with a picture a fingerprint too, so 29,000. The overview takes 68 ms instead of 56, all languages 127 instead of 118 and a language 101 instead of 85. A set takes 10 as before. What the app asks for takes as long as before.

## Moving a portfolio

30 December 2026, with `scripts/measure_move.py`: the largest portfolio there can be, 190,000 copies and 10,000 removed ones, with 50,000 rows of what they were before, moved to another user, back, and there again.
The server had 2 processors and **512 MB as a hard limit**. The database was kept from counting its rows again after a move, which is the worst case.

| What | There | Back | There again |
|---|---|---|---|
| The page that asks | 433 ms | 455 ms | 322 ms |
| The move | 7.1 s | 8.3 s | 7.3 s |
| A sync by the user who had the cards, sent just after the move began | 7.7 s | 8.6 s | 8.3 s |
| Until all days of value are right for both, after the answer | 0.4 s | 1.4 s | 0.1 s |

Another user's sync, with something new to send or not, each request by itself:

| | Median | 95 of 100 are faster than | The slowest |
|---|---|---|---|
| No move going on, nothing new | 5 ms | 7 ms | 145 ms |
| No move going on, one new card | 9 ms | 13 ms | 166 ms |
| During the moves, nothing new | 3 ms | 5 ms | 113 ms |
| During the moves, one new card | 8 ms | 19 ms | 138 ms |
| While the days are worked out, both kinds | 4 and 8 ms | 207 and 213 ms | 219 ms |

- **Only the two users of the move wait for it.** What they send meanwhile is neither refused nor lost.
- The new user's device got all 190,000 copies in 400 requests, 7.9 seconds of work and 14.8 MB.
- The server was never stopped for its memory. The database does the work, so a large portfolio takes no more room in the server than a small one.
- **At first the move back sometimes never ended**: it was stopped after ten minutes. The database didn't know yet that the user had so many rows, and compared each with each other. See `matchWithoutComparingAll`.
- Not measured: a delivery during a move.

## Scans

31 December 2026, with `scripts/measure_scans.py`: 100,000 scans from 10 people, of 6,000 cards, with 3,000 of them tried again by two versions of the scanner. The server had 2 processors and 512 MB as a hard limit. The database was filled just before.

| What | Time |
|---|---|
| 100 scans, 82 KB before they are compressed, with 5 sending at the same time | 31 ms |
| 100 that the server has already | 14 ms |
| 100 that are corrected | 22 ms |
| 100 replays | 18 ms |
| How many the user has | 3 ms |
| The overview, however it is split | 250 ms |
| Cards that are mixed up | 141 ms |
| Limits, for any rule and measure | 249 ms |
| Two versions | 15 ms |
| A user deletes 10,000 scans | 73 ms |
| 81,000 scans too many are deleted in the background | 2.0 s |

- The first time after a start, the overview took 0.6 s, and 2 s on a machine that was busy.
- While the 81,000 were deleted, one of the users they belonged to sent 27 scans. It took 12 ms each, and 111 ms at most.
- With their indexes, 100,000 scans take 78 MB.
- Most of the time for a page goes to counting different cards, which PostgreSQL does by sorting. Reading all the rows takes 20 to 50 ms.

## Asking the provider while the app is in use

29 December 2026: `GET /me` from one program, one after the other, with the image, PostgreSQL and a Pocket ID on the same Mac.

| | Median | 90% are faster than |
|---|---|---|
| Nothing to ask | 0.9 ms | 2.3 ms |
| The request that makes the server ask, once an hour, for ten sessions in a row | 1.8 ms | 3.3 ms |
| While Pocket ID hangs | 0.6 ms | 1.1 ms |

The request doesn't wait for the answer. What it costs is that the server does the asking at the same moment.

## Exchange rates

29 December 2026, with 30 currencies, asked of the program itself and not in Docker, with the SQLite it could also use then.

| What | Time | Sent |
|---|---|---|
| The latest rates | 2 ms | 449 bytes |
| The same again, with the ETag | 1 ms | 0 bytes, and the headers |
| All days of the first 90 (63 days) | 3 ms | 6 KB, compressed |
| All days of a year | not measured | 24 KB, compressed |

## Prices for graded cards

1 January 2027, the same way. 300 of the 1,000 copies are graded. There are prices for 500 graded cards, 12 grades each, with one every third day for a year (732,000 rows, 52 MB).

| What | Time | Sent, compressed |
|---|---|---|
| Deliver 6,000 such prices | 255 ms | 37 KB |
| The same again | 74 ms | 37 KB |
| The list of which graded cards need a price, 300 lines | 14 ms | 1 KB |
| A phone's first sync: 3,600 prices for graded copies | 37 ms | 25 KB |
| Daily sync: the same, when nothing changed | 4 ms | 66 bytes |
| The same, after one copy changed | 5 ms | 265 bytes |
| A phone's first sync: all days, with `graded=true` | 7 ms | 9 KB |
| All 365 days worked out again with these prices, after the answer to a delivery | 688 ms |  |
| Backoffice: graded cards without a price | 4 ms | 819 bytes |

**What the rest takes**, compared with the version before, measured just before it on the same machine:

| What | Before | After |
|---|---|---|
| The next day's prices | 2.0 s | 2.1 s |
| The new day's value, after the answer to that delivery | 76 ms | 85 ms |
| A phone's first sync: all days, without `graded=true` | 7 ms | 6 ms |
| A card added a year ago, late from a phone: until the 366 days are right | 571 ms | 656 ms |
| Grade 300 copies (median of 3) | 50 ms | 61 ms |
| Memory of the server, after all of it | 464 MB | 461 MB |

- Working out the days takes about a tenth longer, as it is done in two ways. It is after the answer, so no phone waits for it.
- The machine was slower that day than on the others, so compare the two columns with each other and not with the tables above.
- Not measured: several sources of graded prices.

## What was tried

**Starting faster was tried and turned down.** With Java's AOT cache the server, then without JPA, started in 1.1 instead of 1.9 seconds, but used 270 instead of 237 MB of memory, and the image grew from 132 to 156 MB.
The cache also has to be made on each platform. A server that starts once a week doesn't need it.

Measure again: `scripts/measure.py`: about 3 minutes, most of it for filling in a year of prices and their totals. It starts its own containers on port 18099 and removes them. A second argument is the number of days of prices: `scripts/measure.py <image> 1095` for three years, where only the cards of the portfolio have prices further back than a year.

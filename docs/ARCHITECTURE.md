# Architecture

Kotlin, Spring Boot and Spring Data JPA. One program, one PostgreSQL database and one folder with pictures. Why it is like that is in [DECISIONS.md](DECISIONS.md).

```
kortopia-sync (another repo) --- sync key ---> /ingest   \
                                                           >  database + pictures
the app ---------------- a person's key ---> everything else /
a browser --------------- a cookie --------> /backoffice
the European Central Bank <--- once a day --- exchange rates
```

| Package (`dk.frankbille.kortopia.server`) | What is in it |
|---|---|
| `card`, `price`, `image` | Sets and cards, prices, and pictures: what is stored, and giving it out. `ImageStore` is the only code that touches files |
| `fingerprint` | What the app's scanner compares with. `FingerprintMethod` is the list of ways they are made |
| `delivery` | What all deliveries share: `DeliveryLineReader` reads the lines, `DeliveryService` checks and saves them, `DeliveryRecordService` remembers the delivery |
| `card.delivery`, `price.delivery`, `image.delivery`, `fingerprint.delivery` | What is special for each kind. A `LineHandler` checks a line, and a service writes what differs |
| `card.index` | What is inside a card's JSON and has to be searched or counted |
| `card.correction` | Correcting a single card for an administrator, kept beside what was delivered |
| `price.graded`, `price.graded.delivery` | Prices for a company and a grade, and how they are delivered |
| `price.statistics` | The totals of prices for each day |
| `portfolio.copy`, `portfolio.change` | The copies of each user, what they were before, the conditions they can have, and the ids of the changes that were taken in. `PortfolioWriteService` gives a writer its turn |
| `portfolio.grading` | The companies that grade cards, with their grades, and the check of a grading that is sent. `GradingCompany` is the list |
| `portfolio.graded` | The graded prices of the cards a user has, and the list of which graded cards need one |
| `portfolio.sync`, `portfolio.importing` | `/portfolio/sync`, and `/portfolio/import` |
| `portfolio.value` | What each portfolio was worth on each day |
| `portfolio.move` | Gives a whole portfolio to another user, for an administrator |
| `scan` | What the app's scanner answered, and what was right. `ScanIntakeService` takes it in, `JudgementService` judges it, and `ScanCleaningService` deletes what is too old or too much |
| `housekeeping` | `HousekeepingService`: throws away what is no longer good for anything, and looks for work that was left |
| `user` | The users, and who they are at the providers |
| `session` | Who is signed in to the app and to the backoffice, and for how long a provider's group lets somebody in (`MembershipService`) |
| `provider` | Signing in with OpenID Connect, and asking a provider again |
| `signin`, `account`, `user.administration`, `synckey`, `maintenance` | The API for signing in, for a user's own things, and for administrators |
| `security` | `SecurityConfiguration` says who may do what, all in one place |
| `administration` | What everything an administrator does has in common: one at a time, and it is remembered |
| `attemptlimit`, `password`, `key` | Limits on guessing, passwords, and random keys |
| `backoffice` | The website for administrators: pages made here with Thymeleaf. Signing in to it is in `provider` and `session` |
| `rate` | Exchange rates: `ExchangeRateScheduler` says when to get them, `RateJudge` which to believe, `ExchangeRateController` gives them out |
| `feed` | How changes get their numbers, and the cursors that phones have |
| `database` | The connection, and what entities have in common |
| `web` | Errors, limits on size, the log of requests, caching, answers as text, and `safeText` for text from elsewhere that is kept |
| `settings`, `exceptions`, `validation` | What can be set, the errors, and checks of what is sent |

`api/openapi.yaml` is the contract. The migrations explain the tables.

## How the code is built

**`synckey` is the example**: small, and it has one of nearly each. A feature has a package, and each class a file. What belongs to another feature is a package inside it, such as `price.delivery`: it uses `price`, and never the other way.

| The name ends in | What it does |
|---|---|
| `Controller` | Takes the request and gives the answer. It only knows services |
| `Service` | The rules, and the transactions |
| `Repository` | Asks the database. `…BatchRepository` and `…StatisticsRepository` are the ones with SQL |
| `Input`, `Response` | What the API takes and gives. `…Page` and `…Row` are the same for the backoffice |
| no ending | An entity (a row in the database), or a small class for values that go together |

- **The build holds the rules**: `ArchitectureTest` (layers, names, SQL, entities, circles between packages), `SourceLayoutTest` and ktlint. When one fails, the message says what to do instead, and which class shows how.
- **Each error has a code in `ErrorCode` and an exception with a name**, at the bottom of the file that throws it. `ExceptionHandlers` makes the answers. What is sent is checked with annotations on the `Input`.
- **Take the lock first, then load.** An entity that was loaded before is from before what one waited for. `FeedService.write` takes the lock and opens the transaction.
- **Slow work comes before the transaction**, such as hashing a password or asking a provider. Where a method has both, it uses `TransactionOperations` for the part that writes.
- **Don't mix SQL or `@Modifying` queries with loaded entities of the same rows** in one transaction: the entities don't hear of it, and may write the old values back.
- An entity whose id the program makes extends `AssignedIdEntity`. Otherwise JPA asks for the row before each `INSERT`.
- **A delivery makes no entities of cards and prices.** It reads small classes (`SELECT new …`) and writes with SQL, or the memory would be full after some ten thousand.
- **Many ids go into a query with `anyOf(card.id, :ids)`** and not `IN`, which writes each of them into the statement: with thousands, that took longer than finding the rows. `AnyOfFunction` makes it. `IN` is fine for a few, such as languages.
- A query in `@Query` is complete as it is written: Spring Data can't add a `Sort` to it (`PlainQueryEnhancerSelector` says why).

## How sync works

**Every change gets the next number.** `feed` has the last number for cards, for prices, for graded prices and for fingerprints, and each user has one for their portfolio (`app_user.portfolio_rev`). Rows have the number of
their last change in `rev`. A cursor is a place in that order, and "what changed" is the rows after it.

- **A writer takes the row in `feed` first and keeps it until it commits.** So there is one writer at a time for each feed, and numbers become visible in order. With an ordinary sequence, change 8
  could be visible before change 7, and a phone that asked in between would never get 7. Never write a `rev` in another way than through `FeedService.write` or `PortfolioWriteService.write`.
- **A reader asks for the last number first, and then for nothing newer than that.** Then it doesn't matter that it needs several queries.
- The number is only raised if something was written (`Change.revision` was asked for).
- **A portfolio's writer locks the user's row before it reads anything it decides on**, so no entity may be loaded before `PortfolioWriteService.write`. Who takes several locks takes them in this order: `server_state`, `feed`, the user, `portfolio_value_work`.
  Who takes several users, or several rows of `portfolio_value_work`, takes them in the order of the users' ids (`writeBoth`, `lockAllInOrder`).
- A sync is taken in by `PortfolioChangeIntakeService`: first in memory (`CopiesInRequest`), then each row is written once. A bad change is refused by itself.
- A row has only its last change. A phone that was away for a year gets each card once, not every change.
- **The epoch** is a random text in `server_state` and in every cursor. A new one makes all cursors useless, which is needed after a restore: the numbers then begin again from an earlier place, and would be
  given out a second time.
- Removed cards, sets and copies stay as rows with a mark, so that phones can hear of it.

### Moving a portfolio

`PortfolioMoveService` does it all in one transaction, with both users locked, so a sync comes before or after it. The database copies the rows, and nothing is loaded. Why it is like this, and what happens to a device that was offline, is in
[DECISIONS.md](DECISIONS.md#moving-a-portfolio).

- **`removed_at` = 0 (`MOVED_AWAY`) is a copy that another user has now.** `CopiesInRequest.apply` stops everything a device sends about it, and puts it in `removed` of that answer. Anything new that writes copies has to do the same, and anything that counts them has to leave these out.
- The same id can be in several portfolios, but **at most one of them has it without `removed_at`**, as far as moves go. Moving back writes over the mark.
- Both users' copies get their user's next number, so all devices hear of it as of any other change. No cursor expires.
- Both are marked to have all their days worked out again.
- **A move must not depend on what the database last counted.** A user's rows may be newer than that, and then it took more than ten minutes to match copies with what they were. `matchWithoutComparingAll` turns that way of doing it off for the transaction, and `ManyCopies` in the
  test fails without it.

**Prices**: `price_point` has all days. `price_series` has the latest, and only gets a new `rev` when an amount changes, not because it is another day.

**Cards are stored as the JSON that was delivered** (`body`), and answers are that text put together, with the corrections of an administrator applied where there are any (see below). It makes answers fast, comparing simple, and a new field needs no migration. What the server
itself needs to search by has a column. The order of fields in the text must stay the same: if it changes, every card counts as changed at the next delivery.

## Corrections of single cards

An administrator can correct a single card on its page in the backoffice: the name, the number and the printed number, the rarity, the illustrator, the category, and the versions, only by adding one. Why it is like this is in [DECISIONS.md](DECISIONS.md#corrections-of-single-cards).

- **`card.body` stays what was delivered.** A correction is kept beside it, field by field, in `card_correction`: one row per corrected card, with the corrected fields as JSON, who made each and when, and what the source said for it then. A delivery compares and writes what was delivered, and `GET /ingest/cards` gives it, so the import sees no difference and does not deliver the same cards again.
- **What the app, the search, the pages and the judging of scans get is the delivered body with the corrections applied**, computed when the card is read. `CardCorrectionService` does it, with one question for all the cards of a page or a chunk of a delivery, so deliveries stay quick.
- **What the source said is kept with each correction.** When the source now says something else, and not the same as the correction, the card's page says so with both values, and the list of corrected cards shows it and can find those cards. The starting point of a correction is what the page showed the source said when it was made or last saved, so a change that came in while the page was open still gives a notice. Saving the page as it is shown makes the notice go away: that is how an administrator says "keep my correction" without changing a value. For an added version, only a change in which versions the source has gives a notice, not their order.
- **Every change goes through `FeedService.write`**, a correction like a delivery: the lock is taken before the card is read, so a correction and a delivery at the same moment cannot undo each other. A number is given out only when the card the phones get changes: taking back a correction that the source agrees with, or saving again without changing a value, writes the row but gives out no number, and no phone hears of anything.
- **`card_index` follows the corrected name and number.** It is written from the body with the corrections applied, at a correction and at a delivery, and the check at each start applies them too.
- **The form carries the values as the page showed them.** A field that was not touched follows the deliveries, so a delivery that came in while the page was open is not undone by a stale value, and saving without changing anything writes nothing and raises no number. What the page showed the source said goes back with the form too, for each field and for the versions, and becomes the starting point of the corrections that are kept or made. A form that another administrator has overtaken is refused, and the page shows what they did.
- **A removed card is not correctable.** Its page shows the corrections it has and why there is no form, and a posted form is refused. The corrections stay, and hold if the card is delivered again.
- **One can go back to an image from before this, with one limit.** It ignores `card_correction` and works on as before: the app and the search show what was delivered while it runs, and the corrections are there again when one goes forward. The migration only adds the table. The limit: a phone that first gets a card while the old image runs keeps what was delivered, because going forward doesn't raise the card's number, so it never hears of the correction. "Fetch everything again" on the maintenance page is the way out: it expires every cursor, each app begins again without one, and gets the corrected cards.

## Fingerprints for the scanner

`card_fingerprint` has a row for each method and card, with all the card has: the fingerprints one after the other, and the checksums of the pictures they were made from. Why it is like this is in [DECISIONS.md](DECISIONS.md#fingerprints),
and how they are delivered and fetched in [API.md](API.md#fingerprints).

- **Two methods never meet.** Every query has `method = `, and a cursor is only good for one. Fingerprints made in two ways look alike and give wrong cards, so nothing may ever read them together.
- **They follow neither the card nor its picture.** A card that is removed or gets another picture keeps its fingerprints until the program that delivers says something else. So nothing here has to be told when a card changes.
- **A row stays when its card no longer has any**, with `amount` 0, so that phones hear of it.
- **They are large**, so a delivery looks at 100 at a time (`linesAtOnce`), and an answer has 1,000 cards at most. Don't read `content` where only the number is needed: it is stored beside the row, and what isn't read costs nothing.
- **`PackedJsonWriter` compresses the answer**, and not Tomcat, which takes four times as long for the same size.
- **To add a method**: put it last in `FingerprintMethod` with its size, and in `FingerprintMethod` in `api/openapi.yaml` with what it means. No migration. Then the program that delivers can send them, beside the old ones, and an app that needs them can be released
  once they are there. The backoffice counts those of the last one in the list, so it shows how far that is.
- **To take an old one away**, when no app that uses it is left: remove it in both places, and add a migration with `DELETE FROM card_fingerprint WHERE method = '...';`. Phones that still ask get a 404 and keep what they have. Until then it takes as much room as
  the new one.

## The value of each day

`portfolio_value` has a row for each user, source, currency and day. It is made from the copies and `price_point`, so it can always be made again. What was chosen, and why, is in
[DECISIONS.md](DECISIONS.md#the-value-of-each-day).

1. **Whoever changes something says which days it touches**, in the same transaction: `PortfolioValueMarkService.markPortfolio`, `markNewDay` and `markCards` write the first day in `portfolio_value_work`. So nothing is
   forgotten if the server stops, and the migration does the same for the portfolios that were there before.
2. **Then one thread works it out** (`PortfolioValueService` has it, `PortfolioValueCalculationService` does the work), one user at a time, from that day to the newest delivery. Neither a phone nor a delivery waits for it. It holds no lock while it reads. If the user was marked
   again meanwhile (`marks`), the result is thrown away and it begins again.
3. **Only days that became another get a new `rev`**, so the phones hear of nothing else. A day is never removed, as the phones wouldn't hear of it.

- It is all done twice, without and with the prices for graded copies: see [Prices for graded cards](#prices-for-graded-cards).
- Anything new that changes a copy or a price has to mark it too. Otherwise the days are wrong until something else touches them.
- `portfolio_copy_past` has what a copy was before each change, and goes along when a portfolio is moved. When it came and went is in `portfolio_copy`.
- **The points of each series are looked up over the primary key, one series at a time** (`SeriesPriceRepository`). With an ordinary list of series, the database can choose to go through all of `price_point`.
- A delivery marks twice, also after its transaction: a card that was being added at that very moment wasn't in any portfolio the first time.
- **What a copy is worth is in `CopyWorth.kt`.** The app has the same rule, and the two have to agree: see below for how it is changed.

## The price for a condition

A copy with a condition is worth a share of the usual price. **The shares are in one place: `CardCondition`**, beside each step. `calculateWorth` in `CopyWorth.kt` has the rest of the rule: the share is of `market`, each copy is
rounded up to a whole hundredth by itself, and a price with only `low`, a copy whose condition isn't set, or one that is graded, is as it is. Where the shares come from, and how far off they are, is in [DECISIONS.md](DECISIONS.md#the-price-for-a-condition).

- **Only what is worked out from a price follows the condition**: the value of each day, and what the backoffice says a portfolio is worth about. The price itself is saved, sent and shown as it was delivered.
- **The app gets the shares in every answer from `/portfolio/sync`** (`conditionShares`), and works out prices with them offline. So a change here needs no new version of the app.
- **To change a share**: change the number in `CardCondition`, and add a migration with `UPDATE portfolio_value_work SET from_day = 0, marks = marks + 1;`. The tests and kept answers that have the number say where else it is.
  All days are then worked out again after the server has started, also those from long ago, and the phones get the ones that became another. Until that is done, a phone can have the new shares and some old days.
  It holds nobody up: [MEASUREMENTS.md](MEASUREMENTS.md#when-the-rule-for-them-changes).
- **To change the rule itself**, such as the rounding: the app has it in its code, so versions that are out go on with the old one. The shares can be changed freely, the rule can't.
- **A new step needs a share**, or it doesn't compile.
- **One can go back to an image from before this**, as it ignores the later migration. It works out new days without the condition, and leaves the others. After going forward again those days stay wrong, as the migration has already run:
  run the statement above by hand and start the server again.

## The condition of a copy

**The server decides which conditions there are.** `CardCondition` (`portfolio.copy`) has the steps, the best first. The list in `api/openapi.yaml` is the same, and the app follows it. Not set is `null` in the code, and empty text in the
API and the database. Both `portfolio_copy` and `portfolio_copy_past` have a check that refuses anything else. Why is in [DECISIONS.md](DECISIONS.md#the-condition-of-a-copy).

- **To add a step**: put it in `CardCondition` and `api/openapi.yaml`, in its place by how worn it is, and make a migration that drops both checks and adds them again with the new code. `PortfolioSyncControllerTest` fails if the three differ.
  A code that is there is never changed or removed: it is on phones.
- **The server has the step before an app sends it.** Until then the change is refused, and the app goes back to what the server has.
- **Once a new step is in use, one can't go back to an image that doesn't know it**: it stops with an error when it reads such a copy, instead of saying that it isn't set and maybe saving that.

## The grading of a copy

**`GradingCompany` (`portfolio.grading`) has the companies, their grades, what a number looks like and the page where it can be looked up.** The app gets all of it in every answer from `/portfolio/sync` (`gradingCompanies`), and has no list of its own. What was found about
each company, and why it is like this, is in [DECISIONS.md](DECISIONS.md#graded-copies), and what an app does with it in [API.md](API.md#graded-copies).

- **A grading is one thing**, `Grading`: company, grade and number. It is always replaced as a whole. In `portfolio_copy` it is three columns, all empty for a copy that isn't graded.
- **A `change` without `grading` leaves it alone, and one with an empty company takes it away.** That is how an app that doesn't know about gradings can't lose one.
- **What is saved is text, and only what is sent is held against the list.** So a code that this version doesn't know, as after going back to an older image, is kept, given out, and counts as graded. The database only refuses half a grading.
- **`portfolio_copy_past` has the company and the grade, but not the number.** A change of only the number is a change that phones hear of, but not one that is remembered or that marks any days.
- **The number is never written anywhere but in its column and to its owner.** `toString` of what holds it leaves it out, no message has it, and the driver doesn't put values in its errors (`logServerErrorDetail`). The backoffice doesn't read it.
- **To add a company or a grade**: put it in `GradingCompany`, in its place, and look at the companies' own pages first. No migration, and no change to the contract. `kept/grading-companies.txt` and `PortfolioSyncControllerTest` have the list too, so that a code can't change by mistake.
- **To add a page**: somebody has to have seen it work, without an account. It goes in `page`, with `{number}` where the number goes.
- **A code is never changed, removed or used again.** It is on phones and in the database. Names, titles, pages and the order can be changed freely. A pattern may only become wider.
- **One can go back to an image from before this**, as it ignores the later migration and leaves the columns alone. It then refuses changes with a grading, takes the share for the condition from graded copies too, and doesn't remember the grading of a copy it changes. **Don't move a
  portfolio with that image**: the other user would get the cards without their gradings. After going forward again, the days that it worked out can be wrong: run
  `UPDATE portfolio_value_work SET from_day = 0, marks = marks + 1;` by hand and start the server again. What can't be put right is a graded copy that was changed meanwhile: it counts as not graded in the days before that change.

## Scans

What the scanner in the app answered, sent by users who said yes. How an app does it is in [API.md](API.md#what-came-of-scans), and why it is like this in [DECISIONS.md](DECISIONS.md#scans).

`scan_collection` has a row for each user who has sent something, `scan` what the scanner answered and what is known about it, and `scan_replay` what a version answered later for the saved picture. Each belongs to the one before it, and deleting a user deletes all.

- **A writer locks the user's row in `scan_collection`, and never the user's own row.** So sending scans can't hold up a portfolio. It takes no other lock. The number in the row is what makes a late message for deleted scans stop.
- **Each scan is read by itself** (`ScanReadingService`), so one that is wrong is refused by itself. `ScanChecks` has the form of every field. All of them have a short limit, so there is no room for text. No message or log has anything of what was sent.
- **What the scanner answered is written once.** Only `truth`, `right_card_id`, `revision` and what follows from them change, and only for a higher `revision`.
- **The judgement is saved with the scan** (`JudgementService`): the outcome, how alike, how far ahead, which card it was mixed up with, and which card it is counted under. So the pages only add up. **When a rule in it changes, the scans that are there keep the
  old one.** Judging them again would take a program that goes through them. Nobody has needed it.
- **`SamePictureService` says if two cards have the same picture.** It has to be the same rule as the scanner's own (`sharingArtwork` in the app). When that changes, change this too.
- **The limits that the page marks as those of now are in `LimitMeasure`**, copied from the app. When the app moves one, move it here.
- **Cleaning has a thread of its own**, and takes 500 at a time in a transaction each. It is started once an hour, and when a user has more than there is room for. A request waits for one such part at most, so a user can have a few too many for a moment.
- Rules, versions and kinds of devices that the server doesn't know are saved as they are, and the pages show their names.
- Moving a portfolio to another user doesn't move the scans. They are about who scanned, and not about the cards one has.
- **The pages are in `backoffice.scan`, and only count.** No query there reads a user, and no address has one. Two versions are compared by their replays of the same scans.
- **One can go back to an image from before this.** It ignores the three tables, and deleting a user there deletes the scans too. The app gets `404` meanwhile, and what was sent is there when one goes forward again. Nothing is cleaned until then.

## Prices for graded cards

`graded_price_series` and `graded_price_point` are as `price_series` and `price_point`, with a company and a grade. Why they are by themselves is in [DECISIONS.md](DECISIONS.md#prices-for-graded-cards), and what goes over the wire in
[API.md](API.md#prices-for-graded-copies).

- **Nothing that reads ordinary prices reads these**, and a delivery of them touches neither `price_source`, `price_series` nor the totals of each day. So no address from before, and no older version of the server, can give one out. Keep it so: anything new that reads them says `graded` in its name.
- **A delivery uses the same code as the ordinary ones** to compare and save. There is one difference: a new day is a change that phones hear of.
- **`GET /portfolio/graded-prices` has a cursor made of two numbers**, the last one of the feed and the last one of the user's portfolio. A price comes when it is newer than the first, or when a copy of its card is newer than the second. That is how a card that was added today gets a price from last
  week. Both numbers are read before the rows. In the middle of several pages the cursor also has the two that the next round begins from, which are from before the first page. So what changes meanwhile comes in the next round.
- **Every query there is limited to the cards the user has.** What the sync and the backoffice get has a card, a version, a company and a grade, and no query for it gives a user or counts copies.
- **The value of each day is worked out in two ways in one go**: `portfolio_value` as it always was, and `portfolio_graded_value` with these prices, each with its own number in `portfolio_value_work` (`rev` and `graded_rev`). A graded price never raises the first one. A delivery marks the owners of the
  cards from its day on, with `markCards`, and days before that aren't touched.
- **`Holdings` keeps graded and other copies together where they have the same share**, as `portfolio_value` always did, and the graded ones once more beside it. Don't divide the first: `fromPrices` would become another for apps that are out.
- **One can go back to an image from before this.** It ignores the new tables and works out only `portfolio_value`. After going forward again, the days from meanwhile are missing in the other one: run `UPDATE portfolio_value_work SET from_day = 0, marks = marks + 1;` by hand and start the server again.

## The totals of prices for each day

`price_day` has a row for each source, currency, language and day: how many prices, what they add up to, and how they compare with the last day before that had any. `price_jump` has the prices that look like faults. Only the
backoffice reads them, and the app hears nothing of it. `price.statistics` makes both: `PriceDayService` says when, and `PriceDayCalculationService` works a day out. Why, and what the numbers mean, is in [DECISIONS.md](DECISIONS.md#pages-about-prices).

1. **Whoever changes prices, or removes a card or brings it back, marks the days** in the same transaction, in `price_day_work`. So nothing is forgotten if the server stops.
2. **Then one thread works each day out from all its prices**, the first day first. It never adds to what was there, so it doesn't matter in which order days come, or how often. If the day was marked again meanwhile (`marks`), the result is
   thrown away. A day whose prices changed has the next one done again as well, since that is compared with it (`follow`).
3. **It can't stay wrong.** At the start and once an hour, `check` adds days that nobody marked, and has a 24th of all days worked out again. So each is done about once a day, and is also right after a restore, after an older version has been
   running, and after a mistake here.

- After an update the days that are there already are filled in by themselves, in the same way. It rests after each day for as long as the day took. If the server is restarted, it goes on where it was.
- **`price_point_day` is the index that lets one day be read** without the rest. Never ask `price_point` for something without a series or a day.
- Anything new that changes a price or whether a card counts has to call `PriceDayMarkService`. If it doesn't, the totals are wrong for up to a day.
- **When a rule in it changes**, such as what looks like a fault: add a migration with `UPDATE price_day_work SET todo = TRUE, marks = marks + 1;`. Otherwise it takes a day before all days follow it.

## Backoffice pages

Pages are made on the server with Thymeleaf (`templates/backoffice`), without JavaScript, with one style sheet of our own. How to add one, and how to test it, is written at `Backoffice` in the tests.

- **A page never loads everything into memory, or holds up the app.** The database counts, and long lists are shown a page at a time (`Paging` and `pager.html`). Reading has no transaction.
- **`price_point` is never gone through.** One day of it can be read, over the index `price_point_day`. Its rows are counted up to 200,000, and above that guessed from what the database knows about the table (`OverviewPageService.countHistory`).
- `last_delivery` says when each kind was last saved, also when nothing in it was new. `DeliveryRecordService` writes it.
- What the overview calls wrong is in `ServerProblems`. Cards are delivered by hand now and then, so old cards aren't.
- **The pages about cards are in `backoffice.card`, and those about what is missing in `backoffice.missing`.** What both show is in `backoffice`: `CatalogStatisticsService` (sets, with what there is of their cards), `CardRowService` (lines of cards)
  and `PriceConditions` (the JPQL for "has a price" and "has had one"). Nothing that is counted is stored. Whether a card has a price comes from `price_series`, which has the latest of each. Why, and what "missing" means, is in
  [DECISIONS.md](DECISIONS.md#pages-about-cards).
- **`/backoffice/missing/graded` is the only one that reads portfolios**, through `GradedCardService`, which gives a card, a version, a company and a grade, and nothing else. It never shows who or how many.
- **Only the counting over all cards is SQL** (`CatalogStatisticsRepository`), and the lists are JPQL. The search is built with JPA's criteria (`CardSearchRepository`), as the number of words differs.
  `HAS_HAD_PRICE` is `IN` and not `EXISTS` on purpose: with `EXISTS` the list of cards without a price took several times as long.
- **`card_index` has what is inside a card's JSON and has to be searched or counted**: names without accents and capitals, and the number. `CardIndexService` writes it with the card, from the body with any corrections applied, and compares all of it with the cards each time the server starts.
  To change what is in it, change `CardIndexService.indexCard`: the next start does the rest, without a migration. Nothing the app gets comes from it.
- Addresses are made in `PageAddresses` (`to` on the pages), because an id can have nearly any character in it. Links to choose, sort and turn the page are ordinary links, so that every page can be bookmarked.
- **The days of the pages about prices are read by `PriceTotalsService`**, and which of them stand out is judged by `PriceDayRule`.
  The first page uses them too, so they are in `backoffice`, as is `CardPriceService` for a single card. The largest changes and what looks like a fault are queries in `backoffice.price`. Two sources or currencies are never added together: a page shows one `Origin` at a time.
- **Charts are SVG in the page**, drawn by `Chart` and shown with `chart.html`. The picture is stretched to the width, and the amounts and days are ordinary text beside it. The browser is told to use no style from the page itself, so what lines look like is in
  `style.css`, where they differ in more than colour. Days are joined only when they follow each other. Whoever uses a chart shows the numbers as text too.
- In Thymeleaf, `th:replace` goes before `th:if` on the same tag. Put the condition on a `th:block` around it.
- **Pictures have an address of their own under `/backoffice`**, since a browser has the cookie and not the app's key. `ImageSender` sends them for both, and the rule in `SecurityConfiguration` for all of `/backoffice` is what guards them.
- **What the pages about users show is put together in `UserPageService`** (`backoffice.user`). It counts portfolios through `portfolio.copy` and `portfolio.change`, which only read. `PortfolioNumbers` decides what may be said about a portfolio. A page never shows its exact value, or anything about a single card. Why is in [DECISIONS.md](DECISIONS.md#pages-about-users-keys-and-deliveries).
- **A page changes something only through the service that the API uses too**, and then sends the browser on (`Notice`), so that loading the page again doesn't do it again. What can't be undone has a page of its own that asks first.
  The service calls `requireAdministrator` first and `recordAction` when it is done, and something new has a name in `AdministratorActionType`.
- **`DeliveryRecordService` writes a saved delivery in its own transaction**, and one where nothing was saved afterwards. Pictures and fingerprints are added to the row of the request before, so an import is one row. It must never make a delivery fail.
- A file for a spreadsheet is made with `Csv`, a line at a time. It makes text that looks like a formula harmless.

## Exchange rates

`exchange_rate` has a row for each day, with the rates as the app gets them. Why it is like this is in [DECISIONS.md](DECISIONS.md#exchange-rates).

- **`ExchangeRateScheduler` looks at the clock every 10 minutes, and asks only when a new day should be there**: after 16:15 in Frankfurt on a day the banks are open. If it isn't, it asks again after 1, 2, 4, 8 and then every 12 hours. So it is
  mostly one request a day, and none on a weekend.
- **The file has the last 90 days.** So the days when the server was off are filled in, and a day that the bank corrected comes again. After more than 90 days off, some days stay empty.
- **`RateJudge` is where strange answers stop.** The bank never changes a day once the next one is out. So only the newest day we have can be replaced, and a file that disagrees about an older one isn't used.
  A day where a currency is missing, or a rate has moved more than 10%, waits until the next day says the same.
- The rates touch nothing else. No price, value or portfolio is changed by them, and nobody waits for them.
- `source` and `base` are the same for all rows, so they are in the code (`ExchangeRatesResponse`) and not in the table.

## Room for what is coming

- **Japanese and Chinese cards**: the language is in every id and row, and sets and cards have `names` for other languages. Nothing is known about any source; references are only stored.
- **Real prices for each condition** would be a new column in `price_series`, used instead of the share where there is one.
- **Trade mode**: a trade is one request to `/portfolio/sync`.
- **More sources of prices**: `source` and `currency` are part of what a price is for.
- **Other ways to sign in**: add to `signin`; a session is the same however it began.

## Security

- `SecurityConfiguration`: what isn't mentioned is refused. A sync key can only deliver. Every statement about a portfolio has `user_id = ?`, from the session and never from the request.
- An administrator can't read a portfolio through the API. But they can give a user a new password and sign in as them, and whoever runs the server can read the database. Don't promise more than that.
- **What not even an administrator can do is in `UserAdministrationService` and `UserService.findReasonToKeep`**: turn off or delete themselves, or remove the last administrator or the last one with a password. `AdministrationService.requireAdministrator` lets one administrator act at a time, and looks
  again whether they still are one. It takes the lock on `server_state` before anything else; a delivery takes that on its feed. Don't take both in the other order, nor touch `app_user` before it.
- **Text from elsewhere that is kept or shown to administrators goes through `safeText`**: it takes out keys, emails and what can't be seen, and has a longest length.
- Sessions and keys are random and stored as SHA-256. Passwords are Argon2id, at most two at a time because each takes 19 MB.
- **Scans are the user's own**: every statement that isn't about totals has the user from the session. The backoffice shows no name with them, but whoever runs the server can read the database, as with portfolios.
- Limits on attempts are in memory (`AttemptLimitService`), which is right as long as there is one server. An address's own limit comes first, so that one address can't lock somebody else out.
- What a caller can make the server do is limited too: the size of requests, lines, files, pictures and answers, and only one picture is unpacked at a time. The server has 224 MB for all its data, and
  stops if it runs out. Think of that when something new comes from outside.
- What lasts needs the password again: a new password, a new way to sign in, deleting the user.
- The log has the kind of address, the status and the time, never ids, names, keys or IP addresses. `route()` is why. Don't log a request's own address.
- Providers: the steps, and what protects each of them, are described at `ProviderSignInService`.
- Groups: `ProviderGroupService` says what they mean, and `MembershipService` how long that lasts. Every request with a person's key asks for it in `SessionRepository.findUsableSession`.
- **`MembershipCheckService` asks the provider again while the app is in use**, beside the request. A refresh token is good for one use, so `SessionTokenService.takeToken` lets one ask at a time, and the next token is saved before the answer is believed. Nothing is held while the provider
  is asked: no transaction and no connection. `SealedTokens` says how the token is locked. When a session gets another key, `next_token_key` has to follow `next_hash` in every statement.
- **`ProfilePicture` is what a provider said about a picture**: `null` means that it couldn't say, and one without an `address` that there is none. Don't mix them up, or a provider with trouble takes the picture away. The address is personal: it is in
  `AccountResponse` and nowhere else, and never in the log. Why is in [DECISIONS.md](DECISIONS.md#the-users-picture).
- **The backoffice has rules of its own in `SecurityConfiguration`**, before those of the API. It looks only at its cookie, and the API only at the `Authorization` header. A page under `/backoffice` needs an administrator without anything
  being written for it. What changes something is a `POST` from a form with `th:action`, which gets the token by itself; a `GET` never changes anything.

## Development

Needs only Docker and a JDK to start Gradle with (17 or newer); Gradle gets Java 25 itself.

| Command | What it does |
|---|---|
| `./gradlew test` | All tests, with a PostgreSQL in a container that comes and goes by itself |
| `./gradlew testPostgres` | The same, by the name GitHub calls it |
| `./gradlew test --tests '*Portfolio*'` | Some of them |
| `./gradlew contractTest` | The tests that hold the API and the database still, on the program from this checkout |
| `./gradlew contractTest -PcontractImage=ghcr.io/frankbille/kortopia-server:latest` | The same on a published image |
| `./gradlew writeKeptAnswers` | Writes what they compare with again. `--tests '*Card*'` does it for some of them |
| `./gradlew bootRun` | Starts the server, with a database and an administrator in the settings: see README |
| `docker build -t ghcr.io/frankbille/kortopia-server:try .` | The image. `KORTOPIA_VERSION=try docker compose up -d` starts it |
| `scripts/smoke.py http://localhost:8080` | Goes through a running server from outside |
| `scripts/measure.py ghcr.io/frankbille/kortopia-server:try` | Measures it with a year of generated data |
| `scripts/measure_fingerprints.py ghcr.io/frankbille/kortopia-server:try` | The same with 40,000 fingerprints, and with the memory limit on |
| `scripts/measure_move.py ghcr.io/frankbille/kortopia-server:try` | Moves the largest portfolio there can be to another user, back and there again |
| `scripts/measure_scans.py ghcr.io/frankbille/kortopia-server:try` | Sends 100,000 scans and opens the pages about them. With `--keep` it leaves the server running, to look at them |

**How the tests work**: `Server` starts the whole server, and `Client` talks to it over HTTP, as the app does. **Every answer is checked against the contract**, and one that has a field or a status that isn't
written down fails the test. `ContractTest` checks that the addresses are the same on both sides. So change `api/openapi.yaml` first. What the app gets must stay open for new fields: `ContractTest` fails if a type in an answer says `additionalProperties: false`, as a generated client would then refuse a newer server. Time stands still in the tests until they move it (`TestClock`). **No test uses the internet**: fetching exchange rates is turned off for all of them in `src/test/resources/config`, and those that are about it have a source of their own (`FakeBank`).

**The contract tests** (`src/contractTest`) hold still what phones, the program that delivers and the next version of the server rely on. They know nothing of the code: the build gives them no class from `src/main`.
They get the finished program, start it with settings, a PostgreSQL and a data folder as a user does, and use only HTTP and SQL. So they stay the same when all of the code becomes another.

- `kept/answers` has a readable file for each answer: what was asked, the status, the headers and every field. `Disguise` hides only what is new each time. `ContractCoverageTest` fails when an operation, a status or a code
  has no file.
- `kept/access.txt` says who may do what, `kept/database.txt` how the tables are, and `kept/rows.txt` what is in them after everything has been done once.
- `UpgradeTest` fills a server of the version before the rewrite, whose image is fixed by its checksum in `ServerProgram`, and starts the new version on the same database and folder. Nobody may notice.
- `together` has phones that sync while everything changes, and several who ask for the same thing at the same moment.
- `running` starts servers with every setting in the README, with unsafe ones, without a database, and stops them in the middle of something. `SettingsAreTestedTest` fails when a setting in the README has no test.
- `PretendProvider` and `PretendBank` stand in for the sign-in provider and the bank.

When one fails, the message says which line of which file is another. If the change is meant, write the files again, read the difference, and explain it in the pull request.
A new migration has to be written into `kept/database.txt` in the same way, and is held from then on.

GitHub (`.github/workflows/build.yml`) runs all tests and the contract tests, builds the image on both platforms and runs `smoke.py` against it with an empty database. On `main` and for version tags the
images that were tried are then published. Pull requests do everything but publish.

After a push to `main`, the job `deploy` asks Coolify to start the new `latest`, and waits until `/api/v1/server` has this commit in `version`. A newer commit is fine too. One push to `main` is finished before
the next one starts, so they can't overtake each other, and an old run that is started again leaves a newer server alone. The job writes no addresses, as its log is public. How to set it up is in the README.

**A release**: push a tag such as `v1.2.3`.

## Pitfalls

- **A write transaction must never wait for the network or for an upload.** Others wait for what it has locked.
- `batchUpdate` turns many inserts into one, so the same key can't be in a batch twice.
- Give the types to `batchUpdate` when a value may be null. Otherwise the driver asks the database for each one.
- **Settings as environment variables**: a dash becomes an underscore, except in what comes after a provider's name, which has none: `KORTOPIA_OIDC_MAIN_CLIENTID`.
- A card id can have a `%` in it, so `%25` in an address is allowed. An id must never be part of a file's name.
- A migration that has been released is never edited. Add a new one. The first ones say that they are for SQLite too: that is history.
- **Two pull requests that are open at the same time need different numbers for their migrations**, and may be merged in any order. So Flyway also runs one with a lower number than the last (`out-of-order`), and a migration
  may only need those that are on `main` already.
  But an image that has the higher number and not the lower one then doesn't start on that database (`Detected applied migration not resolved locally`), so going back is harder. If it can still be changed, give the one that comes last the highest number.
  That is why there is no number 3.
- Kotlin's version follows Spring Boot's. Renovate updates Spring Boot but not Kotlin, so that is done by hand afterwards.
- Spring Boot's own user with a password in the log is turned off in `Application`. Keep it so.

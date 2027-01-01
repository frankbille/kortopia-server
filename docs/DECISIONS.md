# Decisions

What was chosen for the first version, why, and what was turned down. Looked up on 28 December 2026. Change a decision by changing this file
in the same pull request.

## In short

| Question | Choice | The reason in one line |
|---|---|---|
| Platform | Kotlin, Spring Boot 4.2, Java 25 | The owner knows it, and sign-in, migrations and the database come ready and maintained |
| App to server | Our own small sync over plain HTTP and JSON, described in OpenAPI | The speed comes from a local copy and "what changed since", not from a query language |
| Database | PostgreSQL 18, and no other | Better bulk updates than MySQL. A second one costs in every query |
| Images | A folder on a volume | Simple, and easy to back up. The code has one small place to change for S3 later |
| Fingerprints | In the database, and sent as JSON like the rest | Always in step with their place in the feed, and gzip takes away what text adds |
| Old prices | One row per card, version, source and day | About 1 GB a year, and 2 GB with all languages and two sources. Simple beats clever |
| Portfolio | One row per physical copy, with an id made on the phone | Two phones can't lose or double a card, and a copy can get a condition later |
| Price for a condition | A fixed share of the usual price for each step | Nobody gives prices by condition away, and this is close for most cards |
| Graded copies | One field with company, grade and number, and the list of companies in every answer to a sync | A new company needs no new app, and an old app can't lose a grading |
| Prices for graded cards | In tables and at addresses of their own, and only for the cards a user has | No app that is out can take one for an ordinary price, and nobody sees what others have graded |
| Scans | Each has an id and a revision from the phone, and is judged when it arrives | It can be sent twice, late and in any order, and 100,000 of them can be counted in a moment |
| Exchange rates | The server fetches the European Central Bank's, once a day | Free and without a key, and a server has them without another program |
| Sign-in | Our own sessions, stored hashed. OIDC goes through the server | A session can be ended at once, and the app needs no knowledge of the provider |
| Reading cards | You must sign in, unless a setting says otherwise | The code is public, the content belongs to others |
| Corrections of cards | Kept beside what was delivered, field by field, and applied when the card is given out | A delivery must not undo them, and the import must see no difference |

## Platform: Kotlin with Spring Boot

Spring Boot 4.2.1 with Kotlin 2.4 (the version it manages) and Java 25. Free support for 4.2 ends 31 December 2027, and a new version comes every
half year. Java 25 from Temurin is supported until at least September 2033.

| | Spring Boot 4.2 | Ktor 3.6 | Go 1.27 |
|---|---|---|---|
| Start | 2 to 4 s | Faster, but no trustworthy measurement was found | Under a second |
| Memory | About 190 MB for a small app, more with a database | Less, same remark | 10 to 50 MB |
| Password hashing, limits, headers | Ready | Our own code | Our own code and libraries |
| OIDC | Ready, long in use | New, and marked experimental | A good library |
| Migrations, connection pool, health, settings | Ready | Put together by hand | Put together by hand |
| The owner knows it | Yes | Kotlin, yes | No |

- **Why**: this server is mostly sign-in, SQL and JSON. Everything that is dangerous to write yourself is ready in Spring, and one person has to
  look after it. The price is memory. What it really uses is measured in [MEASUREMENTS.md](MEASUREMENTS.md).
- **Ktor** saves some memory, but moves security and OIDC into our own code.
- **Go** is best on memory and start time by far. It would be right if the server had to run on a very small machine.
- **Java's AOT cache** was tried. It isn't worth it, see [MEASUREMENTS.md](MEASUREMENTS.md).
- **GraalVM native** starts in a tenth of a second, but builds slowly and breaks in its own ways.
- **Spring Data JPA for nearly everything, and SQL where very many rows are written or counted.** At first all of it was SQL, over 200 statements. Most of them read or
  changed a few rows, and JPA does that with less code and fewer mistakes. See [Data](#data-jpa-and-where-it-isnt-used).

Links: [Spring Boot versions](https://endoflife.date/spring-boot), [system requirements](https://docs.spring.io/spring-boot/system-requirements.html),
[Temurin support](https://adoptium.net/support), [start and memory, measured by others](https://ankurm.com/spring-boot-jdk-aot-cache-jep-514-515-startup-benchmarks/),
[Ktor releases](https://ktor.io/docs/releases.html), [Ktor OIDC](https://ktor.io/docs/server-oidc.html), [Go releases](https://go.dev/doc/devel/release).

## How the app talks to the server

**Our own sync over plain HTTP.** Three ideas do the work:

1. **What changed since last time.** Every change gets the next number in a row. The app keeps the last one it saw (a "cursor") and asks for
   what came after. Nothing new is an answer of a few bytes.
2. **Whole sets that can be cached.** A set is one compressed answer with an ETag. Asking again costs almost nothing.
3. **A queue on the phone.** Changes to the portfolio are saved on the phone first and sent when there is a connection. Each has its own id, so
   sending it twice does nothing.

The view to be tested was that Linear is fast because of the local copy, and not because of its query language. **It holds.** Linear describes a
full first load into a local database, a number for the last change seen, and a queue of its own changes. GraphQL isn't what makes it fast.

| | Swift | Offline and "what changed" | What it costs |
|---|---|---|---|
| **Our own over HTTP** (chosen) | URLSession, or a client generated from the contract | Exactly what is needed | We own the code, a few hundred lines on each side |
| GraphQL | Apollo iOS 2.6, good | Has a cache, but no queue of changes and no "changes since" | We would build the same sync on top of it, and lose ordinary HTTP caching |
| gRPC / Connect | grpc-swift 2 and connect-swift, good | None | Smaller messages, but harder to look at and to cache. Connect has no Kotlin server |
| PowerSync | Official and mature | Good | One more service and its storage. Brings its own SQLite, and the support for GRDB, which the app uses, is alpha |
| ElectricSQL | No official client | Reading only | We would write the Swift client and all writing |
| Zero | None | Refuses writes while offline | Out |
| Turso sync | Only an old alpha | Last one wins | Its own sync server is for development only |
| Jazz, Syncular | Experimental, or before 1.0 | Good on paper | Needs a server in TypeScript |
| Couchbase Lite | Mature | Good | A heavy server, and parts of it aren't open source |
| SQLiteData | Built on GRDB | Good | Only through Apple's CloudKit |
| Realm | - | - | Its sync closed in September 2025 |

- **Why not a ready-made engine**: PowerSync is the only one that fits at all. It solves the hard case, where many people edit the same data.
  Here one user has a few thousand rows, and the rest is only read. That doesn't pay for another service to run and update.
- **Is there something newer and better than GraphQL?** For this job, yes: sync engines. But not one that is ready for Swift with your own small
  server. If that changes, the data model here fits one: rows with ids made on the phone, and changes in order.
- **JSON with gzip**, not a binary format. The sizes are in [MEASUREMENTS.md](MEASUREMENTS.md). Everyone can read it with `curl`.
- **iOS decides when an app may work in the background**, for about 30 seconds at a time, and never promises it. So a sync has to be short, and
  must be able to stop halfway and go on later. Cursors do that. The app should sync when it opens, and see the background as a bonus.
- Not built: pushing changes to an app that is open. Asking again when the app comes to the front is enough for a small group of users.

Links: [Linear on its sync](https://linear.app/now/rebuilding-delta-sync-read-path), [how it works, taken apart](https://github.com/wzhudev/reverse-linear-sync-engine),
[PowerSync and GRDB](https://docs.powersync.com/client-sdks/orms/swift/grdb.md), [running PowerSync](https://docs.powersync.com/maintenance-ops/self-hosting/coolify.md),
[ElectricSQL](https://electric-sql.com/docs/sync/api/http), [Zero offline](https://zero.rocicorp.dev/docs/connection),
[Turso sync](https://docs.turso.tech/sync/usage.md), [Jazz for Swift](https://github.com/garden-co/jazz-swift), [Syncular](https://github.com/syncular/syncular),
[Realm's end](https://www.mongodb.com/docs/atlas/device-sdks/deprecation/), [Connect](https://connectrpc.com/docs/introduction),
[Apollo iOS](https://github.com/apollographql/apollo-ios), [Swift client from OpenAPI](https://github.com/apple/swift-openapi-generator),
[work in the background](https://developer.apple.com/documentation/backgroundtasks/bgprocessingtask).

### The contract

[`api/openapi.yaml`](../api/openapi.yaml) is written by hand and is the truth. The tests check every answer of the server against it, and fail if one of them has
something the other doesn't.

**Old apps and a newer server**: the address has a version, `/api/v1`. Within a version we only add: new fields, new addresses, new optional
input. Nothing is renamed, removed or given another meaning. The app must ignore fields and values it doesn't know. What can't be done that way
becomes `/api/v2`, next to the old one, for as long as somebody has the old app.

## Database: PostgreSQL, and no other

- **PostgreSQL 18** (supported until November 2030). It can insert or update thousands of rows in one statement, and leave the ones that didn't
  change alone (`ON CONFLICT ... DO UPDATE ... WHERE`). **MySQL** has no `WHERE` there and can't return what it changed.
  PostgreSQL 19 came in November 2026. Flyway, which runs our migrations, is only confirmed up to 18, and nothing in 19 is needed here.
- **SQLite** could be used instead at first, to get started without a database server. That was taken out. Everything had to be written so that both
  understood it and be tested twice, and the compose file starts a PostgreSQL by itself anyway. Without a database in the settings the server
  doesn't start, and says what is missing.

The tables still look like that: times and days are whole numbers (milliseconds and days since 1970), structures are JSON in a text column, and ids are
made by the program. It works well, and changing it would mean rewriting everybody's data for nothing.

Links: [PostgreSQL versions](https://endoflife.date/postgresql), [MySQL insert or update](https://dev.mysql.com/doc/refman/9.7/en/insert-on-duplicate.html),
[what Flyway supports](https://documentation.red-gate.com/fd/supported-databases-and-versions-143754067.html).

### Data: JPA, and where it isn't used

A repository has names like `findByIdAndIsRemovedFalse`, and a query in JPQL where a name isn't enough. A few classes have SQL, and `ArchitectureTest` has the list of them:
writing up to 500,000 prices in one delivery, and adding up all prices of a day. JPA would have to make an object for each row, and there the database is many times faster.

JPA costs a start that takes twice as long and 75 to 100 MB of memory, measured in [MEASUREMENTS.md](MEASUREMENTS.md#with-jpa). What it gives is less code, that looks like other programs.

What JPA offers and isn't used, because each of them hides when the database is asked, or what it is asked:

- **Relations between entities.** An entity has the id of the other one, and a query joins them. Then nothing is fetched by surprise, and nothing one by one.
- **Ids made by the database, and a version column.** The program makes the ids, as from the start. What only one may win (using a code, renewing a key) is one `UPDATE` or `DELETE`
  that has the old value in it, and says how many rows it met.
- **Keeping the session open while an answer is written** (`open-in-view`), and **making tables from the classes** (`ddl-auto`). Flyway's migrations are the only thing that changes a table.
- **Entities in answers.** What is sent has a class of its own, so a new column can't change the API.
- **SQL in annotations** (`@NativeQuery`). SQL is only in the classes made for it, where it can be found.

## What the real sources look like

Checked against TCGdex's repository and Cardmarket's price file of 28 December 2026. Only read, and deleted afterwards.

| | English and other Western | Asian (`data-asia`) |
|---|---|---|
| Cards, without the digital game | 21,541 | 18,797 |
| With a Cardmarket id | 20,745 (96%) | 11,257 (60%) |
| All its ids are in the price file | 20,742 | 11,257 |
| With a price | 20,739 | 11,246 |
| Price rows a day (a card's version with a price of its own) | about 32,000 | about 12,000 |

**The reference holds.** The price file has 81,950 products, 76,634 of them single cards; the rest are such as boxes. All amounts are in euro with two decimals.

What the sync and the data model have to handle:

- **The id is on the card, or on each of its versions.** 5,868 Western cards have it on the card, 15,091 on versions.
- **A product has two sets of prices**: the plain fields (`trend`, `low`...) and the same with `-holo`. For a card in normal and reverse, the plain
  ones are for normal and `-holo` is for reverse. That fits: of the products with both versions, 9,053 have both prices and 9 don't.
- **`-holo` doesn't mean holo.** A holo card has its price in the plain fields. The `-holo` fields then often hold a number too
  (3,302 products without a reverse version), and it is **not** a price for that card. Read it only for a reverse version.
- **0 means no price**, just like null. `trend` is 0 for 3,086 products and `trend-holo` for 41,897.
- **Versions share products.** On 9,160 Western cards at least two versions have the same id. For normal and reverse that is right. For others, such as
  first edition and shadowless, it means that nobody knows the difference: the app gives the price to the most ordinary version only.
- **Cards share products too**: 690 products are on more than one card, which looks like mistakes in the data.
- Cardmarket has **one price for all Western languages** of a card. A Japanese card is a product of its own.
- **Set ids aren't unique across languages.** `neo1` to `neo4` and `miscp` are both a Western and an Asian set, and 27 are if you ignore upper and lower case, such as `sv10`
  and `SV10`. 253 card ids are in both parts. So the language is part of every id, as in the app, and pictures aren't saved under names made of ids.
- Two ids have odd characters: `odd-!` and `odd-%3F`. They have to survive in an address.
- The app's card list has 375 different versions, so a version is a text and never a fixed list.

**So the sync decides which price belongs to which version**, and the server stores the answer: card, version, source, currency, day and amounts. The
rules are about TCGdex and Cardmarket, they will change, and another source has other ones. The server knows nothing about them.

The sync should keep the files it fetched. If a rule was wrong, the prices can then be worked out again and sent for those days.

## Prices over time

One row for each card, version, source, currency and day. Each has the ordinary price (`market`: Cardmarket's trend, TCGplayer's market price) and the
lowest offer (`low`), in whole cents. A price is never turned into another currency.

| | Rows a day | Rows a year |
|---|---|---|
| English, Cardmarket | 32,000 | 12 million |
| All languages, Cardmarket | 44,000 | 16 million |
| All languages, and a second source | about 80,000 | 29 million |

A row is small, because card, version, source and currency are in a list of their own and the row only has its number. It takes 67 bytes on the disk, and 7 more since there is an index on the day, see
[MEASUREMENTS.md](MEASUREMENTS.md): about 1 GB a year for English, and 2 GB for everything in the table.

- **Only storing changes** would save perhaps half. But then a missing row could mean "the same price" or "no delivery that day", and correcting one day would change
  the days after it. Not worth it.
- **A database for time series, or dividing the table up**: more to look after, and not needed for this size. Days older than some years can be
  thinned to one a week later, if it is ever needed.
- **Cardmarket's averages for 1, 7 and 30 days aren't stored.** They can be worked out from the days, and they change every day.

## Exchange rates

Looked up on 29 December 2026. The rates are the [euro reference rates](https://www.ecb.europa.eu/stats/policy_and_exchange_rates/euro_reference_exchange_rates/html/index.en.html) of the European Central Bank.

**The server fetches them itself.** The other way was that kortopia-sync delivers them, as it does with prices.

| | The server fetches (chosen) | kortopia-sync delivers |
|---|---|---|
| Who has rates | Every server | Only one with a sync |
| When | When the bank has published, in the afternoon | The sync runs at 7 in the morning, so it would need one more job |
| What has to be built | One small package | An address for delivering, checks on both sides, and a change in two repos that have to agree |
| What talks to the internet | The server, to one address that is written in the code | Only the sync, as today |

The last line is what speaks for the sync, and the reason for it to be a setting. What a source's data means otherwise belongs in the sync. But that is about which price belongs to which card, which takes many rules that change.
Here there is one file with a number for each currency. If it should move some day, `BankClient`, `BankCalendar` and `BankFileReader` are what to replace.

**What the bank allows, and when it publishes**

- "Users of this website may make free use of the information obtained directly from it", if it is accurate and the bank is named as the source ([terms](https://www.ecb.europa.eu/services/using-our-site/disclaimer/html/index.en.html)).
  If it is ever sold, buyers must be told that it is free there. So the answers say `source`, and the app has to show it.
- The rates are "for information purposes only", and using them for transactions is "strongly discouraged". Showing what a card is worth is information.
- No key and no account. The pages say nothing about how often one may ask, except that `robots.txt` has 5 seconds between two requests. We ask about once a day.
- New rates come "at around 16:00 CET every working day", except when the banks' payment system is closed: 1 January, Good Friday, Easter Monday, 1 May, 25 and 26 December. The files since 2010 fit that on every day.
- A rate can be corrected until the next working day's is published, and "under no circumstances" after that ([framework, section 6](https://www.ecb.europa.eu/stats/pdf/exchange/Frameworkfortheeuroforeignexchangereferencerates.en.pdf)).

**What is chosen**

- **It is on unless turned off** (`KORTOPIA_EXCHANGE_RATES`). It sends nothing but an ordinary request, so the bank sees the server's IP address, and that it is a Java program.
- **Always the file with 90 days** (68 KB), not the one with only the newest (1.5 KB). It fills holes and brings corrections without any code for it, and a new server has some months at once.
- **All currencies in the file are kept.** They come along anyway, and the app may offer more than three.
- **More than 10% in a day is strange, and so is a missing currency.** Such a day isn't refused for good, as both happen: 13 currencies have ended since 1999, and some have fallen that much, such as the Turkish lira. It waits for the next
  day to say the same, and until then the last rates stay. Without kroner or dollars a day is never used. Tried on all 7,166 days since 1999: 4 were left out, and on 32 evenings the rates were a day behind. The krone never moved more than 0.2% in a day.
- **They are read like prices**: signed in, or by everybody with `KORTOPIA_PUBLIC_CATALOG`.
- **An address of its own for each day's rates**, without a cursor. Only the newest day can change, so "from the newest I have" is enough to ask for.

Turned down: **the server converting prices** (they would no longer be what the source said, and the app couldn't change currency offline).
Other sources weren't looked into, as this one has what is needed.

## The portfolio

**One row for each physical copy**, and the phone makes its id. The app has one entry per card and version with a quantity today.

- **Two phones that add offline** make two ids, so both cards are there afterwards. Sending one again changes nothing, because the id is known.
- **Two phones that remove the same copy** remove it once. With a quantity, "3 becomes 2" from two phones can't be told from two cards removed.
- **Condition, trades and value per day fit**: copies of a card can have different conditions, a trade takes certain copies out, and since a copy
  knows when it came and went, the value on any day can be worked out from the prices. See below.
- **As it is on a phone today**: the server takes the app's entries as they are, and makes the copies itself, with ids worked out from the entry's id. So a
  phone can send its portfolio twice without getting it twice.
- A quantity is the number of copies. When the user goes from 3 to 2, the app says which copy goes: the newest, as it does today.

When the same copy is changed on two phones, the last change to reach the server wins, for each field on its own. A removed copy stays removed unless somebody
asks for it back.

Turned down: **one row with a quantity, and a list of plus and minus**. That also works, and is closer to the app today. But a condition would split the
rows, and "remove one" doesn't say which.

## Moving a portfolio

An administrator can move a whole portfolio to a user who has no cards, in the backoffice. How it is done is in [ARCHITECTURE.md](ARCHITECTURE.md#moving-a-portfolio).

**The copies keep their ids, and the first user keeps a row for each that says it was moved.** What a device sends about such a copy does nothing, and the answer says that the copy is gone.

| A device that was offline | What happens when it syncs |
|---|---|
| The first user's, with a card that was changed or removed there | The change is lost, and the card goes away on the device. The other user has it as it was when it was moved |
| The first user's, where a trade was undone | The cards that went out don't come back. Neither user gets them twice |
| The first user's, with a new card that was never sent | The card is the first user's |
| The first user's, whose cursor has expired, and which sends all it has | The same: only what the server never had is added |
| The other user's, with cards that haven't been sent | They are added beside those that were moved |
| Either's, when the portfolio was moved back meanwhile | It is as if nothing had happened, and what was waiting counts |

- **Why the same ids.** A device only knows a copy by its id. With the id kept, the server can tell a moved card from a new one, however long the device was away, and a portfolio that is moved back is the one it was, also to a device that never heard of it.
  With new ids, each move would leave a whole portfolio of old ones behind, and what waited on a device would be lost after moving back too.
- **Why a mark, and not just a removed copy.** A removed copy can be restored, which is how a trade is undone. A row that isn't there can be added. Only a row that says "moved" stops both.
- **The mark is the time 0 in `removed_at`.** No phone can send that time, so no row had it before. It needs no migration, an older version reads it as a copy that is removed, and such a copy counts in no day by itself. Turned down: **a column of its own**, which says it more clearly
  and is one more thing that has to agree with `removed_at`.
- **A change from the first user isn't passed on to the other.** A device would then write in a portfolio that isn't its user's, and that is never possible. So the page asks to let the devices sync first.
- **All of the history goes along**: what the cards were before, those that were removed, and with them the value of each day, which is worked out again for both. The graph is about the cards, and the first user would otherwise see what somebody else's cards were worth.
  The first user's days stay as rows with nothing in them, as a phone can't hear that a day is gone.
- **What the other user had before and removed counts in no day any more**, so that the value over time looks as it did for the first user. The cards can still be restored, and then count from when they were added. When they were removed is forgotten.
- **What stays with the first user**: the ids of the changes their devices have sent, and what a condition was before there was a list of them (`portfolio_condition_replaced`), which the program doesn't read.
- **Moved copies don't count towards the 200,000 that a portfolio can have**, or somebody whose large portfolio was moved couldn't add a card again.
- **One writes the name of the user who is to have the cards**, not of the one who has them: that is what was chosen, and somebody else would see them if it was wrong.
- **An administrator can move a portfolio to their own user.** They could already get in as anybody with a new password. It is in the list of what administrators did, with both names.
- **The version before this one can be started again on the same database**, and the devices go on syncing. It knows the mark only as a copy that is removed. So if the first user undoes an old trade while it runs, that card comes back to them, and both have it.
- **After a backup from before a move is put back**, the first user has the cards again on the server, and the other has them on the phone. See the README.

Turned down: **passing the user on with an `UPDATE` of the rows** (the first user's phones would hear of nothing, and send the cards again after `cursor_expired`), and **expiring the cursors of both** (then their devices send all they have, which is what has to be stopped).

## The condition of a copy

- **The server has the list, and every app follows it.** It was any text of up to 40 characters at first. Then a mistake in an app could save `near mint`, `NM` and `near-mint` for the same thing, and a price that follows the condition
  would take what it doesn't know as not set, without anybody noticing.
- **The steps are Cardmarket's seven**, as chosen in the app (frankbille/kortopia#18), where it says what was compared. The codes are those the app already sent.
- **Another text is refused, also when it is only written in another way.** An app has the list, so it is a mistake there, and it should be seen there.
- **The database refuses it too**, so that no later mistake in the server can save one.
- **Text from before the list**: a code in capitals, or with spaces or `_` instead of `-`, became that code, and anything else became not set. `NM` wasn't guessed at, because short forms don't mean the same on all scales: `LP` in America
  is about Cardmarket's `excellent`. What it was is kept in `portfolio_condition_replaced`, both for the copies and for what they were before, and the phones hear of the copies that changed.
- **Graded cards** aren't a step on this scale. They have a field of their own: see [below](#graded-copies).

Turned down: **an address that gives out the list**. An app needs a name and an explanation for each step, in its own languages, so a step it only gets the code of is no use to it.

## Graded copies

Looked up on 31 December 2026. A company judges a card, gives it a grade and seals it in a plastic case, a slab. How it is built is in [ARCHITECTURE.md](ARCHITECTURE.md#the-grading-of-a-copy).

**The companies.** PSA, CGC, BGS (Beckett), TAG, ACE and AP, in that order.

- PSA is the largest by far, and CGC the second. [Those](https://www.cllct.com/sports-collectibles/sports-cards/major-authenticators-graded-more-than-26-million-cards-in-2025) [who](https://pregradecards.com/blog/pokemon-card-grading-company-comparison-2026) write about the market agree on that, but not on the shares.
- BGS and TAG are the other two in [a Swedish guide](https://aquitaz.se/en/blogs/nyheter/graderingsguide-pokemonkort-psa-cgc-bgs-tillbehor) for collectors.
- ACE is British, and AP is German with [a site in Danish](https://www.apgrading.dk/) and more than 150,000 graded cards. We found no numbers for Denmark alone.

**What each of them gives**

| | Grades | More than one 10 | Without a grade | Number on the label | Read at |
|---|---|---|---|---|---|
| PSA | 1 to 10. Half ones from 1.5 to 8.5, and **no 9.5** | No | Authentic, Authentic Altered | 8 and 9 digits were seen, some with a zero in front. No rule is given | [1](https://www.rorzcards.com/the-psa-grading-scale-explained-everything-you-need-to-know/), [2](https://gamingotaku.com/psa-grading-explained/), [3](https://blakecrosley.com/blog/reading-a-graded-card-label) |
| CGC | 1 to 10, with all half ones from 1.5 to 9.5 | Pristine 10, Gem Mint 10, and Perfect 10 on old ones | Authentic, Authentic Altered | 10 digits [on most](https://boards.cgccomics.com/topic/91248-faq-%E2%80%93-what-is-a-certification-number/), 13 on the picture where one looks it up. No rule is given | [the scale](https://www.cgccards.com/card-grading/grading-scale/), [old grades](https://www.cgccards.com/about/help-center-faqs/about-cgc-cards/cgc-cards-merger/) |
| BGS | 1 to 10 in half steps | Black Label 10 and Pristine 10. Gem Mint is 9.5 | Authentic, Authentic Altered | Only digits. Nobody says how many | [1](https://theballersbank.com/blogs/news/beckett-grading-scale-explained), [2](https://www.fivecardguys.com/the-new-bgs-beckett-grading-scale/), [3](https://allvintagecards.com/authentic-card-grading/) |
| TAG | 1 to 10. Half ones to 8.5, and [no 9.5](https://help.taggrading.com/en/articles/6747645-why-is-there-no-9-5-on-the-tag-grading-scale) | Pristine 10 and Gem Mint 10 | [Authentic](https://help.taggrading.com/en/articles/8470881-does-tag-offer-authentic-only-encapsulation-without-grading). Altered cards get no slab | ["Typically 1 letter followed by 7 numbers"](https://taggrading.com/pages/tagd) | [the scale](https://taggrading.com/pages/scale) |
| ACE | 1 to 10, **only whole ones** | No | [Authentic](https://acegrading.com/submission-types). Altered cards get no slab | Digits: 5, with a zero in front, and 6 were seen. No rule is given | [the scale](https://acegrading.com/grading-scale) |
| AP | 1 to 10 in half steps | Perfect 10 and Gem Mint 10 | Authentic | [5 to 7 digits](https://check.apgrading.de/), as its own form says | [the standard](https://www.apgrading.net/card-grading-standard/) |

- **PSA's and Beckett's sites refuse to be read by a program**, so their scales come from others who write about them, and who agree with each other but for Beckett's lowest half grades: "1 to 10 in half points" is all that is said there.
- **A number belongs to one slab** at all of them, and each has a page to look it up on. No company checks that the slab in one's hand is the one with that number, and PSA warns of fakes with real numbers.
- **What is in the bar codes and QR codes** isn't written anywhere. What the companies say about where they lead is in [API.md](API.md#graded-copies).

**The page of a number.** Only those that somebody has seen work, not signed in, are in the list. All were tried with invented numbers, mostly only zeros. AP's was also tried with the number that its own page gives as an example.

| | What came |
|---|---|
| PSA, CGC, BGS, ACE | The owner opened them by hand. PSA has a page for the number, and says that it is deactivated on purpose. CGC and ACE looked it up and said that there is none. Beckett showed a card, and drops the zeros in front. Only `item_type=BGS` was tried, not Beckett's other labels |
| TAG | `tagd.co` is the address that TAG [says one can share](https://taggrading.com/pages/dig). It leads on to `my.taggrading.com`, which said that the card wasn't found |
| AP | "No certificate" for the invented number, and the certificate for the example |

**Why like this**

- **One field, and not three.** A grade says nothing without its company, and a number belongs to that very slab. If they were changed one by one, two devices could together make a PSA 9 with the number of a CGC slab. So the whole grading is one thing, and the last to arrive wins. If one device adds the number while another
  corrects the grade, one of the two has to be done again.
- **Left out means "not touched", and an empty company means "not graded".** An app from before gradings leaves it out, so nothing gets lost. `null` can't be the one that takes it away: many programs leave out what is `null`, and then the two would look the same. `{}` is refused, as it is most likely a mistake.
- **The list comes with `/portfolio/sync`**, as the shares for the conditions do. A copy with a company that is new to the app then always comes with the name of it, in one transaction. The other list, of conditions, isn't given out because an app has to explain each step in its own language. A grade needs none: it is shown as it is printed.
- **A grade's code is text**: `9`, `8.5`, `pristine-10`, `authentic`. A number couldn't hold two kinds of 10, or none at all. A company and a grade together are exactly one thing, and that is what [a price](#prices-for-graded-cards) is for.
- **The same words can be another grade.** `10` is always the one that the company calls Gem Mint, but Beckett's Gem Mint is `9.5`, and Beckett has no `10` without more words.
- **CGC's old labels**: a card that says Gem Mint 9.5 is a Gem Mint 10 today, and CGC shows it so when it is looked up. It is chosen as `10`. The `9.5` in the list is Mint+, which is another and lower grade, and the title says so. Perfect 10 isn't given any more, but CGC says that it keeps its status, so it has a code of its own.
- **We are generous with the number.** A real one that is refused can't be added at all, and a wrong one that is taken does little harm. So the shortest and longest are further out than what was seen, but for AP, where it is known. The pattern only becomes wider, or a number that is saved would suddenly be wrong.
- **The same number twice is taken**: refusing it would stop somebody who corrects two mixed up slabs, one at a time. The app warns.
- **A graded copy without a price for its company and grade counts with the whole ordinary price**, also when that is far off. **It counts so from the day it was graded, and the days before stay**, as with a condition: that is what the user saw then. The same when a grading is taken away.
- **The number isn't in what is remembered of a copy** (`portfolio_copy_past`), as no price depends on it, and there is then one place less that says who owns which slab.
- **The database doesn't have the list**, other than for the conditions. A code from a newer version must be possible to read after going back to an older one, and adding a company then takes no migration.

Turned down:

- **PCA and CCC**, the largest in France. PCA's site refuses to be read, and those who write about it don't agree on what its grades are called. CCC has [three kinds of 10](https://cccgrading.com/en/grading-scale), and one of them is written "9.5 / 10", which doesn't say what is on the label. A code can't be taken back, and either can be added
  when somebody in Denmark has one. **SGC** is about sports cards.
- **"Another company", with free text**: every price and every drawn slab would have to guess what was meant.
- **PSA's and ACE's marks for a single fault**, such as OC for a picture that isn't in the middle. They come beside the grade. That would be one more field in the grading, and can be added.
- **CGC's Authentic ART**, for cards that somebody has painted on.
- **An address of its own for the list**: one more request each time, or a list that is older than the copies.

## Prices for graded cards

Decided on 1 January 2027. The research is in [kortopia-sync](https://github.com/frankbille/kortopia-sync/blob/main/docs/graded-prices.md): a source with prices from real sales by company and grade, in US dollars, that allows 500 lookups a month.
How it is built is in [ARCHITECTURE.md](ARCHITECTURE.md#prices-for-graded-cards), and how it is used in [API.md](API.md#prices-for-graded-copies).

- **Only the price for that very company and grade.** The research compared them: a CGC 9 sold for about half of a PSA 9 of the same card. So without one, it is the ordinary price, as before, and never the price of a neighbour.
- **In tables and at addresses of their own.** An app that is out saves a price by card, version, source and currency, and draws all the days it gets as one line. One graded price among the ordinary ones would be shown as the price of any copy there, and a day in dollars would bend the line.
  Turned down: **two more columns in `price_series`**. Every query would have to leave them out, now and later, and an older version of the server that is put back would give them out as ordinary prices.
- **A user only gets the prices of the cards they have.** The server has such prices only for cards that somebody has as graded. If everybody got all of them, then each user of a small server could see what the others have graded, and so could anybody at all with
  `KORTOPIA_PUBLIC_CATALOG`. Who has what is never shown to others.
  - **What it costs**: in trade mode, a graded card that the other person gives has no price for its grade before it is in one's own portfolio. The app shows the ordinary price there, and has to say so. Little is lost: for most cards that come in there would be no price either way, as
    nobody here had them as graded.
  - **What it can't hide**: somebody who adds a card, and sees that it has such a price, knows that somebody has or had that card graded. They can try one card at a time. They don't see who or how many.
- **The list for the sync says what is needed and nothing else.** It is made for a program that asks a source on the internet about it. So it is ordered by card, and has no times and no numbers. Cards that the server doesn't know aren't in it, as no price could be delivered for them.
- **A new day is a change**, other than for ordinary prices. Those come every day, and one day is said for all of them. These are renewed every few days, each on its own day, and the app says which. They are few, so sending them again costs little.
- **The value of a day has two parts that are never added up here**, one in the currency of the ordinary prices and one in that of the graded ones. The server never converts a price, and the app has the rates and knows which currency the user wants. An app that asks as before gets the same as
  before, down to the cursor. Turned down: **converting to euro here** (the value would follow our rates and no longer be what the sources said), **days of their own for the dollars** (an app that is out would draw them into its line), and **a new field for all**
  (an app that is out would get days again that are the same to it).
- **Both ways of counting are stored**, as rows for each day. It is a few hundred rows a year for each user. The days that were there were copied, and not worked out again.
- **Each copy counts once.** If two sources have a price for it, the first by name is used. There is only one source today, so nobody has had to say which is better.
- **The backoffice says roughly what a portfolio is worth with ordinary prices only**, and says so. What the graded copies are worth would be about few cards, and an amount for few cards tells which ones they are.
- **The list of graded cards without a price says which cards, but not who has them or how many.** It is the only page that shows something of what is in the portfolios. The owner asked for it, to see what the source lacks.

## Scans

What the scanner in the app answered, and what was right, from users who said yes to sending it. The owner uses it to decide if a limit in the scanner should be moved. How it is built is in [ARCHITECTURE.md](ARCHITECTURE.md#scans), and what an app does in
[API.md](API.md#what-came-of-scans).

**What is taken in**

- **The phone names a scan and counts what is said about it.** The highest `revision` counts. Turned down: **the time on the phone** (clocks jump), **the last message to arrive** (messages overtake each other), and **sending each event by itself** (then all of them have to
  arrive before anything is known).
- **The whole scan is sent each time**, also when only the truth is new. It is less than 1 KB, and an answer never arrives before its scan.
- **What the scanner answered can't be changed.** It is what happened. A newer version's answer for the same picture is a replay, beside it.
- **Unknown is never right.** Most scans that nobody said anything about were probably right, but then the number would only show what we believe.
- **There is no field for a picture or for text.** A field that isn't in the contract refuses the scan, instead of being ignored: then a mistake in an app is found when it is made, and nothing is sent for long without anybody knowing.
- **Rules, versions, methods and kinds of devices have a form, and no list.** The app changes more often than the server.
- **A scan with a card that the server doesn't have is refused.** An id can have nearly any character in it, so one that is taken without a look would be a place for free text. It also couldn't be counted under a set, or shown. A card that was removed is still known. What is lost is
  a few scans of cards that the app got from somewhere else than this server.
- **A collection has a number**, which changes when the user deletes their scans. Turned down: **a time before which nothing is taken** (clocks again), and **remembering the ids of what was deleted** (then something would be left of it).
- **The scans aren't moved with a portfolio.** They are about who scanned.

**What is wrong**

- **Two cards with the same picture aren't mixed up.** The scanner saw the right picture, and only the number tells them apart. No limit for how alike two cards are can help. So they are counted by themselves, neither right nor wrong. Two cards have the same picture when one of these is true. It is the scanner's own rule, so that both mean the same by it:
  - they have the same name and the same printed number, or the same picture file;
  - their artwork is at least 0.90 alike;
  - they have the same name, and it is at least 0.80 alike, or 0.65 when both are marked as printed again. Not if they were drawn by two different people.
- **When the scanner asked, nothing was wrong**, whatever was chosen. The page has it by itself, with how often the most alike one was right.
- **Another number read** only counts when the right card is known and none of the numbers is the one on it.

**What the pages show**

- **Totals only.** No name is on them, and no way to choose a user, also when there is only one.
- **Each number says how many scans and different cards it is made from.** Below 30 scans or 10 different cards there is no percent, only the count. Forty scans of the same card say something about that card.
- **A limit is shown as what it would have cost**: for each step, the right answers that would have been lost, and the wrong ones that would have been stopped. Turned down: **one best limit**, as only the owner knows how many right ones a wrong one is worth.
- **Two versions are only compared by replays of the same scans.** People scan other cards with a new version, so the shares of two versions by themselves say nothing. The answer from the camera isn't used either, since it saw many frames and not only the saved one.
- They count when they are opened. It takes a quarter of a second with 100,000 scans, see [MEASUREMENTS.md](MEASUREMENTS.md#scans). Turned down: **totals that are kept up to date**, which would have to follow every correction and deletion.

**How long**

- **A year, and at most 10,000 for each user**, both in the settings. After a year the app and its cards are others. 10,000 is about 30 a day, and takes about 8 MB. The oldest go first.
- **Turned off for the whole server**, nothing is taken in and the app learns it before it asks the user. What is there stays until it is too old, and users can still delete it. Deleting it at once would mean that a mistake in a setting costs a year.

## The value of each day

The server works it out when prices arrive or a portfolio changes, and the app gets it like prices: what is new or changed since last time. [API.md](API.md#the-value-of-each-day) says what the
numbers are.

- **The portfolio as it was when the day ended, with the prices of that day.** A card that is added and removed on the same day is in no day.
- **A day begins at midnight in Central Europe.** Cardmarket makes its prices at night and dates them there, and it is the owner's time too. With UTC, a card added just after midnight would count on the day before.
  It is one constant in `PortfolioDays.kt`, not a setting: another zone would make all days that are there already wrong.
- **The days begin when a copy first had a price, and end with the newest delivery.** Before that there would only be zeros that look like a value. A day that is skipped is filled in when the next prices
  arrive, with the last prices from before, and `olderPrice` says so. The same goes for a single card that is missing one day.
- **A copy is worth its share of the usual price, else the lowest offer**, as in the app.
- **Each source and currency has its own days.** Two sources aren't added together, not even in the same currency: nobody has said which of them to use for a card that both have.
- **Only a price that went up or down counts as a change from prices.** A card that gets its first price, or no longer has one, counts with the cards that were added and removed. Otherwise the portfolio would seem to
  have become dearer by itself on the day a new set got its prices.

**What is remembered of a copy**

- **A changed version or condition counts from the day it was changed**, and the days before keep what it was. The server can't know whether the card was swapped or a mistake was corrected. If it was a mistake, the
  earlier days are a little wrong. The other way, where a change counts for all days, would rewrite the past each time a card gets more worn, and the graph would no longer show what the user saw then.
- **The time comes from the phone** (`at` on a `change`, which is new and can be left out), else it is when the change arrives. It is never before the change that it replaces, and never in the future.
- **Bringing a removed copy back undoes the removal**, as the contract always said: the days in between have it again.
- **Copies from before the server remembered this** count as having always been what they are now. Their earlier changes were never saved, so nothing better is known. All their days are worked out when the new version
  starts for the first time.

Turned down: **working it out when the app asks** (slow for years of prices, and not there offline), **a row in the portfolio's own sync** (an old app would get something it didn't ask for), and
**doing it inside the delivery** (one large portfolio would hold up the prices for everybody).

## The price for a condition

A copy is worth this much of the usual price, `market`: **mint and near mint 100%, excellent 90%, good 75%, light played 55%, played 40% and poor 30%.** A copy without a condition has the price as it is. Looked up on 29 December 2026,
for frankbille/kortopia#26. The rule and how to change it is in [ARCHITECTURE.md](ARCHITECTURE.md#the-price-for-a-condition).

**What the price we have stands for.** It is Cardmarket's trend, and it isn't the price of a near mint card.

- Cardmarket says that the trend is a [linear regression of the last 28 days with sales](https://help.cardmarket.com/en/SellingShipmentsFAQ), and nothing about condition. It has one for each product, and its
  [old API](https://apiv2.cardmarket.com/ws/documentation/API_2.0:PriceGuide) has a separate lowest price for "excellent or better", but no such trend.
  Three who work with it ([1](https://tcg-pricetracker.com/en/blog/cardmarket-lowest-price), [2](https://cardtrademate.com/guides/price-magic-cards-cardmarket), [3](https://tcg-pricetracker.com/en/blog/card-condition-prices)) say that all conditions and languages are in it.
  None says otherwise.
- So it is the price of the card **as it is usually sold**, which depends on its age. We worked that out from sales on TCGplayer, below. Of sales of cards from 2021 and later 87% were near mint, and the average of all sales was the near mint price.
  Of cards from before 2004 it was 30%, and the average of all sales was about what an excellent copy costs. A near mint one cost 1.3 to 1.9 times as much as that average, the most for the dearest.
- The lowest offer covers all conditions too. In a small sample it is about a tenth of the trend for old cards, and a fifth to a half of it for new ones. It is what the cheapest copy costs, however worn, so no share is taken of it.

**Shares that others use.** They are nearly all of the near mint price, and agree on the order and roughly on the size. Excellent is about the American Lightly Played, and good about Moderately Played; the two below are less certain.

| Source | Excellent (LP) | Good (MP) | Light played (HP) | Played | Poor (damaged) |
|---|---|---|---|---|---|
| [PokéItem](https://www.pokeitem.fr/en/methode-prix): 9,034 lists of offers on Cardmarket, cards from €50 | 65 | 41 | | 22 | 17 |
| [PokeScope](https://pokescope.app/condition-guide/): 445 cards from $1. Half are within the range | 70 (50–85) | 45 (35–65) | 30 (20–45) | | 25 (15–40) |
| Guides: [1](https://scanpokemon.com/guides/pokemon-card-conditions), [2](https://eyevotcg.com/blog/pokemon-card-condition-guide/), [3](https://delightfultcg.com/blogs/articles/how-to-price-pokemon-cards-accurately), [4](https://rarecandy.com/blog/pokemon-card-condition-guide) | 50–90 | 30–70 | 20–50 | | 5–30 |
| [TCGPriceTracker](https://tcg-pricetracker.com/en/blog/card-condition-prices): the cheapest offers on Cardmarket **against the trend**, cards from €1. Near mint is 82 there | 83 | 58 | 42 | 29 | 23 |

Taking 70, 45 and 30% of the trend would be wrong: for an old card, what is worn is in the trend already, and would be taken off twice. Tried on the sales below, that was within 25% of the right price for 45 of 100, against 71 with ours.

**How it was tested.** With [prices of 2.3 million sales by condition](https://github.com/cristobalmitchell/pokemon-tcg) on TCGplayer, from June to September 2024, which TCGdex collected and anyone can download. The average price of all sales
of a card stands in for the trend, and each condition's average is compared with it: 9,210 cards from $1 with at least 20 sales, 3 of them near mint and 5 in the condition that is compared.

| The step here, and there | Right share, new cards (2017 and later) | Right share, old cards | Ours | Within 25%, from $1 | Within 25%, from $5 |
|---|---|---|---|---|---|
| Near mint | 102% | 126% | 100% | 95 and 56 of 100 | 99 and 30 |
| Excellent, LP | 91% | 95% | 90% | 67 and 76 | 97 and 82 |
| Good, MP | 88% | 81% | 75% | 59 and 73 | 90 and 89 |
| Light played, HP | 73% | 64% | 55% | 42 and 59 | 52 and 78 |
| Played, damaged | 63% | 52% | 40% | 28 and 48 | 43 and 70 |

The first number is for new cards and the second for old. The right share is the median.

- **Worn cards from $5: 84 of 100 are within 25%**, and 57 with the price as it was. Half are within 11%, against 20%. From $1 it is 67 against 53.
- **A near mint copy of an old card is worth more than we say**: a fifth more to nearly twice as much, the most for dear ones. This is where it is furthest off, and it is as far off as before.
- **Cheap cards lose less than we say.** Under $5 there is little difference between the steps, as the postage counts more. Rounding up helps the cheapest, and it is a matter of cents: 23 at the median between $1 and $5.
- Of 100 single prices, 8 are off by more than half. The worst 5 in 100 for each step are up to 68% too low, or up to 133% too high. Some of that is chance, with few sales of a card.
- The two lowest steps are lower than those sales say, because the European sources are, and Cardmarket's scale is stricter. There is least to go by for them, above all for poor.
- **Not tested**: European sales by condition. Nobody gives them away. The two that have measured Cardmarket only looked at offers.

**Why like this**

- **Near mint is the price as it is, also for old cards.** So nothing changes when somebody sets near mint, a condition never makes a card worth more than the price that is shown, and it can only be too low for a card in a fine state. The other way,
  where a card becomes worth half as much again when it is called near mint, would be nearer for old cards. But then a portfolio grows by being ticked off, and most people think better of their own cards than a buyer does.
- **Mint is the same as near mint.** Sellers on Cardmarket ask 40% more than the trend for it (the median, from TCGPriceTracker), but we found no sales that show what is paid, and few can tell the two apart.
- **One set of shares for all cards.** Another for near mint on cards from before 2017 brings those within 25% from 71 to 74 of 100, and the best there can be with both age and price is 77. Both the server and the app would have to know how old each card is.
- **Rounded up**, so that a card with a price is never worth nothing. It is one rule, without a lowest price beside it, and it can be done with whole numbers that are the same in every language.
- **The shares come with `/portfolio/sync`.** The app asks for it each time, it is where the conditions come from, and both can be saved together. It costs 120 bytes and no request.

Turned down: **an address of its own** for the shares (one more request each time, for something that hardly ever changes), **the shares in the app** (a change would need a new version of it, and older ones would disagree with the server),
**a worked out price in each answer about prices** (the prices are the same for everybody, and the app has to do it offline anyway), and **the lowest offer as a floor** (it would help for new cards, but it is often one odd offer).

## Bulk updates

- **One line for each thing (NDJSON), compressed, in one request.** The server reads it as it comes. A day's prices are one request.
- **A bad line doesn't stop the good ones.** The answer lists each line that was refused, and why. One strange card shouldn't cost a day of prices.
  But if more than 10% are refused, something is wrong with the delivery, and nothing is saved. `strict=true` means all or nothing.
- **Missing means nothing.** A card is only removed when a line says so. So an empty or broken delivery can't remove anything, and one that removes
  more than 100 cards is refused unless the request says how many it expects. A removed card is only marked, and comes back when it is sent again.
- **Only what differs is written.** Everything else is counted as unchanged and never reaches the phones.
- **Pictures are sent as many files in one request.** The server can list what it has, with checksums, so that only the missing ones are sent.

## Images

- **A folder on a volume.** The name of a file is the checksum of its content, so a card id is never part of a path, and no name can point out of the folder.
- **S3-compatible storage isn't built.** All use of files is behind one small class, so it can be added. One more service isn't worth it for about 3 GB.
- **Two sizes**: `small` for lists and `large` for the card screen. The sync may send both, as TCGdex has both. If it only sends the large one, the server makes the
  small one, as a JPEG. Java can't write WebP by itself, and the libraries that can bring native code.
- Pictures are cached for good by the phone, because the address changes when the picture does.

## Fingerprints

What the scanner compares its picture with, for frankbille/kortopia-server#2. Looked at on 30 December 2026: `CardData` in the app has 21,441 for 21,439 cards. Each is 3,072 bytes, 2 x 768 numbers in half precision, and all are 65.9 MB. What else the scanner
needs is on the card already. With the pictures there are for Japanese and Chinese cards there would be about 31,400, and with 11,000 more 42,400: about 130 MB.

**Sent as JSON, as everything else.** Text makes them a third larger, but gzip takes exactly that away again. 40,000 cards for one phone:

| Form | Sent | Work for one processor |
|---|---|---|
| The bytes as they are, in a form of our own | 124.1 MB | 0.03 s |
| The same with gzip | 113.4 MB | 3.3 s |
| JSON with base64 | 165.6 MB | 0.07 s |
| JSON with base64 and ordinary gzip | 121.6 MB | 5.7 s |
| **JSON with base64, and gzip that doesn't look for repeats** (chosen) | 121.4 MB | 1.3 s |

- A form of our own would save 7% at most, and need code on both sides that nothing else uses and the contract can't describe. Real ones compress no better than made-up ones.
- Ordinary gzip looks for text that comes again, and there is none. With five phones at once that kept the processors so busy that a request of an ordinary sync took 119 ms instead of 3. The chosen way is gzip too, so a phone notices nothing.

**In the database, not as files.**

| | In the database (chosen) | Files beside the pictures |
|---|---|---|
| Saved together with the place in the feed | Yes, in one transaction | Needs what pictures need: a lock, and care for files without a row and rows without a file |
| 40,000 for a phone | 80 questions | 40,000 files to open |
| After a restore | The list says exactly what is there | Files may be missing, and have to be looked for |
| In the daily backup | About 130 MB more | Not at all |

- The price is the backup. They can always be made again, so they can be left out of one made by hand (see the README), and the next delivery then sends all of them. We haven't found a way to leave a table out of Coolify's own.
- The bytes are stored beside the row, and not compressed: PostgreSQL would try, and gain nothing.

**The way they are made is called a method, and the server has a fixed list**, as with the conditions. Methods are side by side.

- **An app that is out goes on getting its own**, also when it is installed again, for as long as the server keeps them. It gets none for new cards, as the program that delivers only makes the newest kind. An app asks for one method, and a cursor is only good for that
  one, so it can't get a mix.
- **An old method goes away with a change here**, when no app needs it: the line in the list, and a migration that deletes the rows. Phones that ask anyway get a 404 and keep what they have, rather than hear that everything is removed.
- **A new one needs a new version of the server first.** It is one line, and seldom needed. In return a typing error can't begin a collection that nobody asks for, and the size can be checked.
- Turned down: **replacing them card by card** (a phone that begins again halfway would get only some of its own kind), **any name, with the size in the delivery** (needs a table for the sizes, and an address for deleting), and **deleting old ones after some time**
  (nobody would know why the scanner stopped).

**What belongs to what**

- **All the fingerprints of a card are one line, one row and one change.** So a card with two pictures can't be half updated.
- **The old one stays when the picture is replaced**, until the new one comes. It is nearly always another picture of the same card, and the two arrive in the same run. If the old picture was of another card, the program that delivers can send `removed`.
- **They don't follow a card that is removed.** The app has to look up the card anyway, and doesn't find it. Otherwise a card that comes back would have to be announced here as well.
- **The server doesn't compare the checksum with its own pictures.** One may be made from a picture that the server doesn't have.
- **Phones fetch everything again after a restore**, as with cards and prices. It is 120 MB, and hardly ever happens.

## Users and sign-in

- **Passwords**: Argon2id with 19 MB of memory and two rounds, which is what OWASP recommends.
- **Sessions are random keys, not JWT.** The server only stores a checksum of the key. A session belongs to a device, and is over the moment it is ended. With JWT it would live on until it ran out.
- **One key per session, renewed along the way**, instead of a pair of access and refresh tokens. The old key works until the new one has been used, so
  a phone that loses its connection in the middle isn't signed out.
- **OIDC goes through the server.** The app opens an address on the server in the system's sign-in window, the server does the exchange with the provider (with PKCE),
  and the app gets a code that works once and only together with a secret that never left the phone. So any standard provider works, also those that want a client
  secret, and a new provider is only a setting on the server. The other way, where the app talks to the provider itself, needs changes in the app for each one.
- **A user is found by the provider's id for them**, never by email alone. Accounts are joined when a signed-in user asks for it. It also happens by itself,
  but only if the provider says that it has verified the email, an administrator wrote that email on the account, and the account isn't an administrator's.
- **The sync has a key of its own** that can only deliver. It can't read a portfolio or sign in.

### Groups from the provider

- **The names of the groups are settings, and so are the scope and the claim.** Pocket ID has `client_groups` since 3.1, with only the groups that may sign in to this client. `groups` has all of a person's groups, which are none
  of our business. Both come in the ID token and from the userinfo address; the server looks in the token first. No groups are saved, only what they meant.
- **Whoever uses the app stays signed in.** With each sign-in from the app, the server asks the provider for a refresh token (`offline_access`). While the app is in use it asks with it about once an hour, and gets the groups and the next token.
  Somebody who doesn't use the app for as long as the token lives (30 days at Pocket ID) signs in again. The first version asked everybody to sign in again every 30 days. The owner didn't want that.
- **Somebody who is taken out, or turned off at the provider, is out within about an hour of using the app.** The first request after the hour is still answered, as the app never waits for the provider. "Not in the group" ends all the person's
  sessions. `invalid_grant` can also be about one token, so it ends that session, and the others are asked about when they are used next.
- **Only a clear no ends anything.** No answer, an error at the provider or an answer that isn't signed for us and about the same person does nothing. The session then goes on until `KORTOPIA_GROUP_DAYS` days after the last good answer.
- **The refresh token is locked with the session's key**, which only the phone has. So a database or a backup isn't enough to use it, and there is no master key to look after. The price: the server can't read the token when a session is ended from
  elsewhere. It is deleted, so nobody has it, but the provider isn't told and lists the access until it runs out. It is told when somebody signs out on the phone itself.
- **A lost answer can cost a sign-in.** The provider has then used the token up, and we don't have the next one. So the server tries again after 5 and 20 seconds; Pocket ID takes the same token for a minute.
- **Going on without a refresh token isn't possible where there normally is one.** The address of the sign-in passes through the person's own browser, where the scope can be taken out of it. So when a provider has given anybody a token, a sign-in
  without one is refused, and the log says so.
- **What is left for somebody who is taken out**: a phone that isn't used isn't asked about, and the first requests after a pause are answered. So each device they are signed in on can get the news once more within `KORTOPIA_GROUP_DAYS` days, if the provider only says no
  to its token (turned off). "Not in the group" ends them all at once, and so does turning the user off here.
- **A provider without `offline_access` in its list of scopes** gets the first version's rule: sign in again after `KORTOPIA_GROUP_DAYS` days, and one device is enough for all. The same goes for sessions from before.
- **A password doesn't get around the group.** Somebody in the group can set one, and would otherwise go on using it when they are out. Where the provider gives refresh tokens, a password can't begin a session at all for somebody it knows: there would be
  nothing to ask with. Neither can another provider that has no group. For the same reason nobody can take that provider off their user.
- Not used: Pocket ID can also tell a server when somebody signs out there (back-channel logout). It says nothing about groups, and leaves these tokens alone.
- **The first time makes a user, unless there is one that may be theirs**, with the same email or name. Making another would give them an empty portfolio beside their own, and let somebody back in who was turned off. The server
  can't join them by itself, because a name proves nothing.
- **Signing up with a password can't be on at the same time.** It would be a way around the group, so the server doesn't start with both.
- **An administrator with a password is let through**, as the way in when the provider is away. They can do more than that anyway.
- **The group for administrators doesn't make anybody an administrator of the API.** That is still said on the user.
- **When the provider says nothing about groups, nobody gets in**, but nobody who is in already is thrown out: it is more likely a wrong setting than an answer. An empty list is an answer.

### The user's picture

- **The server passes on the address (`picture`), and neither fetches nor keeps the picture.** So nobody can make it fetch from an address of their choice, and there is nothing to store or clean up. The price: the phone asks the provider itself, which
  then sees its IP address, as it does when somebody signs in.
- **The ID token counts first, then the userinfo address.** Pocket ID says it in both, but the standard only promises the second, so the server asks there when the token has no picture it can use.
- **"There is none" and "can't say now" are two things.** Only an answer about the right person, from all the places the provider has, makes a picture go away. Trouble with only the picture never stops a sign-in, and doesn't touch what the groups say.
- **At Pocket ID the address never changes**, not even when the picture does (looked up in its source, 2.0 to 3.5). It is open to everybody who has it, and comes without an `ETag`. So the app has to load it again now and then.
- **With several providers, the first one added that has a picture.** The newest answer would make it jump back and forth.
- **Only the user gets the address.** It has their id at the provider in it. It isn't in the backoffice, in the administrators' answers or in the log, but it is in the database and so in the backups, beside their email.
- **An image from before this can be started on the same database.** It leaves the two columns alone, so an address can be old after going forward again, until the provider is heard from.

### The backoffice

- **Only with a provider, at the same address as the app comes back to.** The attempt remembers what it was for, each kind has its own cookie, and one for the backoffice never gets a code the app could use.
- **Its session lasts 8 hours from signing in**, however much it is used, because that is when the groups were read. It has its own table and its own kind of key, `kpb_`. The rules for `/backoffice` see only the cookie, and the rules for the API only the
  `Authorization` header.
- **The cookie is `Lax`, not `Strict`.** With `Strict` the browser wouldn't send it on the way back from the provider. A program on another address of the same domain counts as the same site in either case, so every form also has a token.
- **Pages from the server with Thymeleaf.** It comes with Spring Boot, needs no build step, and its forms get that token by themselves. No JavaScript, so the browser is told to run none.

### Pages about cards

- **Everything is counted when a page is opened.** With 47,000 cards that is fast enough, see [MEASUREMENTS.md](MEASUREMENTS.md#the-backoffice), and it can't be wrong. Stored totals would have to follow every delivery of sets, cards, pictures and
  prices, and somebody would have to find out when they no longer agree.
- **Only what is inside a card's JSON is prepared**, in `card_index`. The database can read JSON, but it takes too long for all cards, and it doesn't find `Pébblit` when somebody types `pebblit`. It is written in the same transaction as the
  card. It is also compared with all cards at each start, in the background, so it corrects itself after a restore, or after an older version has been running. Turned down: **a column in `card`** (every row would be written again), **filling it in the
  migration** (the server would be away longer, and it would only be right that one time), and **a search engine**.
- **"Of the printed" counts numbers, not cards.** A set of 102 can have 120 cards and still lack number 17. So it is how many of the numbers from 1 to 102 there is a card for. It can't be more than 100%, and the page of the set says which ones are missing. Where the size
  isn't known, or the numbers aren't plain ones (`TG01`), there is no share. Shares are rounded down, so 100% means all.
- **A card has a price** when any version has an amount, from any source, and that source has mentioned it within the last 7 days it delivered for. The app goes on showing an older price, but here the point is to see that it stopped. A day that came only in part
  does no harm.
- **Known and new are told apart by what the server has, not by rules about languages or sources.** A missing picture or price **stands out** when other cards in the same set have one, or when that card had a price before. Sets where no card has one are
  listed as sets, with the newest first. A language where no card has one is only mentioned. So a Chinese card without a price doesn't hide an English one, and the day Chinese prices arrive, those that are still missing stand out by themselves.
  The lists have what changed last on top, as the server doesn't know when a card first came.
- **What this can't see**: a new set that gets no prices at all is among the whole sets, not among what stands out. And where a set has always had only half of its pictures, all the others stand out.
- **CSV with commas, in UTF-8 with a byte order mark.** Without the mark, Excel shows Japanese and Chinese as nonsense. An Excel that is set to a language with decimal commas may want the file imported (**Data > From Text/CSV**) rather than opened. Semicolons would
  have the same problem the other way around. Text that begins with `=`, `+`, `-` or `@` gets a `'` in front, as [OWASP suggests](https://owasp.org/www-community/attacks/CSV_Injection).
- **Sets come up in the search too**, by name, code and id.

### Corrections of single cards

An administrator can correct a single card in the backoffice, on its page: the name, the number and the printed number, the rarity, the illustrator, the category, and the versions, only by adding one. How it is built is in [ARCHITECTURE.md](ARCHITECTURE.md#corrections-of-single-cards).

- **Kept beside what was delivered, never in place of it.** `card.body` stays what the source delivered, so a delivery compares delivered with delivered and `GET /ingest/cards` gives what was delivered: the import sees no difference and does not deliver the same cards again and again. The correction is applied when the card is given out, field by field, and a field that wasn't corrected follows the deliveries.
- **Computed on read, not stored twice.** The alternative, writing the corrected body into `card.body` and keeping the delivered values beside it, would make the read paths simple but the delivery path and the way back fragile: an older image would compare deliveries against corrected values and overwrite them. With the delivered body kept, an older image works on as before and ignores the corrections, which are there again when one goes forward. Turned down: **a column with the effective body**, written at every delivery and correction (two texts to keep in step, for no gain).
- **Versions only by adding.** A version that was delivered can't be taken away, as copies in portfolios and prices may use it. The correction holds the added versions, and what the app gets is the delivered ones plus them. Taking an added version back changes no copy: one that has it keeps it.
- **The same rules as a delivery.** The checks and limits of `CardLineReader` are used as they are. A field may be made empty only where a card may be without it: all but the name and the number.
- **The form carries what the page showed.** A field that was not touched follows the deliveries, so a delivery that came in while the page was open is not undone by a stale value, and saving without changing anything writes nothing and sends nothing to the phones. A form that another administrator has overtaken is refused, and the page shows what they did. Turned down: **merging field by field** (a field the second administrator did not touch could be kept, but then nobody can see that the card changed under them).
- **What the source said is kept with each correction.** Without it, a source that moves on after the correction is invisible: the page would only show the newest value, and nobody would see that it is new. Now the page says so with both values, and the list of corrected cards shows it and can find those cards. The starting point is what the page showed the source said, carried back by the form, so a change that came in while the page was open still gives a notice. Saving the page as it is shown makes the notice go away: that is how an administrator says "keep my correction" without changing a value. For an added version, only a change in which versions the source has gives a notice, not their order. Turned down: **dropping a correction when the source moves on** (the administrator may still want it, and decides by taking it back).
- **No number when the card the phones get doesn't change.** Taking back a correction that the source already agrees with, or saving again without changing a value, would send the same card to the phones again, which teaches them nothing. The row is written all the same, but no number is given out, so no phone hears of anything.
- **A removed card is not correctable.** Correcting it would raise its number and move its removal date, and the phones would hear of the removal again. The page shows its corrections and why there is no form, a posted form is refused, and the corrections hold if the card is delivered again.
- **Scans are judged by the corrected card.** The phone scans with the card as it shows it, so what a scan is judged against must be the same: `SamePictureService` and `JudgementService` apply the corrections, with one question for all the cards, so there is no query per scan. The fingerprints themselves come from the program that delivers, and are not corrected here.
- **A correction that the source has caught up with stays until it is taken back.** The page and the list say that it is no longer needed, and the list can show only those; nothing is dropped by itself. The list shows a card when at least one of its corrections is no longer needed, and says which.

### Pages about prices

- **Totals for each day are stored, one row for each language.** Going through a year of prices takes seconds. Each day is worked out from all its prices, in the background after the delivery. Turned down: **inside the delivery** (it would be slower,
  and the days that are there already need the other way anyway), and **adding and subtracting what changed** (faster, but one mistake would stay for good).
- **An index on the day**, although it takes 7 bytes for each price. Without it, a day has to be collected from all over the table, once for each price. It is made by the migration, which takes some seconds once. Turned down:
  **making it in the background**, which needs code for what happens when it is stopped halfway.
- **The total is one of each version, at the usual price, else the lowest offer**, as the app counts. Cards that are removed don't count on any day, and are back on all of them when they come back.
- **A change of the total is always divided in two: prices that rose or fell, and prices that came or went.** The percent is only of the first. It is the same division as for [the value of a portfolio](#the-value-of-each-day). The two days
  are compared by the versions that have a price on both, and never by adding up the days between: over a day that came only in part, a rise would seem to be cards that went and came. So a language that gets its first prices doesn't look like a rise. Below the chart of the total is one of how many prices are in it, for the same reason. Turned down: **only the cards that are there
  on all days** (few are left after some years), and **an index that begins at 100** (nobody can check it).
- **A day came only in part when a language has less than four fifths of what is usual**, which is the middle one of the 14 days before it with prices. Each language by itself, since one that is missing can be a small part of all. A change that lasts is the usual after about
  a week. More than usual is never strange. Such a day isn't in the chart of the total, no period begins or ends with it, and it is said on the first page while it is the newest.
- **A day without prices is a day without prices.** It is a gap in the charts and `none` in the calendar. The day after it is compared with the last day before it that has some, and the page says which.
- **Largest changes use only the usual price**, of cards that have it on both days. The lowest offer is what one person asks. The higher of the two prices is at least 1 unless something else is chosen.
- **A price looks like a fault when it is ten times what it was the day before, or a tenth of it, and the higher one is at least 5.** It is about the price that the app shows, so also when the usual price goes away and a strange offer is left. A price that
  comes back is two such changes, and each says so: hiding one would hide that it happened. Turned down: comparing with the usual price over some weeks, which is better at finding faults but hard to explain.
  What it can't see: prices that move slowly to something wrong, and a card that had no price the day before.
- **Charts are drawn on the server**, as there is no JavaScript. So nothing happens when one points at a line, and the numbers are in a table below it.

### Pages about users, keys and deliveries

- **The value of a portfolio is only said roughly, and only from 10 different cards.** The prices are on other pages of the backoffice, so an exact value could be looked up: with one card at once, and with many each time a card is added. So it has two
  digits (`about 1,200 EUR`). Fewer than 5 cards in a language, or without a price, is only said to be few. How many cards there are is exact. A source with prices for less than half of the cards isn't mentioned.
  **It isn't proof against everything**: one very expensive card among cheap ones can be guessed, and an administrator who makes a key and delivers false prices can find out more. That changes the prices for everybody, and both are in the lists.
  Turned down: **the exact value** (it breaks the promise that an administrator sees only numbers), and **no value** (the owner asked for it).
- **Turning off keeps somebody out, deleting doesn't.** The page for deleting says so, with what is gone, and what the phone and the backups still have. One writes the name of the user to do it. No new sign-in is asked for: the session lasts 8 hours at most, and each
  form has a token.
- **Nobody turns off or deletes themselves**, here or through the API. In the backoffice "themselves" is the user that is tied to the same person at the provider. Without such a user, it is one with the same name whom the provider doesn't know: better to refuse once too often.
  Undoing the tie first doesn't help: the server remembers whom it was (`identity_past`), as that would also be a way back in for somebody who is turned off. In
  the app one can still delete oneself, with the password.
- **The last administrator with a password is kept**, not only the last administrator. When the provider is away, that is the way in, and the settings only make an administrator while there are no users.
- **What administrators did is kept for good, also what they did through the API.** It is a few lines a month. It has names as they were, so the name of somebody deleted stays there. It says which way it was done, as the same name can be two people.
- **Pictures that follow each other are one line**: the same key and outcome, with at most 10 minutes between them, for up to a day. An import sends tens of thousands of requests. Turned down: **a line for each request** (nobody could read the list), and **only those that
  failed** (then nobody sees that an import is running).
- **A delivery where nothing was saved is remembered afterwards**, in a transaction of its own, since the delivery's own was undone. What is stopped before it is read, as with a wrong key or more than the server takes at all, isn't a delivery. If the server stops in the
  middle, nothing was saved and nothing is remembered.
- **Deliveries are kept for a year, and at most the newest 10,000.** A program with a mistake can send very many.
- **When somebody was last active is to within an hour**, as sessions are. It is kept apart from them, so that it is still known when they have signed out.

Links: [OWASP on passwords](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html), [sign-in for native apps](https://www.rfc-editor.org/rfc/rfc8252),
[OAuth security](https://www.rfc-editor.org/rfc/rfc9700), [lost answers when renewing](https://supabase.com/docs/guides/auth/sessions),
[Pocket ID on scopes and claims](https://pocket-id.org/docs/guides/scopes-and-claims), [`__Host-` cookies](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Set-Cookie#cookie_prefixes).

## Who can read cards, prices and pictures

`KORTOPIA_PUBLIC_CATALOG` is `false` by default: you must be signed in. The pictures belong to The Pokémon Company, and the data and the prices to those who collected
them. Showing them to a small group of users is one thing, handing them out to everybody on the internet is another. Portfolios are private whatever the setting is.
In the backoffice, cards and pictures are only for its administrators, also when the setting is `true`.

## Deployment

- **A Docker image on `eclipse-temurin:25-jre-alpine`**, for amd64 and arm64. Not root, and no build tools. **Distroless** is about as big, and has nothing to do a health check with.
- **In Coolify, paste the compose file as a service** instead of connecting the repository. Coolify can only back up the PostgreSQL inside a compose file when it was made that way.
- **Built on GitHub's own arm64 and amd64 machines**, which are free for public repositories.
- **GitHub tells Coolify to update**, after the image is published. The token is stored in GitHub and can only deploy this one service. Coolify 4.8's trusted publishers need no stored token, but are still being tested.
- **The deploy job is a short script with curl**, not somebody else's action: it holds the token. It fails if a secret is missing, as a green job that did nothing would look like a delivery. In a fork it is skipped.
- **Renovate** updates the dependencies, as `renovate.json` says. Small updates come once a month and merge by themselves when the checks are green. Major ones wait in the issue
  Dependency Dashboard until the owner ticks them.
- **Security fixes come at once, but not for everything.** Renovate asks OSV, which can only answer for Gradle and for what has a version of its own in `gradle/libs.versions.toml`, except Spring Boot.
  Fixes for Spring Boot and all it brings, and for the actions, come with the monthly update. The images of Java are the newest there are at each build.

Links: [compose in Coolify](https://coolify.io/docs/knowledge-base/docker/compose), [the missing backups](https://github.com/coollabsio/coolify/issues/7528), [deploy webhooks](https://coolify.io/docs/core/automation/deploy-webhooks),
[GitHub's machines](https://docs.github.com/en/actions/reference/runners/github-hosted-runners), [images for several platforms](https://docs.docker.com/build/ci/github-actions/multi-platform/).

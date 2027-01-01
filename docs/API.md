# The API

[`api/openapi.yaml`](../api/openapi.yaml) is the contract, with every field and limit. This is how to use it. Everything here is invented.

- The address begins with `/api/v1`. Send your key as `Authorization: Bearer <key>`. A person's begins with `kps_`, and that of a program that delivers with `kpk_`.
- Ids are language + "/" + the source's id. In an address, the part after the slash has to be percent-encoded: `en/odd-%3F` is `/cards/en/odd-%253F`.
- Amounts are in hundredths: `1250` and `EUR` is €12.50. Times are milliseconds since 1970. Days are `2030-06-15`.
- Ignore fields you don't know in answers. There will be more of them. The server refuses fields it doesn't know in what you send.
- An error has a `code` that programs can use, and a `detail` for people.

## Delivering cards, prices, pictures and fingerprints

One JSON object on each line, compressed with gzip. Send everything, as often as you like: only what differs is written, and only that reaches the phones.

```sh
S='Authorization: Bearer kpk_...'
N='Content-Type: application/x-ndjson'

echo '{"id": "en/moss1", "name": "Moss Hollow", "series": "Hollow", "releaseDate": "2030-03-01", "official": 98}' > sets
curl https://cards.example.org/api/v1/ingest/sets -H "$S" -H "$N" --data-binary @sets

cat > cards <<EOF
{"id": "en/moss1-001", "set": "en/moss1", "name": "Pebblit", "number": "001", "printed": "1/98", "position": 1, "versions": ["normal", "reverse"], "references": [{"source": "cardmarket", "id": "1234"}]}
{"id": "en/moss1-002", "set": "en/moss1", "name": "Fernling", "number": "002", "printed": "2/98", "position": 2, "versions": ["holo"]}
EOF
gzip -c cards | curl https://cards.example.org/api/v1/ingest/cards -H "$S" -H "$N" -H 'Content-Encoding: gzip' --data-binary @-

cat > prices <<EOF
{"card": "en/moss1-001", "version": "normal", "market": 25, "low": 2}
{"card": "en/moss1-001", "version": "reverse", "market": 110, "low": 40}
EOF
gzip -c prices | curl "https://cards.example.org/api/v1/ingest/prices?source=cardmarket&currency=EUR&day=2030-06-15" -H "$S" -H "$N" -H 'Content-Encoding: gzip' --data-binary @-

curl https://cards.example.org/api/v1/ingest/images -H "$S" -F 'large:en/moss1-001=@pebblit.webp' -F 'large:en/moss1-002=@fernling.png'
```

The order is sets, cards, and then prices, pictures and fingerprints. One card is a delivery with one line.

**The answer** says what happened:

```json
{"saved": true, "added": 1, "changed": 0, "unchanged": 21438, "removed": 0, "refusedCount": 1,
 "refused": [{"line": 7, "id": "en/moss1-003", "code": "unknown_set", "detail": "There is no such set in the card's language"}]}
```

- A line that is refused doesn't stop the others. But if more than 10% are refused, nothing is saved: the status is 422 and `saved` is `false`. With `?strict=true`, one is enough.
- **A line has everything about the card.** A field that is left out is empty afterwards. A card that isn't mentioned at all stays as it is.
- **Removing**: `{"id": "en/moss1-002", "removed": true}`. Get the list of what the server has with `GET /ingest/cards`, and compare. A delivery that
  removes more than 100 is refused, unless the address says how many you mean: `?allowRemovals=250`. It comes back when it is sent again.
- **`GET /ingest/cards` gives what was delivered**, without the corrections an administrator has made in the backoffice. Those are applied when the app reads the cards, so compare and deliver what the source says.
- **Prices** are for one source, currency and day. Send a day again to correct it; other days aren't touched. A line without amounts says that there no longer is a price.
- **Work out first which price belongs to which version.** What was learned about Cardmarket's file and TCGdex's references is in [DECISIONS.md](DECISIONS.md#what-the-real-sources-look-like).
- **Prices for graded cards** have an address of their own, [below](#prices-for-graded-cards).
- **Each delivery is remembered** for a year, also when nothing was saved, and is under **Deliveries** in the backoffice with the first 100 refused lines. So don't put anything secret in an id.
- **Pictures**: `GET /ingest/images` lists what the server has, with SHA-256 checksums. Send what is missing or different, up to 200 files and 64 MB at a time. If you have
  a small one too, send it as `small:<card>`. Otherwise the server makes it from the large one.

### Prices for graded cards

A price for a card, a version, **a company and a grade**. They are delivered in the same way as the ordinary ones, at an address of their own:

```sh
curl https://cards.example.org/api/v1/ingest/graded-cards -H "$S"     # which ones are needed
# {"card":"en/moss1-001","version":"normal","company":"psa","grade":"9"}
# {"card":"en/moss1-002","version":"holo","company":"cgc","grade":"pristine-10"}

cat > graded <<EOF
{"card": "en/moss1-001", "version": "normal", "company": "psa", "grade": "9", "market": 4200}
{"card": "en/moss1-001", "version": "normal", "company": "psa", "grade": "10", "market": 15000}
{"card": "en/moss1-002", "version": "holo", "company": "cgc", "grade": "pristine-10"}
EOF
gzip -c graded | curl "https://cards.example.org/api/v1/ingest/graded-prices?source=slabsales&currency=USD&day=2030-06-15" -H "$S" -H "$N" -H 'Content-Encoding: gzip' --data-binary @-
```

- **The list** has what somebody has in their portfolio now, each card, version, company and grade once. It never says who, how many, or the number on a label. What nobody has any more leaves it, and keeps the prices it got. Cards that the server doesn't have aren't
  in it, and neither are codes it doesn't know. Only a sync key can read it.
- **Send what you have**: a price may also be for a grade that isn't in the list, such as the other grades that came with the same lookup. It is there at once when somebody gets that one.
- **The codes are the server's own**, the same as in `gradingCompanies` [below](#graded-copies). A line with a company or a grade that it doesn't know is refused with `invalid`. Leave out what can't be matched with certainty: with more than 10% refused, nothing is saved.
- **Each delivery is for one source, currency and day**, as with the others: a day that is sent again is corrected, a line without amounts says that there no longer is a price, and what isn't mentioned stays. So send only the cards that were looked up that day.
- **A price counts until there is another**, however long that takes. Send a line without amounts when it is no longer to be believed.
- **Send the same price again when it was renewed.** The new day reaches the phones, which show what day a price is from.
- An older server answers `404`.

### Fingerprints

What the scanner in the app compares its picture with. They are made on a Mac, with the same code as in the app.

```sh
F='https://cards.example.org/api/v1/ingest/fingerprints?method=vision2-crop1'

curl "$F" -H "$S"                       # {"card": "en/moss1-001", "pictures": ["3f9a...", "77c1..."]}

cat > fingerprints <<EOF
{"card": "en/moss1-001", "fingerprints": [{"picture": "3f9a...", "data": "<base64>"}, {"picture": "77c1...", "data": "<base64>"}]}
{"card": "en/moss1-002", "removed": true}
EOF
gzip -c fingerprints | curl "$F" -H "$S" -H "$N" -H 'Content-Encoding: gzip' --data-binary @-
```

- **`method` says how they were made**, and the server has a fixed list. `vision2-crop1` is revision 2 of Apple's `VNGenerateImageFeaturePrintRequest` with `CardGeometry.version` 1 of the app's `CardScanner`: `vision<revision>-crop<version>`.
  Any change to how they are made is a new version, also to how the picture is scaled before.
- **`data` is the fingerprint of one picture, as base64**: 768 numbers for the artwork, then 768 for the whole card. Each half is a vector with the length 1, in half precision (16 bits, the lowest byte first). That is 3,072 bytes, the same as a
  row in the app's `.prints` files. Another size is refused. The server knows nothing else about them.
- **`picture` is the SHA-256 of the file it was made from**, in small hexadecimal digits. The server only gives it back in the list. It doesn't have to be a picture that the server has.
- **What to send**: get the list, and send the cards that aren't in it, or whose pictures aren't the ones you have now. That is also how to go on after a stop, and what fills in what a restored backup lacks. Nothing has to be remembered between runs.
- **A line has everything the card has**, up to 10, and takes the place of what was there. Send `removed` when a card is to have none any more, such as when its picture turned out to be of another card. As with cards, removing more than 100 takes
  `allowRemovals`.
- **A new picture doesn't touch the old fingerprint.** The app goes on using that until you send the new one, so send it in the same run.
- **Send about 2,000 cards at a time**, compressed: that is 6 MB. All of a request is saved, or nothing. The most is 65 MB in a request.
- `unknown_card` is the answer for a card that the server doesn't have, or that is removed. A removed card keeps its fingerprints and stays in the list. There is no need to remove them: the app doesn't use them, and they are there if the card comes back.
- **When the method changes**, the server has to know the new one first: until then the answer is `404 not_found`, and nothing is saved. The list for the new one is empty at first, so everything is made and sent again by itself. Leave the old ones alone, as
  apps that are out use them.

## The app

Apple's `swift-openapi-generator` makes a client from the contract without warnings (tried with 1.14). Two things to know:

- It percent-encodes `If-None-Match`, so the server never recognises the ETag. Leave the parameter out, and let `URLSession` do it: its own cache sends the ETag and hides the 304.
- A `CardId` is language + "/" + id, and the addresses have them as two parts. Split at the first "/".

### First time, and every time after

```
GET /changes/cards               -> {"cursor": "abc", "more": true,  "sets": [...], "cards": [...], "removedSets": [], "removedCards": []}
GET /changes/cards?cursor=abc    -> {"cursor": "def", "more": false, ...}
```

Save what came and the cursor **in the same transaction**. Next time, begin with the saved cursor, and usually get an almost empty answer. The app can be stopped anywhere, and goes on from there.
Cards come with the corrections an administrator has made in the backoffice applied, like any other change to a card.
`/changes/prices` works the same way. Add `?language=en` to get only some languages.

`410` with `cursor_expired` means: begin again without a cursor. When all has come, remove the cards that didn't.

A set that somebody looks at can also be fetched by itself, `GET /sets/en/moss1`, with `If-None-Match` and the ETag from last time.

### Exchange rates

```
GET /rates          -> {"day": "2030-06-14", "base": "EUR", "source": "ecb", "rates": {"DKK": 7.5012, "EUR": 1, "USD": 1.25, ...}}
GET /rates/history  -> {"base": "EUR", "source": "ecb", "days": [{"day": "2030-06-13", "rates": {...}}, {"day": "2030-06-14", "rates": {...}}]}
```

Prices and the value of each day stay in the currency they came in. To show an amount in another one, **divide it by the rate of its own currency and multiply it by that of the other**: 1250 `EUR` is
1250 / 1 * 7.5012 = 9377 `DKK`. Add up first, and convert the sum.

- `/rates` is about 450 bytes. Ask again with the ETag, and get a `304` without content when nothing is new. There is a new day around 16:15 Central European time on working days.
- `404 no_rates`: there are none. The server is new, or has been set not to fetch any. Show the currency that the prices have, and don't make a rate up.
- For an earlier day, use the rates of that day, or **else of the last day before it**: weekends and some holidays have none. Before the first day in `/rates/history` there are none at all.
- Save the days, and next time ask with `?from=` the newest one you have. That one comes again and replaces the old, as it is the only one that can have been corrected.
- `DKK`, `EUR` and `USD` are always there. Others can come and go: a currency ends when its country gets the euro.
- **Where rates are shown, or in the app's settings, it has to say that they are from the European Central Bank.** The bank asks for that. They are for information, not for paying with.

### Pictures

A card has `"images": {"small": "3f9a...", "large": "77c1..."}`. Fetch `/images/en/moss1-001/small?v=3f9a...` and keep it for as long as the card has that value.

### Fingerprints for the scanner

```
GET /changes/fingerprints?method=vision2-crop1&language=en               -> {"cursor": "abc", "more": true, "cards": [
  {"card": "en/moss1-001", "fingerprints": ["<base64>"]}, {"card": "en/moss1-002", "fingerprints": ["<base64>", "<base64>"]}]}
GET /changes/fingerprints?method=vision2-crop1&language=en&cursor=abc    -> {"cursor": "def", "more": false, "cards": [{"card": "en/moss1-002", "fingerprints": []}]}
```

It works as `/changes/cards`: save what came together with the cursor, and go on from there, also after a stop. An answer has 500 cards unless `limit` says something else, and is about 1.5 MB. All of 40,000 cards is about 120 MB, and
the 21,400 English ones 65 MB.

- **What came for a card takes the place of all it had.** An empty list means that it has none any more. A card can have several, one for each picture of it.
- **Each is 3,072 bytes**: 768 numbers for the artwork and then 768 for the whole card, in half precision with the lowest byte first. That is a row as `Prints` in `CardScanner` reads it, so it can be put into a file as it is.
- **Ask for one language at a time, and keep a cursor for each.** A cursor is only good for the same method and languages, so with a list of languages, adding one means fetching all of them again.
- **Use only those of cards that the app has** from `/changes/cards`, and look the cards up when the scanner is made ready. A fingerprint can come before its card, and those of a removed card still come. All else the scanner needs is on the card:
  `name`, `number`, `printed`, `versions`, `illustrator`, `reprinted` and `stamped`. On which side the number is follows from the set's `releaseDate`, as today.
- **`method` is the one that this version of the app makes itself**, `vision<visionRevision>-crop<CardGeometry.version>`. Never compare fingerprints of two methods: that gives wrong cards. So save the method with them. An app that has another method than the
  saved ones begins without a cursor and doesn't use the old ones, and can't recognise a picture until the new ones have come. Release it only when the server has them, and tell the user that something is being fetched.
- `404 not_found`: the server doesn't have this method. It is older than the app, or no longer keeps what this old version of the app needs. **Keep what was fetched, and go on scanning with it.** Ask again another day.
- `410 cursor_expired`: begin again without a cursor. Replace what comes, card by card, and **keep the rest**: a server that has been put back to an earlier time can lack some until the next delivery.
- An app that is out goes on as before when the way of making them changes. It gets nothing new, so cards that come out later can't be recognised by picture until the app is updated.

### The portfolio

One row for each physical copy, with a UUID the app makes. The app changes its own database at once, and puts the change in a queue in the same transaction.
When there is a connection, it sends the queue and gets what others have done:

```
POST /portfolio/sync
{"cursor": "xyz", "changes": [
  {"id": "<uuid>", "type": "add", "copy": "<uuid>", "version": "normal", "at": 1907755200000,
   "card": {"id": "en/moss1-001", "name": "Pebblit", "number": "001/098", "setID": "moss1", "setName": "Moss Hollow", "versions": ["normal", "reverse"]}},
  {"id": "<uuid>", "type": "change", "copy": "<uuid>", "condition": "near-mint", "at": 1907755250000},
  {"id": "<uuid>", "type": "remove", "copy": "<uuid>", "at": 1907755300000}]}

-> {"cursor": "xyz2", "more": false, "refused": [], "copies": [...], "removed": ["<uuid>"]}
```

1. Got `200`? Take the changes that were sent out of the queue, also the refused ones. Save `copies`, `removed` and `cursor`. If something new has been queued for a copy meanwhile, keep the app's own version of it for now.
2. No answer? Keep the queue, and send the same again later. A change that arrived already does nothing.
3. `410`? Fetch everything without a cursor, and then send an `add` for each copy the app has and didn't get, with the copy's old id and a new id for the change. Copies that were removed on the server come back in `removed`.
4. A copy in `removed` can also have been moved to another user by an administrator, with the whole portfolio. The app needs to do nothing special: a change to it that was waiting, also a `restore`, isn't refused but does nothing, and the answer has the copy in `removed`.

**The condition of a copy** is `mint`, `near-mint`, `excellent`, `good`, `light-played`, `played` or `poor`, the best first, or empty when it isn't set. The server decides the list, and `Condition` in `openapi.yaml` says what each one means.
A change with anything else is refused with `invalid`, and the others in the request are saved. The copy is then as it was on the server, so fetch it again if the app shows something else. Steps can be added later: show a code you don't
know as its text, and keep it.

**A copy that is graded** has a `grading` too. That is a section of its own, [below](#graded-copies).

**What a copy is worth** depends on its condition. Every answer to `/portfolio/sync` has how much of the usual price each step is worth, in percent:

```
"conditionShares": {"mint": 100, "near-mint": 100, "excellent": 90, "good": 75, "light-played": 55, "played": 40, "poor": 30}
```

Work it out in the app exactly like this, so that it agrees with the server to the cent:

1. The copy isn't graded, it has a condition with a share, and the price has `market`: `(market * share + 99) / 100` with whole numbers, where the division drops what is left over. That is the share **rounded up** to a whole hundredth.
2. Anything else is the price as it is, `market` or else `low`. That goes for **a graded copy, whatever its condition**, a condition that isn't set, **a step that has no share**, and a price that only has `low`: that is what the
   cheapest copy costs already.

Round each copy by itself, and add up afterwards. A version with `market` 1250 and `low` 400, with the shares above:

| Condition | Worked out | Worth |
|---|---|---|
| not set, `mint`, `near-mint` | 1250 | 1250 |
| `excellent` | 1125 | 1125 |
| `good` | 937.5 | 938, and two of them 1876 |
| `light-played` | 687.5 | 688 |
| `poor` | 375 | 375 |

With `market` 1, a `poor` copy is worth 1. Without `market`, all of them are worth 400.

- **Save them in the same transaction as the copies and the cursor, in place of the ones from before.** They are in every answer, also when nothing else is new, so a change is heard of at the next sync. All prices in the app then follow
  the new ones at once. The days from `/portfolio/values` that became others come a moment later, and until then the two may not quite agree.
- **Before the app has any**, right after it was updated or before the first sync, every copy is worth the price as it is, as before there were shares.
- **An answer without the field** comes from a server from before this. Forget the ones that were saved: that server doesn't use any either.
- The prices from `/changes/prices` and the others are never changed by it. Show that it is worked out, and what from.

A trade goes in one request, so that all of it is saved or nothing. A quantity is the number of copies; when it goes down, the app removes the newest.

**The portfolio from before there was a server** goes to `POST /portfolio/import`: the app's entries, with `id`, `card`, `version`, `quantity` and `addedAt`. Two devices can both do it, and what they have is added together. If the same
cards were entered on both, they are there twice afterwards: the server can't know. Sending the same entry again adds nothing. Then sync without a cursor.

### Graded copies

A company has judged the card, given it a grade and sealed it in a plastic case, also called a slab. The copy then has a `grading`, and any other copy doesn't have the field:

```
{"id": "<uuid>", "card": {...}, "version": "normal", "condition": "good", "addedAt": 1907755200000,
 "grading": {"company": "psa", "grade": "9", "number": "00000000"}}
```

**The companies and grades come in every answer to `/portfolio/sync`**, beside `conditionShares`. So a new company needs no new version of the app:

```
"gradingCompanies": [
  {"code": "psa", "name": "PSA", "numberPattern": "^[0-9]{5,10}$", "numberExample": "00000000", "page": "https://www.psacard.com/cert/{number}", "grades": [
    {"code": "10", "name": "10", "title": "Gem Mint"}, {"code": "9", "name": "9", "title": "Mint"}, {"code": "8.5", "name": "8.5"}, ...,
    {"code": "authentic", "name": "Authentic"}, {"code": "authentic-altered", "name": "Authentic Altered"}]},
  {"code": "tag", "name": "TAG", "numberPattern": "^[A-Z0-9]{6,12}$", "numberExample": "A0000000", "page": "https://tagd.co/{number}", "grades": [
    {"code": "pristine-10", "name": "Pristine 10"}, {"code": "10", "name": "10", "title": "Gem Mint"}, ...]}, ...]
```

- **Save them in the same transaction as the cursor, in place of the ones from before.** They are what the app uses without a connection. Show both lists in the order they come.
- **Show a grading as the name of the company and the name of the grade**: "PSA 9", "CGC Pristine 10", "PSA Authentic". `title` is the company's own words, such as "Gem Mint". It helps when choosing, and on a drawn label. It isn't always there. None of it is
  translated: it is what is printed on the label.
- **A grade is always a company and a grade together.** `10` is the best grade at PSA, and the second best at some of the others. Never compare or sort codes as numbers: use the order of the list.
- **A code that isn't in the list**: show the code itself as the name, such as "moss 11", treat the copy as graded, and keep it. The server does the same: it keeps what is saved, gives it out, and counts it as graded. But it refuses the code in a new change.

**Changing it.** `grading` goes in an `add`, or in a `change`, alone or with the condition and the version:

```
{"id": "<uuid>", "type": "change", "copy": "<uuid>", "grading": {"company": "psa", "grade": "9", "number": "00000000"}, "at": 1907755250000}
{"id": "<uuid>", "type": "change", "copy": "<uuid>", "grading": {"company": ""}, "at": 1907755250000}
```

| What is sent | What it means |
|---|---|
| No `grading`, or `null` | Nothing is said about it, and it stays as it is. This is what an app from before gradings does |
| A company and a grade | The copy has this grading now, **all of it**. Send the number again when only the grade is changed: without it, the number is gone |
| `{"company": ""}` | The copy isn't graded any more. Nothing else may be in it |

- **Its condition is kept meanwhile**, and counts again when the grading is taken away. Nobody has to send it again.
- **Two devices, the same copy**: if one changes the condition and the other the grading, both are kept. If both change the grading, the last to arrive wins with all of it. The number of one never ends up beside the grade of the other.
- **Refused by itself with `invalid`**, while the others in the request are saved: a company that isn't in the list, a grade that the company doesn't give, a number that doesn't match, and `{}`. The copy is then as it was on the server, as with a condition.
- **If an `add` is refused, the server doesn't have the copy at all.** If it had a grading, send it again without it and with a new id for the change, so that at least the card is safe. That can only happen after the server has been put back to an older version.

**When to send it.** Only when the last answer had `gradingCompanies`. An older server refuses the *whole* request with 400 because of a field that it doesn't know. If the field goes missing one day, keep the changes that have a `grading` in the queue, and send the
others. Keep the saved list, and what copies are graded with, too.

**The first time an app sees `gradingCompanies`**, when it has none saved: send what is in the queue, and then **fetch the portfolio once more without a cursor**, as after a `410`. Before it was updated, the app has gone past copies that were graded on another
device, without seeing it, and they don't come again by themselves.

**The number on the label**

- It is text: keep the zeros in front. Before it is checked, take out spaces and make letters capital. It has to match all of `numberPattern`. Check it in the app, so that nothing is refused later. The pattern may become wider, never narrower.
- `numberExample` is invented, and can stand in an empty field. If it has only digits, so do all numbers of that company, and a keyboard with digits is enough.
- It can be left out, and be added later. A change of only the number changes no value.
- The same number twice is taken. The app can warn about it: compare company and number, as two companies can have the same number.
- **`page`** is where the user can look the number up. Put the number in place of `{number}`, and open it only when the user asks for it. It needs no account. Without a `page`, the number can't be tapped. More can come later, with no new version of the app.
- It says which slab somebody owns. Never log it, and send it nowhere else.

**The code on the label.** What is in it isn't written anywhere by the companies, so nothing here can be promised. Try it on real slabs. This is what they say:

| Company | Code | Where it leads |
|---|---|---|
| PSA | Bar code, and a QR code on the back | The bar code is read by PSA's own app to check the slab. The QR code opens the page of the number, on `psacard.com` |
| CGC | Bar code, and a QR code on the back | The page of the card, on `cgccards.com` |
| BGS | Bar code | "A bar coded serial number" |
| TAG | QR code | The report of the card, at `tagd.co` or `my.taggrading.com/card/` and the number |
| ACE | A code to scan | A page on `acegrading.com` |
| AP | QR code | The certificate, on `check.apgrading.de` |

So take what was read as text, and only ever take a number out of it. If all of it matches the `numberPattern` of the company that is chosen, that is the number. If it is an address, the host (also with `www.` in front) says which company it is, and the number is the
part of the path, or the value in the query, that matches the pattern of that company. Anything else isn't from a grading company. A bare number says nothing about the company, as many fit more than one. Never open the address: use `page`.

**What it is worth** is the price for its company and grade, `market` or else `low`, without a share for the condition. **When there is none, it is the ordinary price as it is**, and the app should say that it is for a card that isn't graded. Never use the price of another
grade, another company or another version. An app that knows nothing of these prices uses the ordinary one, as before.

### Prices for graded copies

```
GET /portfolio/graded-prices               -> {"cursor": "abc", "more": false, "prices": [
  {"card": "en/moss1-001", "version": "normal", "company": "psa", "grade": "9", "source": "slabsales", "currency": "USD", "day": "2030-06-15", "market": 4200},
  {"card": "en/moss1-001", "version": "normal", "company": "psa", "grade": "10", "source": "slabsales", "currency": "USD", "day": "2030-06-15", "market": 15000}]}
GET /portfolio/graded-prices?cursor=abc    -> only what is new since
```

**What the phone is sent**

- All such prices of **the cards that are in the user's portfolio now**, whatever the company and grade, and also when no copy of the card is graded. So when a copy is graded or its grade is changed, the phone mostly has the price already.
- After that, what is new or another. A price that was renewed comes too, when only its day is new.
- **All prices of a card when a copy of it was added, brought back or changed**, also if they are old. So ask after each `/portfolio/sync`, and a copy that is new gets its price then.
- Nothing about other cards. In trade mode, a graded card that the other person gives has no such price before it is in the user's portfolio. Show the ordinary price until then, and say so.
- These prices always need a signed-in user, also where `KORTOPIA_PUBLIC_CATALOG` is on.

**What the phone may keep**

- Save each by `card`, `version`, `company`, `grade`, `source` and `currency`, in the same transaction as the cursor. One that comes again replaces the old one, and one without amounts is gone.
- **Nothing is said when a card leaves the portfolio.** Its prices can be deleted or kept. If the card comes back, they all come again at the next sync, and until then a kept one may be too old.
- **The days before need no prices.** What the portfolio was worth is in `/portfolio/values`, where a card that is gone still counts in the days when it was there.
- On `410`, begin without a cursor, and delete those that don't come.

`day` is when the source last gave the price. It is renewed every few days, so some days ago isn't old. If more than one source has a price for the same copy, use the first by the name of the source, and then by currency, as the server does.

**An older server** answers `404`. Then there are no such prices, and a graded copy has the ordinary one. Ask again another day.

### The value of each day

```
GET /portfolio/values               -> {"cursor": "abc", "more": false, "days": [
  {"day": "2030-06-14", "source": "cardmarket", "currency": "EUR", "value": 1250, "copies": 3, "unpriced": 1, "olderPrice": 0},
  {"day": "2030-06-15", "source": "cardmarket", "currency": "EUR", "value": 1810, "copies": 4, "unpriced": 1, "olderPrice": 0, "fromPrices": 60, "fromCards": 500}]}
GET /portfolio/values?cursor=abc    -> only the days that are new, or have become another
```

It works as `/changes/prices`. Save each day by `source`, `currency` and `day`; one that comes again replaces the old one. On `410`, begin without a cursor and forget the old days.

- A day is the portfolio as it was when the day ended, with that day's prices. Today's changes along with the portfolio.
- Each copy counts with the share for the condition it had on that day, as above, or with the whole price if it was graded on that day. A new condition or grading counts from the day it was set, and so does one that is taken away. What it does
  to the value is in `fromCards`. When a share changes, all days are worked out again with the
  new one, and those that became others come.
- `unpriced` copies aren't in `value`. `olderPrice` copies are, with the last price from before, because there was none that day.
- **`fromPrices` is what the same cards went up or down, and `fromCards` is the rest**: cards that were added, removed or changed, and those that got their first price or lost it. Together they are the change since the day before. For a
  period, add them up for all days after its first.
- The days begin when a copy first had a price, so there may be none. They end with the newest delivery; the app knows the value now by itself.
- Ask after `/portfolio/sync`. The days are worked out just after the answer, so what was sent a moment ago may first be there next time.
- Send `at` with a `change` too. Without it, a version that was changed offline counts from the day it reached the server.

**With the prices for graded copies**

Without more in the request, the answer is as it always was: a graded copy counts with the ordinary price, and no day comes again because of a price for a grade. **That is what an app from before sees**: one line in one currency, where each graded copy is worth what
that app shows for it.

An app that knows these prices asks with `graded=true`:

```
GET /portfolio/values?graded=true    -> {"cursor": "abc", "more": false, "days": [
  {"day": "2030-06-15", "source": "cardmarket", "currency": "EUR", "value": 1810, "copies": 5, "unpriced": 1, "olderPrice": 0, "fromPrices": 60, "fromCards": -1250,
   "graded": [{"source": "slabsales", "currency": "USD", "value": 4200, "copies": 1, "fromPrices": 0, "fromCards": 4200}]}]}
```

- **Each copy is in one place only.** One with a price for its grade that day is in `graded`, and not in `value`, `unpriced`, `olderPrice`, `fromPrices` or `fromCards` of the day. All others are there as before. `copies` is all of them.
- Each source of ordinary prices has days of its own, and the same graded copies are in all of them. So show one source at a time, as before, and never add two together.
- **To show one line**, convert `value` and each `value` in `graded` to the currency the user has chosen, with the rates of that day, and add them up. The same goes for `fromPrices` and `fromCards`. The server never converts anything. Above, with 1.25 USD for a euro: 18.10 + 42.00 / 1.25 = 51.70 EUR.
- When the amounts are in more than one currency, the line also moves with the rates. That is what is left of a change after `fromPrices` and `fromCards`.
- **Without rates**, the two can't be added up. Then there is no line to show but the one without `graded=true`.
- A price for a grade counts from the first day there is one, until there is another or it is taken away. The days before stay as they were. It is never `olderPrice`, however many days ago it came.
- On the day a copy gets its first one, the ordinary price goes out of the day's `fromCards`, and the new one comes into that of `graded`. So it isn't taken for a rise in prices.
- `graded` is always there, and is `[]` when nothing counts with such a price. A part with 0 copies says what went that day.
- The days of a source begin when a copy first had a price from it, or one for its grade. So they can begin earlier than without `graded=true`.
- **The cursors are two different ones.** One from the other kind of request gives a `410`. So an app that is updated sends the one it has, gets a `410`, and begins again, as it does after any other.
- **An older server** pays no attention to `graded=true`. The days then come without `graded`, and `value` is all there is.

### What came of scans

A user can say yes to sending what the scanner answered, so that it can be made better. It is never the picture. The contract has every field. This is how an app does it with what it saves in `log.jsonl`.

**May it be sent?** `GET /server` has `scanResults`. If it is `false` or isn't there, as on an older server, don't ask the user, and send nothing. Otherwise ask them, and send only after a yes. Then get the number of their collection:

```
GET /me/scans     -> {"receiving": true, "collection": 1, "scans": 0, "replays": 0, "keptDays": 365, "mostScans": 10000}
```

**Send** up to 100 at a time. 50 is a good number, and the most is 256 KB in a request.

```
POST /me/scans
{"collection": 1, "scans": [
  {"id": "0b0e7c1e-52a5-5d0c-9d0a-3f6c1f0e8a11", "revision": 2, "at": 1907755200000, "app": "1.0 (12)", "system": "26.5.1", "device": "iPhone18,1", "data": "vision2-crop1/42600",
   "answer": "card", "card": "en/moss1-001", "rule": "artwork", "frames": 4, "considered": [{"card": "en/moss1-001", "similarity": 0.83}, {"card": "en/moss1-002", "similarity": 0.71}],
   "numbers": ["1/98"], "truth": "confirmed", "rightCard": "en/moss1-001"}]}

-> {"scans": 1, "replays": 0, "refused": []}
```

**The two that make it safe to send again:**

- **`id` names the scan, for good.** Make one random UUID the first time the app runs, and keep it. The `id` of a scan is then UUID version 5, with that one as the namespace and the name of the saved frame as the text. So nothing has to be saved
  for each scan, and two phones never make the same one. Don't use the name of the frame by itself: two phones can have the same.
- **`revision` says which message is the newest.** It is the number of lines in the log about that frame, with the first one: 1 for a scan that nothing was said about. The log is only added to, so it only grows. The server keeps the truth with the highest one, and it doesn't
  matter if messages come late, twice or in the wrong order. Always send the whole scan. What the scanner answered is taken the first time and never changed.

**So the app only has to remember the last `revision` that the server took of each scan**, and send those that have a higher one now. If it forgets, it can send all of them again.

| Field | From the log |
|---|---|
| `at` | The name of the frame, which is a time in milliseconds |
| `app`, `system`, `device`, `data` | The same names. **Lines from before the app saved them can't be sent** |
| `answer` | `scan` is `card`, `choose` is `asked`, `abandoned` is `gave-up` |
| `card`, `rule` | `card` and `how`, only with `card` |
| `frames` | `frames`. Leave it out where the log doesn't have it, which is all but `scan` |
| `cards` | `cards`, only with `asked` |
| `considered` | `considered`, the best 12. The card that it answered with has to be among them, or nobody can see how close it was |
| `numbers` | `numbers`. Leave out what doesn't have the form in the contract: one that hasn't means that the whole scan is refused |
| `truth`, `rightCard` | What `SavedScan` makes of the lines. `unknown` when nothing is known, and after `undone` |

- **Card ids have their language**: `en/moss1-001`. The log leaves `en/` out, and `ScanLogLine.full` puts it back.
- `picked` says nothing about what is right, but it is a line, so it counts in `revision`.
- `ms`, `similarity`, `margin` and `stamped` have no field. The server works the two in the middle out from `considered`. **A field that the contract doesn't have refuses the scan**, so that nothing gets in that nobody has thought of.
- An unknown scan can be sent too, and is never counted as right.

**What the answers mean**

| Answer | What to do |
|---|---|
| `200`, with some in `refused` | All others are saved. Never send those again with the same `revision`. `invalid`: it doesn't follow the contract. `unknown_card`: the server doesn't have one of the cards, perhaps because the app's cards are newer. `too_old`: it is older than `keptDays`. `detail` says more, for the log |
| `409 scans_deleted` | The user has deleted their scans, perhaps on another device. **Nothing was saved.** Mark all scans that were made until now as never to be sent, get the new number with `GET /me/scans`, and go on with new ones |
| `403 scans_off` | The server takes none any more. Stop asking and sending. Look at `GET /server` another day |
| `400`, `413` | The request itself is wrong, or too large. The same one never works |
| Anything else, or no network | Try again later, with the same |

`refused` has the `id` as it was sent. It is empty when it wasn't a UUID, so check that before sending.

**Deleting**: `DELETE /me/scans` deletes all of them at once, with their replays, and answers with the new collection. Save its number, and never send a scan from before again. A message that was on its way arrives with the old number and is refused. It also works
when the server takes no more. When the user takes their yes back, stop sending, and offer to delete. Deleting the user deletes them too.

**Replays** are what a version of the scanner answers for the pictures the app has saved. They make it possible to compare two versions on the same scans.

```
POST /me/scans/replays
{"collection": 1, "replays": [
  {"scan": "0b0e7c1e-52a5-5d0c-9d0a-3f6c1f0e8a11", "app": "1.1 (14)", "system": "26.5.1", "data": "vision2-crop1/42600", "answer": "asked", "cards": ["en/moss1-001", "en/moss1-002"],
   "considered": [{"card": "en/moss1-001", "similarity": 0.83}, {"card": "en/moss1-002", "similarity": 0.81}]}]}
```

- There is one for each scan, `app` and `data`. The first one is kept, and the same again changes nothing.
- **Send them for the version in use too, and not only for a new one.** The answer from the camera saw many frames and the replay only one, so they are never compared with each other. A new version needs an older one's replays beside it.
- The scan has to be there first, or the answer is `unknown_scan`. That is also what comes when the scan has been deleted because of its age, so don't send it again.
- The best time is after an update of the app or its cards, while the phone is charging.

### Signing in

`POST /auth/sign-in` gives a `key`, which belongs in the keychain. Once a week or so, `POST /auth/renew` gives a new one. Save it before using it; the old one works until then.
A `401` on anything else means that the session has ended. The app then keeps its data and its queue, and asks the user to sign in again. It must then see that it is **the same user**
(`user.id`) before it sends the queue.

With a provider (`GET /server` lists them):

1. Make a random `verifier` (43 to 128 characters) and `state`, and open
   `/auth/oidc/main/start?challenge=<SHA-256 of the verifier, base64url>&state=<state>` in `ASWebAuthenticationSession`, with the callback scheme `dk.frankbille.kortopia`.
2. It ends at `dk.frankbille.kortopia:/signed-in?code=...&state=...`, or with `error=cancelled` or `error=failed`. Check that `state` is yours.
3. `POST /auth/oidc/finish` with `code`, `verifier` and `device` within two minutes. The answer is as when signing in with a password. For a user who is signed in already, `POST /me/identities` with `code`, `verifier` and the user's `password` adds the provider to them instead.

`403 not_in_group`: a group at the provider decides who may use this server, and they aren't in it. Where that is so, the server asks the provider again while the app is in use, and the app has nothing to do for it.
The session goes on for as long as it is used now and then. If the app isn't used for some weeks, or the person is taken out of the group, it ends with a `401` like any other. Then sign in with the provider again: it is the same user.
`expiresAt` is when it ends if the app isn't used, and moves along when it is. So don't sign out because of it. A password, or another provider, can answer `403 use_provider`, which means that it takes the provider that decides.

Don't renew the key and add a provider (`POST /me/identities`) at the same time: adding one ends a new key that hasn't been used yet, and the app would have to sign in again.

`503 unavailable` can be the answer to anything: the server can't reach its database. Try again later. Only a `401` means signed out.

`403 no_user`: the provider knows them, but there is no user here. An administrator makes one with the same email, or they sign in with a password and add the provider. If their account at the
provider was made again, an administrator uses `DELETE /admin/users/{user}/identities`.

### The user's own picture

```
GET /me    -> {"id": "...", "username": "mira", ..., "picture": "https://id.example.org/people/1/picture.png"}
```

`picture` is where the provider that the user signs in with keeps their profile picture. It is also in `user` in the answers to a sign-in and to `/auth/renew`, and in that of `POST /me/identities`. Nobody but the user gets it.
The server only passes the address on. The app loads the picture itself, straight from the provider.

**When it is missing**, there is no picture, so show the letter: the user signs in with a password only, the provider has no picture of them, or the server is older than this. With several providers, it is the picture of the one that was added
first and has any.

**When it can change**: every time the server hears from the provider. That is at a sign-in, and about once an hour while the app is in use, if a group at the provider decides who may use the server. Without such a group it is only at a sign-in.
The server asks beside a request and nobody waits for it, so what is new is first in the *next* answer from `/me`. So ask `/me` each time the app is opened, and the user never has to sign out to get a picture.
When the provider can't be reached, `picture` stays as it was. It only goes away when the provider has answered that there is none.

**The picture can be another one while the address is the same.** Pocket ID works that way: the address never changes, so the app can't see from `/me` that there is a new picture. It has to load it again now and then:

1. After `/me`, load it if there is no copy, if the address is another than the copy was loaded from, or if it was last loaded more than a day ago. Also when the settings are opened, if that is more than 15 minutes ago.
2. Send an ordinary `GET` to the address, **without the `Authorization` header**: it is another server, and must never see the session's key. No sign-in is needed. Follow redirects only to `https`.
3. If the provider gives an `ETag` or `Last-Modified`, send it back the next time, and `304` means that nothing is new. `URLSession` does it by itself with its ordinary cache. Pocket ID gives neither, but `Cache-Control: public, max-age=900`, so
   compare what came with the copy.
4. Save a copy in the app, together with the address, and show only the copy. So it is there offline too.

| What happens | What the app does |
|---|---|
| `200` with a picture that can be opened | Replaces the copy |
| `304`, or the same bytes | Keeps the copy, and remembers that it was looked at now |
| No network, a `5xx`, `429` or a time-out | Keeps the copy, and tries again the next time |
| `404` or `410`, or something that isn't a picture | Deletes the copy and shows the letter. Tries again after a day |
| `/me` answers without `picture` | Deletes the copy and shows the letter |
| `/me` doesn't answer, or not with a `200` | Changes nothing |
| The user signs out, or another one signs in | Deletes the copy, also from the cache of `URLSession` |

- Take any size and shape: cut it to a square in the middle, make it as small as it is shown, and stop loading at 10 MB. Pocket ID's are PNG of 300 x 300.
- **Pocket ID gives everybody an address**, also those who never chose a picture: it then draws one with their initials, or shows the one its administrator has chosen for all. A picture that is removed there becomes that one again, at the same address.
  The app can't tell the difference, and shows it like any other picture.
- Anybody who has the address can load the picture. Don't log it, and don't send it anywhere else.

### A Swift client from the contract

[swift-openapi-generator](https://github.com/apple/swift-openapi-generator) makes one from `api/openapi.yaml`.

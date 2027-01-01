#!/usr/bin/env python3
"""Measures a server with generated data of a realistic size: 25,000 cards in 250 sets, a year of prices, 1,000 copies in a portfolio.

    scripts/measure.py [image] [days]

With more than 365 days, only the cards of the portfolio have prices further back than a year. Starts containers of its own
(kortopia-measure...), and removes them with their data afterwards. Nothing in the data is real. Don't run two at once for
numbers to keep: they disturb each other.

The year isn't quite whole: two days are missing, one came only in part, and a few prices are 12 times as high for one day. A server that
works out totals of prices for each day is measured with its pages about them; from a version before, that is left out.

After the API has been measured, about 22,000 cards in Japanese and Traditional Chinese come in, some prices and cards go away, and pictures are
put straight into the database (only their names: there are no files), each with a fingerprint. The pages of the backoffice are measured with all of that.
"""
import base64, collections, concurrent.futures, gzip, hashlib, json, os, random, re, secrets, subprocess, sys, threading, time, urllib.error, urllib.request, uuid

IMAGE = sys.argv[1] if len(sys.argv) > 1 else "ghcr.io/frankbille/kortopia-server:latest"
APP, DB, NET, VOLUME = (f"kortopia-measure{part}" for part in ("", "-db", "-net", "-data"))
PORT, PASSWORD, DB_PASSWORD = 18099, secrets.token_hex(16), secrets.token_hex(16)
SETS, CARDS, DAYS, TODAY = 250, 100, int(sys.argv[2]) if len(sys.argv) > 2 else 365, int(time.time()) // 86400
pick = random.Random(1)


def sh(*command, check=True):
    done = subprocess.run(command, capture_output=True, text=True)
    if check and done.returncode: sys.exit(f"{' '.join(command[:4])}: {done.stderr}")
    return done.stdout + done.stderr


def clean():
    for name in (APP, DB): sh("docker", "rm", "-f", "-v", name, check=False)
    sh("docker", "volume", "rm", VOLUME, check=False), sh("docker", "network", "rm", NET, check=False)


def call(method, path, body=None, key=None, kind="application/json"):
    """The answer, seconds, and bytes on the wire."""
    headers = {"Accept-Encoding": "gzip", **({"Authorization": "Bearer " + key} if key else {})}
    if body is not None:
        lines = isinstance(body, list)
        body = gzip.compress("\n".join(map(json.dumps, body)).encode(), 6) if lines else json.dumps(body).encode()
        headers |= {"Content-Type": "application/x-ndjson", "Content-Encoding": "gzip"} if lines else {"Content-Type": kind}
    start = time.perf_counter()
    with urllib.request.urlopen(urllib.request.Request(f"http://localhost:{PORT}/api/v1{path}", body, headers, method=method), timeout=300) as answer:
        data = answer.read()
        seconds = time.perf_counter() - start
        wire = len(data)
        if answer.headers.get("Content-Encoding") == "gzip": data = gzip.decompress(data)
    return json.loads(data) if data else None, seconds, wire, len(body or b"")


def call_lines(path, key):
    """How many lines of JSON, seconds, and bytes on the wire."""
    start = time.perf_counter()
    with urllib.request.urlopen(urllib.request.Request(f"http://localhost:{PORT}/api/v1{path}", headers={"Accept-Encoding": "gzip", "Authorization": "Bearer " + key}), timeout=300) as answer:
        data = answer.read()
        seconds, wire = time.perf_counter() - start, len(data)
        if answer.headers.get("Content-Encoding") == "gzip": data = gzip.decompress(data)
    return len(data.splitlines()), seconds, wire


def report(what, seconds, size=None, note=""):
    print(f"| {what} | {f'{seconds:.1f} s' if seconds >= 1 else f'{seconds * 1000:.0f} ms'} | {'' if size is None else f'{size:,} B' if size < 1000 else f'{size / 1000:,.0f} KB'} | {note} |", flush=True)


def start():
    settings = ["-e", "KORTOPIA_ADMIN_USERNAME=keeper", "-e", "KORTOPIA_ADMIN_PASSWORD=" + PASSWORD, "-e", "KORTOPIA_EXCHANGE_RATES=false"]
    # The backoffice, with a provider that isn't there: it is only asked when somebody signs in.
    for name, value in {"PUBLIC_URL": f"http://localhost:{PORT}", "OIDC_MAIN_ISSUER": "http://localhost:1", "OIDC_MAIN_CLIENTID": "measure", "OIDC_MAIN_ADMINSGROUP": "admins"}.items():
        settings += ["-e", f"KORTOPIA_{name}={value}"]
    settings += ["-e", f"KORTOPIA_DB_URL=jdbc:postgresql://{DB}:5432/kortopia", "-e", "KORTOPIA_DB_USER=kortopia", "-e", "KORTOPIA_DB_PASSWORD=" + DB_PASSWORD]
    begin = time.perf_counter()
    sh("docker", "run", "-d", "--name", APP, "--network", NET, "--cpus", "2", "-p", f"127.0.0.1:{PORT}:8080", "-v", VOLUME + ":/data", *settings, IMAGE)
    return answering(begin)


def answering(begin):
    """Waits until the server answers, and says how long it took."""
    while True:
        try:
            urllib.request.urlopen(f"http://localhost:{PORT}/actuator/health", timeout=2)
            return time.perf_counter() - begin
        except OSError:
            if time.perf_counter() - begin > 60: sys.exit(sh("docker", "logs", APP))
            time.sleep(0.05)


def memory(name): return sh("docker", "stats", "--no-stream", "--format", "{{.MemUsage}}", name).split("/")[0].strip()


def all_changes(kind, key, cursor=""):
    """As a phone does it: asks until there is no more."""
    rows = seconds = size = 0
    while True:
        page, took, wire, _ = call("GET", f"/changes/{kind}?limit=5000&cursor={cursor}", key=key)
        rows, seconds, size, cursor = rows + len(page[kind]), seconds + took, size + wire, page["cursor"]
        if not page["more"]: return rows, seconds, size, cursor


def day(offset):  return time.strftime("%Y-%m-%d", time.gmtime((TODAY + offset) * 86400))


SYLLABLES = "ba be bi bo da de du fa fe go ka ki ko la le li lo ma me mi mo na ne no pa pe pi ra re ri ro sa se so ta te ti to va ve".split()
def word(): return "".join(pick.choice(SYLLABLES) for _ in range(pick.randint(2, 4))).capitalize()


people = [f"{word()} {word()}" for _ in range(300)]
sets = [{"id": f"en/gen{s}", "name": f"{word()} {word()}", "series": word(), "releaseDate": day(-20 * s), "official": CARDS} for s in range(SETS)]
cards = [{
    "id": f"en/gen{s}-{n:03}", "set": f"en/gen{s}", "name": word() + pick.choice(["", "", " ex", " the Bold"]), "number": f"{n:03}", "printed": f"{n}/{CARDS}", "position": n,
    "versions": pick.choice([["normal", "reverse"], ["normal", "reverse"], ["holo", "reverse"], ["holo"], ["normal"]]), "illustrator": pick.choice(people), "rarity": pick.choice(["Common", "Uncommon", "Rare"]),
    "references": [{"source": "cardmarket", "id": str(pick.randint(100000, 999999))}],
    "extra": {"hp": pick.randint(3, 30) * 10, "types": [word()], "attacks": [{"name": word(), "damage": 30, "effect": " ".join(word() for _ in range(12))}]},
} for s in range(SETS) for n in range(1, CARDS + 1)]
amounts = {(c["id"], v): int(pick.lognormvariate(4, 1.6)) + 2 for c in cards for v in c["versions"]}


def prices(): return [{"card": card, "version": version, "market": market, "low": market * 6 // 10} for (card, version), market in amounts.items()]


def move():
    """The next day: half of the prices are a little different."""
    for key, market in amounts.items():
        if pick.random() < 0.5: amounts[key] = max(2, int(market * pick.uniform(0.9, 1.12)) + 1)


KANA = "ア イ ウ エ オ カ キ ク ケ コ サ シ ス セ ソ タ チ ツ テ ト ナ ニ ヌ ネ ノ ハ ヒ フ ヘ ホ マ ミ ム メ モ ラ リ ル レ ロ ガ ギ グ ゲ ゴ".split()
HAN = "山水火木金土風雲雷電光影星月日花草林森石海湖河泉龍虎鳥魚馬羊鹿熊狼鶴龜春夏秋冬東西南北天地紅藍青白黑"
def kana(): return "".join(pick.choice(KANA) for _ in range(pick.randint(2, 5)))
def han(): return "".join(pick.choice(HAN) for _ in range(pick.randint(2, 4)))


def more_languages():
    """Sets and cards in Japanese and Traditional Chinese, and some sets that no card is in. Drawn after all the other data, so that stays as it was."""
    new_sets, new_cards = [], []
    for language, count, name in (("ja", 120, kana), ("zh-tw", 100, han)):
        series = [name() for _ in range(10)]
        for s in range(count):
            official = None if s % 20 == 19 else 80 if s % 3 == 0 else CARDS
            new_sets.append({"id": f"{language}/gen{s}", "name": name(), "names": {"en": f"{word()} {word()}"}, "series": series[s % 10], "releaseDate": day(-30 * s), **({"official": official} if official else {})})
            new_cards += [{
                "id": f"{language}/gen{s}-{n:03}", "set": f"{language}/gen{s}", "name": name(), "names": {"en": word()}, "number": f"{n:03}", "printed": f"{n}/{official}" if official else f"{n}", "position": n,
                "versions": pick.choice([["normal", "reverse"], ["holo"], ["normal"]]), "illustrator": pick.choice(people), "rarity": pick.choice(["Common", "Uncommon", "Rare"]),
                "references": [{"source": "cardmarket", "id": str(pick.randint(100000, 999999))}],
                "extra": {"hp": pick.randint(3, 30) * 10, "types": [word()], "attacks": [{"name": word(), "damage": 30, "effect": " ".join(word() for _ in range(12))}]},
            } for n in range(1, CARDS + 1)]
    new_sets += [{"id": f"en/bare{s}", "name": f"{word()} {word()}", "series": word(), "releaseDate": day(-7 * s), "official": CARDS} for s in range(5)]
    return new_sets, new_cards


def add_pictures():
    """Only what the database knows of them. 97 in 100 English cards, 40 in 100 Japanese (40 whole sets and half of 16 more), no Chinese. While the server is stopped."""
    def among(numbers): return ",".join(f"'ja/gen{s}'" for s in numbers)
    chosen = f"(language = 'en' AND position NOT IN (17, 53, 89)) OR set_id IN ({among(range(40))}) OR (set_id IN ({among(range(40, 56))}) AND position <= 50)"
    statements = [f"UPDATE card SET small_image = md5(id) || md5(id || 's'), large_image = md5(id || 'l') || md5(id) WHERE {chosen}"]
    statements += [f"INSERT INTO card_image SELECT id, '{size}', {size}_image, 'image/jpeg', {rest}, 0 FROM card WHERE {size}_image IS NOT NULL"
                   for size, rest in (("small", "20000, 245, 337, TRUE"), ("large", "100000, 600, 825, FALSE"))]
    # A fingerprint for each picture. The pages only count them, so it doesn't matter that they are all alike.
    if has_table("card_fingerprint"):
        statements += ["""INSERT INTO card_fingerprint SELECT 'vision2-crop1', id, language, 1, '["' || large_image || '"]', decode(repeat('00', 3072), 'hex'), 1 FROM card WHERE large_image IS NOT NULL""", "VACUUM ANALYZE card_fingerprint"]
    psql(*statements, "VACUUM ANALYZE card, card_index, card_image, card_set, price_series")


def psql(*statements):
    return sh("docker", "exec", DB, "psql", "-qAt", "-v", "ON_ERROR_STOP=1", "-U", "kortopia", *(part for statement in statements for part in ("-c", statement)))


def has_table(name):
    """A version before may not have it."""
    return psql(f"SELECT to_regclass('{name}') IS NOT NULL").strip() == "t"


def fill(held):
    """The days straight into the database: through the API that would take many minutes. Before the last year, only for the [held] cards."""
    first, last, year = TODAY - DAYS - 1, TODAY - 2, TODAY - min(DAYS, 365) - 1
    # Two days are missing, one came only in part (3 series of 10), and 1 price a day in 40,000 is 12 times as high.
    missing, part = f"{TODAY - 40}, {TODAY - 53}", TODAY - 20
    amount = "(CAST(s.market AS BIGINT) * (80 + ((s.id * 7 + d.day * 13) % 40)) / 100 * (CASE WHEN (s.id * 31 + d.day * 17) % 40000 = 0 THEN 12 ELSE 1 END))"
    odd = f"d.day NOT IN ({missing}) AND (d.day <> {part} OR s.id % 10 < 3)"
    # Day by day, as deliveries leave it: the oldest first.
    ranges = [(year, last, odd)]
    if first < year: ranges.insert(0, (first, year - 1, f"{odd} AND s.card_id IN (%s)" % ",".join(f"'{card['id']}'" for card in held)))
    inserts = [f"INSERT INTO price_point SELECT s.id, d.day, {amount}, {amount} / 2 FROM generate_series({a}, {b}) d(day) CROSS JOIN price_series s WHERE {where} ORDER BY d.day, s.id" for a, b, where in ranges]
    by_day = has_table("price_point_day")
    psql("SET session_replication_role = replica", "ALTER TABLE price_point DROP CONSTRAINT price_point_pkey", "DROP INDEX IF EXISTS price_point_day",
         "SET work_mem = '1GB'", *inserts, "SET maintenance_work_mem = '1GB'", "ALTER TABLE price_point ADD PRIMARY KEY (series_id, day)",
         *(["CREATE INDEX price_point_day ON price_point (day)"] if by_day else []), "VACUUM ANALYZE price_point")
    rows, size = map(int, psql("SELECT count(*), pg_total_relation_size('price_point') FROM price_point").strip().split("|"))
    what = "A year of prices" if DAYS == 365 else f"{DAYS:,} days of prices" + (", before the last year only for the cards of the portfolio" if DAYS > 365 else "")
    print(f"\n{what}: {rows:,} rows, {size / 1e9:.2f} GB on disk, {size / rows:.0f} bytes a row\n\n| What | Time | Sent | |\n|---|---|---|---|")


def fill_graded():
    """One every third day for the graded cards there are prices for."""
    psql("INSERT INTO graded_price_point SELECT s.id, d.day, (CAST(s.market AS BIGINT) * (80 + ((s.id * 7 + d.day * 13) % 40)) / 100), NULL "
         f"FROM generate_series({TODAY - DAYS}, {TODAY - 4}, 3) d(day) CROSS JOIN graded_price_series s", "VACUUM ANALYZE graded_price_point", "VACUUM ANALYZE graded_price_series",
         "UPDATE portfolio_value_work SET from_day = 0, marks = marks + 1")
    rows, size = map(int, psql("SELECT count(*), pg_total_relation_size('graded_price_point') FROM graded_price_point").strip().split("|"))
    print(f"| One every third day for them, straight into the database | | | {rows:,} rows, {size / 1e6:.0f} MB on disk |", flush=True)


def all_values(key, cursor="", more=""):
    """The days that are new or changed, seconds, bytes and the next cursor."""
    days, seconds, size = [], 0, 0
    while True:
        page, took, wire, _ = call("GET", f"/portfolio/values?cursor={cursor}{more}", key=key)
        days, seconds, size, cursor = days + page["days"], seconds + took, size + wire, page["cursor"]
        if not page["more"]: return days, seconds, size, cursor


def wait_values(key, cursor="", there=bool, more=""):
    """Asks until the days are [there], as they are worked out after the answer. The seconds it took, and the days."""
    begin = time.perf_counter()
    while True:
        days = all_values(key, cursor, more)[0]
        if there(days): return time.perf_counter() - begin, days
        if time.perf_counter() - begin > 300: sys.exit("The value of the days never came: " + sh("docker", "logs", "--tail", "50", APP))
        time.sleep(0.02)


def open_backoffice():
    """The key of a session that is put straight into the database. Only while the server is stopped."""
    key = "kpb_" + secrets.token_urlsafe(32)
    hashed = base64.urlsafe_b64encode(hashlib.sha256(key.encode()).digest()).decode().rstrip("=")
    row = f"INSERT INTO backoffice_session VALUES ('measure', '{hashed}', 'main', 'http://localhost:1', 'nobody', 'admins', 'measure', 0, {(TODAY + 9) * 86400_000})"
    psql(row)
    return key


def page(path, key, may_be_missing=False):
    """Seconds, bytes on the wire, and the text."""
    request = urllib.request.Request(f"http://localhost:{PORT}{path}", headers={"Accept-Encoding": "gzip", "Cookie": "kortopia-backoffice=" + key})
    begin = time.perf_counter()
    try:
        with urllib.request.urlopen(request, timeout=300) as answer:
            data = answer.read()
            seconds = time.perf_counter() - begin
            assert answer.status == 200 and answer.url.endswith(path), f"{path} asks to sign in"
            text = (gzip.decompress(data) if answer.headers.get("Content-Encoding") == "gzip" else data).decode()
    except urllib.error.HTTPError as error:
        if may_be_missing and error.code == 404: return None
        sys.exit(f"{path}: {error.code}\n" + sh("docker", "logs", "--tail", "80", APP))
    return seconds, len(data), text


def days_worked_out(key):
    """Waits until the totals of all days are there. False from a server that has no pages about prices."""
    begin = time.perf_counter()
    while True:
        time.sleep(0.5)  # Also before the first time: right after a start, the server may not yet have seen which days there are.
        answer = page("/backoffice/prices", key, may_be_missing=True)
        if answer is None: return False
        if "still being worked out" not in answer[2]: return True
        if time.perf_counter() - begin > 300: sys.exit("The days were never worked out: " + sh("docker", "logs", "--tail", "50", APP))


def sizes():
    """Of the whole database, and of what the totals of each day need."""
    tables = ["price_day", "price_jump", "price_day_work"]
    total = int(psql("SELECT pg_database_size('kortopia')"))
    parts = [(name, int(psql(f"SELECT pg_total_relation_size('{name}')"))) for name in tables if has_table(name)]
    if has_table("price_point_day"): parts.append(("price_point_day", int(psql("SELECT pg_relation_size('price_point_day')"))))
    print(f"\nThe database: {total / 1e6:,.0f} MB." + (" Of that " + ", ".join(f"{name} {size / 1e6:,.2f} MB" for name, size in parts) + "." if parts else ""))


def noon(days_ago): return (TODAY - days_ago) * 86400_000 + 36000_000


clean()
try:
    sh("docker", "network", "create", NET), sh("docker", "volume", "create", VOLUME)
    sh("docker", "run", "-d", "--name", DB, "--network", NET, "--cpus", "2", "-e", "POSTGRES_USER=kortopia", "-e", "POSTGRES_PASSWORD=" + DB_PASSWORD, "postgres:18-alpine")
    while "accepting" not in sh("docker", "exec", DB, "pg_isready", "-h", "127.0.0.1", "-U", "kortopia", check=False): time.sleep(0.2)
    print(f"{len(sets)} sets, {len(cards):,} cards, {len(amounts):,} prices a day\n\n| What | Time | Sent | |\n|---|---|---|---|")
    report("Start with an empty database, until it answers", start())
    empty = memory(APP)
    admin = call("POST", "/auth/sign-in", {"login": "keeper", "password": PASSWORD, "device": "measure"})[0]["key"]
    sync = call("POST", "/admin/sync-keys", {"name": "measure"}, admin)[0]["key"]

    def deliver(what, path, lines):
        answer, seconds, _, size = call("POST", path, lines, sync)
        report(what, seconds, size, f"{answer['added']:,} added, {answer['changed']:,} changed, {answer['unchanged']:,} unchanged" + (f", {answer['removed']:,} removed" if answer["removed"] else ""))
        assert answer["refusedCount"] == 0, answer
    deliver("Deliver all sets", "/ingest/sets", sets)
    deliver("Deliver all cards", "/ingest/cards", cards)
    deliver("The same cards again", "/ingest/cards", cards)
    path = "/ingest/prices?source=cardmarket&currency=EUR&day="
    deliver("Deliver the first day's prices", path + day(-1), prices())
    held = pick.sample(cards, 1000)
    fill(held)
    first_cards, first_prices = all_changes("cards", admin), all_changes("prices", admin)
    report("A phone's first sync: all cards", first_cards[1], first_cards[2], f"{first_cards[0]:,} cards")
    report("A phone's first sync: all prices", first_prices[1], first_prices[2], f"{first_prices[0]:,} prices")
    def add(c, at): return {"id": str(uuid.uuid4()), "type": "add", "copy": str(uuid.uuid4()), "version": c["versions"][0], "at": at, "card": {
        "id": c["id"], "name": c["name"], "number": c["printed"], "setID": c["set"][3:], "setName": "Generated", "versions": c["versions"]}}
    copies = [add(c, noon(DAYS - n * DAYS // 1000)) for n, c in enumerate(held)]
    mine, seconds, _, size = call("POST", "/portfolio/sync", {"changes": copies}, admin)
    report("Move a portfolio of 1,000 copies up", seconds, size)
    def held_on(last, count): return lambda days: any(d["day"] == last and d["copies"] == count for d in days)
    seconds, days = wait_values(admin, there=held_on(day(-1), 1000))
    report(f"The value of every day after that, 1,000 copies and {DAYS:,} days", seconds, note=f"{len(days):,} days")
    _, seconds, size, _ = call("POST", "/portfolio/sync", {"changes": []}, admin)
    report("Get it on a new phone", seconds, size)
    # Along the way, 50 copies became another version and 30 were removed.
    def later(copy, days): return min(copy["at"] + days * 86400_000, noon(1) + 3600_000)
    changed_copies = [c for c in copies if len(c["card"]["versions"]) > 1][::7][:50]
    removed_copies = [c for c in copies if c not in changed_copies][5::30][:30]
    alterations = [{"id": str(uuid.uuid4()), "type": "change", "copy": c["copy"], "version": c["card"]["versions"][1], "at": later(c, 30)} for c in changed_copies]
    alterations += [{"id": str(uuid.uuid4()), "type": "remove", "copy": c["copy"], "at": later(c, 60)} for c in removed_copies]
    mine = call("POST", "/portfolio/sync", {"changes": alterations, "cursor": mine["cursor"]}, admin)[0]
    assert not mine["refused"] and len(alterations) == 80, mine["refused"]
    wait_values(admin, there=held_on(day(-1), 970))
    days, seconds, size, cursor = all_values(admin)
    report("A phone's first sync: the value of all days", seconds, size, f"{len(days):,} days")
    move()
    # 300 of the copies were graded along the way. There are prices for 500 cards, each for 12 grades.
    graded_copies = [c for c in copies if c not in changed_copies and c not in removed_copies][:300]
    gradings = [{"id": str(uuid.uuid4()), "type": "change", "copy": c["copy"], "grading": {"company": "psa", "grade": "9"}, "at": later(c, 10)} for c in graded_copies]
    answer, seconds, _, size = call("POST", "/portfolio/sync", {"changes": gradings, "cursor": mine["cursor"]}, admin)
    assert not answer["refused"], answer["refused"]
    report("Grade 300 copies", seconds, size)
    mine, has_graded = answer, has_table("graded_price_series")
    time.sleep(3)  # Until the days are worked out: most of them stay the same, so there is nothing to wait for.
    if has_graded:
        priced_cards = [c["card"]["id"] for c in graded_copies] + [c["id"] for c in cards if c["id"] not in {h["id"] for h in held}][:200]
        version_of = {c["id"]: c["versions"][0] for c in cards}
        def graded_prices(by): return [{"card": c, "version": version_of[c], "company": company, "grade": grade, "market": amounts[c, version_of[c]] * (n + 2) + by}
                                       for c in priced_cards for n, (company, grade) in enumerate((company, grade) for company in ("psa", "cgc") for grade in ("10", "9", "8", "7", "6", "5"))]
        graded_path = "/ingest/graded-prices?source=slabsales&currency=USD&day="
        deliver("Deliver prices for 500 graded cards, 12 grades each", graded_path + day(-3), graded_prices(0))
        wait_values(admin, there=lambda days: any(part["copies"] == 300 for part in days[-1]["graded"]), more="&graded=true")
        graded_cursor = all_values(admin, more="&graded=true")[3]
        fill_graded()
        deliver("Another day of them", graded_path + day(-1), graded_prices(1))
        report(f"The value of all {DAYS:,} days with them, after the delivery's answer", wait_values(admin, graded_cursor, lambda days: any(d["day"] < day(-min(100, DAYS // 4)) for d in days), "&graded=true")[0])
        deliver("The same again", graded_path + day(-1), graded_prices(1))
        lines = call_lines("/ingest/graded-cards", sync)
        report("The list of which graded cards need a price", lines[1], lines[2], f"{lines[0]:,} lines")
        days, seconds, size, _ = all_values(admin, more="&graded=true")
        report("A phone's first sync: the value of all days, with graded=true", seconds, size, f"{len(days):,} days")
        answer, seconds, size, _ = call("GET", "/portfolio/graded-prices", key=admin)
        report("A phone's first sync: prices for graded copies", seconds, size, f"{len(answer['prices']):,} prices")
        times = sorted(call("GET", "/portfolio/graded-prices?cursor=" + answer["cursor"], key=admin)[1:3] for _ in range(50))
        report("Daily sync: prices for graded copies, when nothing changed (median of 50)", *times[25])
        one = {"id": str(uuid.uuid4()), "type": "change", "copy": graded_copies[0]["copy"], "condition": "good", "at": noon(1)}
        mine = call("POST", "/portfolio/sync", {"changes": [one], "cursor": mine["cursor"]}, admin)[0]
        found, seconds, size, _ = call("GET", "/portfolio/graded-prices?cursor=" + answer["cursor"], key=admin)
        report("The same after one copy changed", seconds, size, f"{len(found['prices'])} prices")
    days, _, _, cursor = all_values(admin)
    deliver("The next day's prices, with a year in the database" if DAYS == 365 else f"The next day's prices, with {DAYS:,} days in the database", path + day(0), prices())
    report("The value of the new day, after the delivery's answer", wait_values(admin, cursor, held_on(day(0), 970))[0])
    days, seconds, size, cursor = all_values(admin, cursor)
    report("Daily sync: the value of the new day", seconds, size, f"{len(days):,} day")
    days, seconds, size, cursor = all_values(admin, cursor)
    report("Daily sync: the value, when nothing changed", seconds, size, f"{len(days):,} days")
    deliver("The same day again", path + day(0), prices())
    changed = all_changes("prices", admin, first_prices[3])
    report("Daily sync: prices", changed[1], changed[2], f"{changed[0]:,} changed")
    nothing = all_changes("cards", admin, first_cards[3])
    report("Daily sync: cards, when nothing changed", nothing[1], nothing[2])
    _, seconds, size, _ = call("POST", "/portfolio/sync", {"changes": [], "cursor": mine["cursor"]}, admin)
    report("Daily sync: portfolio, when nothing changed", seconds, size)
    old = [call("POST", path + day(-DAYS - 1 - n), prices(), sync) for n in range(1, 6)]
    assert all(answer["refusedCount"] == 0 and answer["added"] for answer, *_ in old), old
    report("Import of 5 old days, one after the other", sum(seconds for _, seconds, *_ in old) / 5, old[0][3], "each, on average")
    times = sorted(call("GET", f"/sets/en/gen{n}", key=admin)[1:3] for n in range(100))
    report("A full set of 100 cards (median of 100)", times[50][0], times[50][1])
    times = sorted(call("GET", f"/cards/en/gen{n}-001/prices/history", key=admin)[1:3] for n in range(100))
    report("A year of prices for a card (median of 100)", times[50][0], times[50][1])
    with concurrent.futures.ThreadPoolExecutor(5) as phones:
        begin = time.perf_counter()
        list(phones.map(lambda _: (all_changes("cards", admin), all_changes("prices", admin)), range(5)))
        report("Five phones' first sync at the same time", time.perf_counter() - begin)
    _, seconds, size, _ = call("POST", "/portfolio/sync", {"changes": [add(held[0], noon(365))], "cursor": mine["cursor"]}, admin)
    report("A copy added a year ago, late from a phone: the sync", seconds, size)
    seconds, days = wait_values(admin, cursor, held_on(day(0), 971))
    report("A copy added a year ago: until the days are right", seconds, note=f"{len(days):,} days changed")
    used, used_db = memory(APP), memory(DB)
    # For the backoffice: more languages, and things that are missing.
    new_sets, new_cards = more_languages()
    deliver("Deliver sets in two more languages, and 5 without cards", "/ingest/sets", new_sets)
    deliver("Deliver their cards", "/ingest/cards", new_cards)
    kept = {c["id"] for c in held}
    gone = pick.sample([c for c in cards if c["id"] not in kept], 400)
    unpriced = [{"card": c["id"], "version": v} for c in gone[300:] for v in c["versions"]]
    japanese = [{"card": c["id"], "version": v, "market": market, "low": market * 6 // 10} for c in new_cards
                if c["set"].startswith("ja/") and pick.random() < 0.6 for v in c["versions"] for market in [int(pick.lognormvariate(4, 1.6)) + 2]]
    deliver("Prices for Japanese cards, and none any more for 100 English", path + day(0), japanese + unpriced)
    deliver("Remove 300 cards", "/ingest/cards?allowRemovals=300", [{"id": c["id"], "removed": True} for c in gone[:300]])
    cursor_now = all_changes("cards", admin, first_cards[3])[3]
    sh("docker", "stop", APP), sh("docker", "rm", APP)
    backoffice = open_backoffice()
    add_pictures()
    # As at the first start of a version that has them: no day is worked out.
    for table in ("price_day_work", "price_day", "price_jump"):
        if has_table(table): psql(f"DELETE FROM {table}")
    report("Start with all this in the database", start())
    begin = time.perf_counter()
    while "has just started" in page("/backoffice/cards", backoffice)[2]:
        if time.perf_counter() - begin > 300: sys.exit("The cards were never looked through: " + sh("docker", "logs", "--tail", "50", APP))
        time.sleep(0.2)
    report("After that, until the cards have been looked through", time.perf_counter() - begin)
    priced = days_worked_out(backoffice)
    if priced: report("After that, until all days are worked out", time.perf_counter() - begin)
    # The two syllables that are in the most names.
    names = [n.lower() for c in cards + new_cards for n in (c["name"], c.get("names", {}).get("en", ""))]
    often = collections.Counter(a + b for a in SYLLABLES for b in SYLLABLES for n in names[::20] if a + b in n).most_common(1)[0][0]
    pages = {
        "overview": "", "all languages": "/cards", "a language": "/cards/en", "a language, least complete first": "/cards/en?sort=printed", "a set": "/cards/en/set/gen5",
        "a card": "/cards/en/card/gen5-001", "search for a name": f"/cards?q={often}", "search that finds nothing": "/cards?q=xqzxqz", "what is missing": "/missing",
        "cards without a picture": "/missing/pictures", "cards without a price": "/missing/prices", "all cards without a price, last page": "/missing/prices?show=all&page=9999",
        "sets where no card has a price": "/missing/prices?show=sets", "sets without cards": "/missing/sets", "removed cards": "/missing/removed",
    }
    if has_graded: pages |= {"graded cards without a price": "/missing/graded", "a card with prices for grades": f"/cards/{priced_cards[0].split('/')[0]}/card/{priced_cards[0].split('/', 1)[1]}"}
    if priced:
        pages |= {
            "prices": "/prices", "prices over all days": "/prices?period=all", "prices day by day": "/prices/days", "largest changes": "/prices/changes",
            "largest changes in a month by percent": "/prices/changes?since=month&by=percent&least=0", "look like faults": "/prices/faults?period=all",
        }
    users = page("/backoffice/users", backoffice, may_be_missing=True)
    if users: pages |= {"users": "/users", "a user with 1,000 cards": re.search(r"/backoffice(/users/[0-9a-f-]{36})", users[2])[1], "sync keys": "/keys", "deliveries": "/deliveries", "maintenance": "/maintenance"}
    for what, address in pages.items():
        first, times = page("/backoffice" + address, backoffice), sorted(page("/backoffice" + address, backoffice)[:2] for _ in range(30))
        report(f"Backoffice: {what} (median of 30)", *times[15], f"{first[0] * 1000:.0f} ms the first time")
    seconds, size, text = page("/backoffice/missing/prices/csv?show=all", backoffice)
    report("Backoffice: all cards without a price as CSV (once)", seconds, size, f"{len(text.splitlines()):,} lines")

    def phone():
        """A daily sync of the cards and opening a set, each the median of 50."""
        for what, request in {"cards, when nothing changed": lambda n: f"/changes/cards?limit=5000&cursor={cursor_now}", "a full set of 100 cards": lambda n: f"/sets/en/gen{n}"}.items():
            yield what, sorted(call("GET", request(n), key=admin)[1:3] for n in range(50))[25]
    alone, done, asked = dict(phone()), threading.Event(), []
    def browse(n):
        while not done.is_set(): asked.append(page(rotation[n % len(rotation)], backoffice)[0])
    rotation = ["/backoffice/cards", "/backoffice/missing/prices"] + (["/backoffice/prices", "/backoffice/prices/changes"] if priced else [])
    with concurrent.futures.ThreadPoolExecutor(4) as browsers:
        running = [browsers.submit(browse, n) for n in range(4)]
        try:
            time.sleep(1)
            for what, (seconds, size) in phone():
                report(f"While 4 ask for pages: {what} (median of 50)", seconds, size, f"{alone[what][0] * 1000:.0f} ms alone")
        finally: done.set()
        for one in running: one.result()
    print(f"\nPages asked for meanwhile: {len(asked)}, median {sorted(asked)[len(asked) // 2] * 1000:.0f} ms. Memory of the server after the pages: {memory(APP)}.")
    print(f"\nMemory of the server: {empty} after the start, {used} after all of the above. PostgreSQL: {used_db}, and {memory(DB)} after the pages.")
    sizes()
finally:
    clean()

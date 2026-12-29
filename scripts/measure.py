#!/usr/bin/env python3
"""Measures a server with generated data of a realistic size: 25,000 cards in 250 sets, a year of prices, 1,000 copies in a portfolio.

    scripts/measure.py postgres|sqlite [image] [days]

With more than 365 days, only the cards of the portfolio have prices further back than a year. Starts containers of its own
(kortopia-measure-<database>...), and removes them with their data afterwards. Nothing in the data is real. Don't run two at once for
numbers to keep: they disturb each other.
"""
import base64, concurrent.futures, gzip, hashlib, json, os, random, re, secrets, subprocess, sys, time, urllib.request, uuid

KIND, IMAGE = sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "ghcr.io/frankbille/kortopia-server:latest"
APP, DB, NET, VOLUME = (f"kortopia-measure-{KIND}{part}" for part in ("", "-db", "-net", "-data"))
PORT, PASSWORD, DB_PASSWORD = {"sqlite": 18098, "postgres": 18099}[KIND], secrets.token_hex(16), secrets.token_hex(16)
SETS, CARDS, DAYS, TODAY = 250, 100, int(sys.argv[3]) if len(sys.argv) > 3 else 365, int(time.time()) // 86400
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


def report(what, seconds, size=None, note=""):
    print(f"| {what} | {f'{seconds:.1f} s' if seconds >= 1 else f'{seconds * 1000:.0f} ms'} | {'' if size is None else f'{size:,} B' if size < 1000 else f'{size / 1000:,.0f} KB'} | {note} |", flush=True)


def start():
    settings = ["-e", "KORTOPIA_ADMIN_USERNAME=keeper", "-e", "KORTOPIA_ADMIN_PASSWORD=" + PASSWORD, "-e", "KORTOPIA_EXCHANGE_RATES=false"]
    # The backoffice, with a provider that isn't there: it is only asked when somebody signs in.
    for name, value in {"PUBLIC_URL": f"http://localhost:{PORT}", "OIDC_MAIN_ISSUER": "http://localhost:1", "OIDC_MAIN_CLIENTID": "measure", "OIDC_MAIN_ADMINSGROUP": "admins"}.items():
        settings += ["-e", f"KORTOPIA_{name}={value}"]
    if KIND == "postgres":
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


def sqlite(code, *arguments):
    """Python on the database file. Only while the server is stopped: SQLite is slower for it afterwards when another container had the file open."""
    return sh("docker", "run", "--rm", "--user", "10001:10001", "-v", VOLUME + ":/data", "python:3-alpine", "python", "-c", "import sqlite3,os,sys; c=sqlite3.connect('/data/kortopia.db', timeout=60); " + code, *arguments)


def fill(held):
    """The days straight into the database: through the API that would take many minutes. Before the last year, only for the [held] cards."""
    first, last, year = TODAY - DAYS - 1, TODAY - 2, TODAY - min(DAYS, 365) - 1
    amount = "(CAST(s.market AS BIGINT) * (80 + ((s.id * 7 + d.day * 13) % 40)) / 100)"
    ranges = [(year, last, "")]
    if first < year: ranges.append((first, year - 1, "WHERE s.card_id IN (%s)" % ",".join(f"'{card['id']}'" for card in held)))
    if KIND == "postgres":
        inserts = [f"INSERT INTO price_point SELECT s.id, d.day, {amount}, {amount} / 2 FROM generate_series({a}, {b}) d(day) CROSS JOIN price_series s {where}" for a, b, where in ranges]
        statements = ("SET session_replication_role = replica", "ALTER TABLE price_point DROP CONSTRAINT price_point_pkey", *inserts,
                "SET maintenance_work_mem = '1GB'", "ALTER TABLE price_point ADD PRIMARY KEY (series_id, day)", "VACUUM ANALYZE price_point")
        sh("docker", "exec", DB, "psql", "-q", "-v", "ON_ERROR_STOP=1", "-U", "kortopia", *(part for statement in statements for part in ("-c", statement)))
        out = sh("docker", "exec", DB, "psql", "-At", "-U", "kortopia", "-c", "SELECT count(*), pg_total_relation_size('price_point') FROM price_point")
        rows, size = map(int, out.strip().split("|"))
    else:
        sh("docker", "pull", "-q", "python:3-alpine")
        sh("docker", "stop", APP)
        inserts = [f"INSERT INTO price_point WITH RECURSIVE d(day) AS (SELECT {a} UNION ALL SELECT day+1 FROM d WHERE day<{b}) SELECT s.id, d.day, {amount}, {amount} / 2 FROM d CROSS JOIN price_series s {where}" for a, b, where in ranges]
        out = sqlite("[c.execute(s) for s in sys.argv[1:]]; c.commit(); c.execute('PRAGMA wal_checkpoint(TRUNCATE)'); print(c.execute('SELECT count(*) FROM price_point').fetchone()[0], os.path.getsize('/data/kortopia.db'))", *inserts)
        rows, size = map(int, out.split()[-2:])
        sh("docker", "start", APP)
        answering(time.perf_counter())
    what = "A year of prices" if DAYS == 365 else f"{DAYS:,} days of prices" + (", before the last year only for the cards of the portfolio" if DAYS > 365 else "")
    print(f"\n{what}: {rows:,} rows, {size / 1e9:.2f} GB on disk, {size / rows:.0f} bytes a row\n\n| What | Time | Sent | |\n|---|---|---|---|")


def all_values(key, cursor=""):
    """The days that are new or changed, seconds, bytes and the next cursor."""
    days, seconds, size = [], 0, 0
    while True:
        page, took, wire, _ = call("GET", f"/portfolio/values?cursor={cursor}", key=key)
        days, seconds, size, cursor = days + page["days"], seconds + took, size + wire, page["cursor"]
        if not page["more"]: return days, seconds, size, cursor


def wait_values(key, cursor="", there=bool):
    """Asks until the days are [there], as they are worked out after the answer. The seconds it took, and the days."""
    begin = time.perf_counter()
    while True:
        days = all_values(key, cursor)[0]
        if there(days): return time.perf_counter() - begin, days
        if time.perf_counter() - begin > 300: sys.exit("The value of the days never came: " + sh("docker", "logs", "--tail", "50", APP))
        time.sleep(0.02)


def open_backoffice():
    """The key of a session that is put straight into the database. Only while the server is stopped."""
    key = "kpb_" + secrets.token_urlsafe(32)
    hashed = base64.urlsafe_b64encode(hashlib.sha256(key.encode()).digest()).decode().rstrip("=")
    row = f"INSERT INTO backoffice_session VALUES ('measure', '{hashed}', 'main', 'http://localhost:1', 'nobody', 'admins', 'measure', 0, {(TODAY + 9) * 86400_000})"
    if KIND == "postgres": sh("docker", "exec", DB, "psql", "-q", "-U", "kortopia", "-c", row)
    else: sqlite("c.execute(sys.argv[1]); c.commit()", row)
    return key


def page(path, key):
    """Seconds, and bytes on the wire."""
    request = urllib.request.Request(f"http://localhost:{PORT}{path}", headers={"Accept-Encoding": "gzip", "Cookie": "kortopia-backoffice=" + key})
    begin = time.perf_counter()
    with urllib.request.urlopen(request, timeout=300) as answer:
        size = len(answer.read())
        assert answer.url.endswith(path), f"{path} asks to sign in"
    return time.perf_counter() - begin, size


def noon(days_ago): return (TODAY - days_ago) * 86400_000 + 36000_000


clean()
try:
    sh("docker", "network", "create", NET), sh("docker", "volume", "create", VOLUME)
    if KIND == "postgres":
        sh("docker", "run", "-d", "--name", DB, "--network", NET, "--cpus", "2", "-e", "POSTGRES_USER=kortopia", "-e", "POSTGRES_PASSWORD=" + DB_PASSWORD, "postgres:18-alpine")
        while "accepting" not in sh("docker", "exec", DB, "pg_isready", "-h", "127.0.0.1", "-U", "kortopia", check=False): time.sleep(0.2)
    print(f"{KIND}: {len(sets)} sets, {len(cards):,} cards, {len(amounts):,} prices a day\n\n| What | Time | Sent | |\n|---|---|---|---|")
    report("Start with an empty database, until it answers", start())
    empty = memory(APP)
    admin = call("POST", "/auth/sign-in", {"login": "keeper", "password": PASSWORD, "device": "measure"})[0]["key"]
    sync = call("POST", "/admin/sync-keys", {"name": "measure"}, admin)[0]["key"]

    def deliver(what, path, lines):
        answer, seconds, _, size = call("POST", path, lines, sync)
        report(what, seconds, size, f"{answer['added']:,} added, {answer['changed']:,} changed, {answer['unchanged']:,} unchanged")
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
    used = memory(APP)
    sh("docker", "stop", APP), sh("docker", "rm", APP)
    backoffice = open_backoffice()
    report("Start with all this in the database", start())
    for what, path in {"overview": "/backoffice"}.items(): # and each page that is added
        first, times = page(path, backoffice), sorted(page(path, backoffice) for _ in range(30))
        report(f"Backoffice: {what} (median of 30)", *times[15], f"{first[0] * 1000:.0f} ms the first time")
    print(f"\nMemory of the server: {empty} after the start, {used} after all of the above." + (f" PostgreSQL: {memory(DB)}." if KIND == "postgres" else ""))
finally:
    clean()

#!/usr/bin/env python3
"""Measures a server with generated data of a realistic size: 25,000 cards in 250 sets, a year of prices, 1,000 copies in a portfolio.

    scripts/measure.py postgres|sqlite [image]

Starts containers of its own (kortopia-measure...), and removes them with their data afterwards. Nothing in the data is real.
"""
import concurrent.futures, gzip, json, os, random, re, secrets, subprocess, sys, time, urllib.request, uuid

KIND, IMAGE = sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "ghcr.io/frankbille/kortopia-server:latest"
APP, DB, NET, VOLUME = "kortopia-measure", "kortopia-measure-db", "kortopia-measure-net", "kortopia-measure-data"
PORT, PASSWORD, DB_PASSWORD = 18099, secrets.token_hex(16), secrets.token_hex(16)
SETS, CARDS, DAYS, TODAY = 250, 100, 365, int(time.time()) // 86400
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
    print(f"| {what} | {f'{seconds:.1f} s' if seconds >= 1 else f'{seconds * 1000:.0f} ms'} | {'' if size is None else f'{size / 1000:,.0f} KB'} | {note} |", flush=True)


def start():
    settings = ["-e", "KORTOPIA_ADMIN_USERNAME=keeper", "-e", "KORTOPIA_ADMIN_PASSWORD=" + PASSWORD]
    if KIND == "postgres":
        settings += ["-e", f"KORTOPIA_DB_URL=jdbc:postgresql://{DB}:5432/kortopia", "-e", "KORTOPIA_DB_USER=kortopia", "-e", "KORTOPIA_DB_PASSWORD=" + DB_PASSWORD]
    begin = time.perf_counter()
    sh("docker", "run", "-d", "--name", APP, "--network", NET, "--cpus", "2", "-p", f"127.0.0.1:{PORT}:8080", "-v", VOLUME + ":/data", *settings, IMAGE)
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


def fill():
    """A year of days straight into the database: through the API that would take many minutes."""
    first, last = TODAY - DAYS - 1, TODAY - 2
    amount = "(CAST(s.market AS BIGINT) * (80 + ((s.id * 7 + d.day * 13) % 40)) / 100)"
    if KIND == "postgres":
        sql = f"INSERT INTO price_point SELECT s.id, d.day, {amount}, {amount} / 2 FROM generate_series({first}, {last}) d(day) CROSS JOIN price_series s"
        sh("docker", "exec", DB, "psql", "-q", "-v", "ON_ERROR_STOP=1", "-U", "kortopia", "-c", "SET session_replication_role = replica", "-c", "ALTER TABLE price_point DROP CONSTRAINT price_point_pkey", "-c", sql,
           "-c", "SET maintenance_work_mem = '1GB'", "-c", "ALTER TABLE price_point ADD PRIMARY KEY (series_id, day)", "-c", "VACUUM ANALYZE price_point")
        out = sh("docker", "exec", DB, "psql", "-At", "-U", "kortopia", "-c", "SELECT count(*), pg_total_relation_size('price_point') FROM price_point")
        rows, size = map(int, out.strip().split("|"))
    else:
        sh("docker", "pull", "-q", "python:3-alpine")
        sh("docker", "stop", APP)
        code = (f"import sqlite3,os; c=sqlite3.connect('/data/kortopia.db'); c.execute('''INSERT INTO price_point WITH RECURSIVE d(day) AS (SELECT {first} UNION ALL SELECT day+1 FROM d WHERE day<{last}) "
                f"SELECT s.id, d.day, {amount}, {amount} / 2 FROM d CROSS JOIN price_series s'''); c.commit(); c.execute('PRAGMA wal_checkpoint(TRUNCATE)'); print(c.execute('SELECT count(*) FROM price_point').fetchone()[0], os.path.getsize('/data/kortopia.db'))")
        rows, size = map(int, sh("docker", "run", "--rm", "--user", "10001:10001", "-v", VOLUME + ":/data", "python:3-alpine", "python", "-c", code).split()[-2:])
        sh("docker", "start", APP)
        time.sleep(4)
    print(f"\nA year of prices: {rows:,} rows, {size / 1e9:.2f} GB on disk, {size / rows:.0f} bytes a row\n\n| What | Time | Sent | |\n|---|---|---|---|")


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
    fill()
    first_cards, first_prices = all_changes("cards", admin), all_changes("prices", admin)
    report("A phone's first sync: all cards", first_cards[1], first_cards[2], f"{first_cards[0]:,} cards")
    report("A phone's first sync: all prices", first_prices[1], first_prices[2], f"{first_prices[0]:,} prices")
    copies = [{"id": str(uuid.uuid4()), "type": "add", "copy": str(uuid.uuid4()), "version": c["versions"][0], "at": 1 + n, "card": {
        "id": c["id"], "name": c["name"], "number": c["printed"], "setID": c["set"][3:], "setName": "Generated", "versions": c["versions"]}} for n, c in enumerate(pick.sample(cards, 1000))]
    mine, seconds, _, size = call("POST", "/portfolio/sync", {"changes": copies}, admin)
    report("Move a portfolio of 1,000 copies up", seconds, size)
    _, seconds, size, _ = call("POST", "/portfolio/sync", {"changes": []}, admin)
    report("Get it on a new phone", seconds, size)
    move()
    deliver("The next day's prices, with a year in the database", path + day(0), prices())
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
    used = memory(APP)
    sh("docker", "stop", APP), sh("docker", "rm", APP)
    report("Start with all this in the database", start())
    print(f"\nMemory of the server: {empty} after the start, {used} after all of the above." + (f" PostgreSQL: {memory(DB)}." if KIND == "postgres" else ""))
finally:
    clean()

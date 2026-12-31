#!/usr/bin/env python3
"""Measures what the app sends about scans, in a server with 512 MB of memory: 100,000 scans from 10 people, the pages of the backoffice about them, deleting, and cleaning up.

    scripts/measure_scans.py [image] [--keep]

About a minute and a half. Starts containers of its own (kortopia-scans...) and removes them with their data afterwards, unless --keep says to leave them for a look at the pages: it then prints the
cookie for the backoffice. Everything is invented: the cards, the people, and how good the scanner is.
"""
import base64, concurrent.futures, gzip, hashlib, json, random, secrets, statistics, struct, subprocess, sys, threading, time, urllib.error, urllib.request, uuid

KEEP = "--keep" in sys.argv
IMAGE = next((one for one in sys.argv[1:] if not one.startswith("--")), "ghcr.io/frankbille/kortopia-server:latest")
APP, DB, NET, VOLUME = (f"kortopia-scans{part}" for part in ("", "-db", "-net", "-data"))
PORT, PASSWORD, DB_PASSWORD, COOKIE = 18099, secrets.token_hex(16), secrets.token_hex(16), "kpb_" + secrets.token_urlsafe(32)
PEOPLE, SCANS, AT_ONCE = 10, 10_000, 100
SETS, CARDS = {"en": 40, "ja": 15, "zh-tw": 5}, 100
NAMES = ["Pebblit", "Fernling", "Mosshorn", "Drizzlet", "Cinderpup", "Quartzle", "Bramblor", "Tuftail", "Glimmoth", "Rootle"]
PLACES = ["Moss Hollow", "Amber Coast", "Silent Peaks", "Copper Marsh", "Winter Orchard", "Glass Harbour", "Lantern Road", "Thistle Gate"]
pick = random.Random(1)


def sh(*command, check=True):
    done = subprocess.run(command, capture_output=True, text=True)
    if check and done.returncode: sys.exit(f"{' '.join(command[:4])}: {done.stderr}")
    return done.stdout + done.stderr


def clean():
    for name in (APP, DB): sh("docker", "rm", "-f", "-v", name, check=False)
    sh("docker", "volume", "rm", VOLUME, check=False), sh("docker", "network", "rm", NET, check=False)


def call(method, path, body=None, key=None):
    """The answer and the seconds it took. A list is sent as lines."""
    headers = {"Accept-Encoding": "gzip", **({"Authorization": "Bearer " + key} if key else {})}
    if isinstance(body, list): body, headers = gzip.compress("\n".join(map(json.dumps, body)).encode(), 1), headers | {"Content-Type": "application/x-ndjson", "Content-Encoding": "gzip"}
    elif body is not None: body, headers = json.dumps(body).encode(), headers | {"Content-Type": "application/json"}
    begin = time.perf_counter()
    with urllib.request.urlopen(urllib.request.Request(f"http://localhost:{PORT}/api/v1{path}", body, headers, method=method), timeout=120) as answer:
        data = answer.read()
        seconds = time.perf_counter() - begin
        if answer.headers.get("Content-Encoding") == "gzip": data = gzip.decompress(data)
    return (json.loads(data) if data else None), seconds


def page(address):
    request = urllib.request.Request(f"http://localhost:{PORT}/backoffice/scans{address}", headers={"Accept-Encoding": "gzip", "Cookie": "kortopia-backoffice=" + COOKIE})
    begin = time.perf_counter()
    with urllib.request.urlopen(request, timeout=60) as answer:
        data = answer.read()
        if "sign-in" in answer.url: sys.exit("The backoffice didn't let us in")
        return time.perf_counter() - begin, len(data)


def start(**more):
    sh("docker", "rm", "-f", APP, check=False)
    settings = {"ADMIN_USERNAME": "keeper", "ADMIN_PASSWORD": PASSWORD, "EXCHANGE_RATES": "false", "DB_URL": f"jdbc:postgresql://{DB}:5432/kortopia", "DB_USER": "kortopia", "DB_PASSWORD": DB_PASSWORD,
                "PUBLIC_URL": "http://localhost:1", "OIDC_MAIN_ISSUER": "http://localhost:1", "OIDC_MAIN_CLIENTID": "scans", "OIDC_MAIN_ADMINSGROUP": "admins", **more}
    sh("docker", "run", "-d", "--name", APP, "--network", NET, "--cpus", "2", "--memory", "512m", "--memory-swap", "512m", "-p", f"127.0.0.1:{PORT}:8080", "-v", VOLUME + ":/data",
       *(part for name, value in settings.items() for part in ("-e", f"KORTOPIA_{name}={value}")), IMAGE)
    begin = time.perf_counter()
    while True:
        try: return urllib.request.urlopen(f"http://localhost:{PORT}/actuator/health", timeout=2)
        except OSError:
            if time.perf_counter() - begin > 60: sys.exit(sh("docker", "logs", APP))
            time.sleep(0.1)


def psql(statement): return sh("docker", "exec", DB, "psql", "-qAt", "-v", "ON_ERROR_STOP=1", "-U", "kortopia", "-c", statement).strip()
def say(what, seconds, note=""): print(f"| {what} | {f'{seconds:.1f} s' if seconds >= 1 else f'{seconds * 1000:.0f} ms'} | {note} |", flush=True)
def user(number): return {"username": f"collector{number}", "password": f"a-long-invented-word-{number}"}


def drawing():
    """A fingerprint of a picture like no other."""
    def part():
        numbers = [pick.gauss(0, 1) for _ in range(768)]
        length = sum(n * n for n in numbers) ** 0.5
        return struct.pack("<768e", *(n / length for n in numbers))
    return part() + part()


def deliver():
    """All cards, where every tenth is printed again in the next set with the same picture."""
    admin = call("POST", "/auth/sign-in", {"login": "keeper", "password": PASSWORD, "device": "measure"})[0]["key"]
    key = call("POST", "/admin/sync-keys", {"name": "measure"}, admin)[0]["key"]
    sets, cards, prints, last = [], [], [], {}
    for language, amount in SETS.items():
        for s in range(amount):
            sets.append({"id": f"{language}/moss{s}", "name": f"{PLACES[s % 8]} {s // 8 + 1}", "releaseDate": f"20{30 + s // 12}-{s % 12 + 1:02}-01", "official": CARDS})
            for n in range(1, CARDS + 1):
                card = f"{language}/moss{s}-{n:03}"
                again = n % 10 == 0 and s > 0
                cards.append({"id": card, "set": f"{language}/moss{s}", "name": NAMES[(n if again else n * 7 + s) % 10], "number": f"{n:03}", "printed": f"{n}/{CARDS + s}", "position": n, "versions": ["normal"], "reprinted": n % 10 == 0})
                last[n] = last[n] if again else base64.b64encode(drawing()).decode()
                prints.append({"card": card, "fingerprints": [{"picture": hashlib.sha256(card.encode()).hexdigest(), "data": last[n]}]})
    call("POST", "/ingest/sets", sets, key), call("POST", "/ingest/cards", cards, key)
    for at in range(0, len(prints), 2000): call("POST", "/ingest/fingerprints?method=vision2-crop1", prints[at:at + 2000], key)
    return admin, [card["id"] for card in cards]


def answer(right, ids, skill=0.0):
    """What the scanner makes of a card. It is wrong now and then, and more often when two cards are nearly as alike."""
    at, luck = ids.index(right) if right not in PLACE else PLACE[right], pick.random()
    near = ids[at + 1 if at % 100 < 98 else at - 1]
    best, ahead = min(0.99, pick.gauss(0.84, 0.06)), abs(pick.gauss(0.12, 0.07))
    rule = "number" if luck < 0.62 else "artwork" if luck < 0.97 else "numberOnly"
    if rule == "artwork": best, ahead = max(best, 0.70), max(ahead, 0.05)
    order = [right, near]
    if rule == "artwork" and pick.random() < max(0.0, 0.35 - 2.5 * (ahead - 0.05) - 1.2 * (best - 0.70) - skill): order = [near, right]
    if rule == "number" and pick.random() < 0.004: order = [near, right]
    others = pick.sample(ids, 8)
    considered = [{"card": card, "similarity": round(best - ahead * (n > 0) - 0.01 * max(0, n - 1), 4)} for n, card in enumerate(dict.fromkeys(order + others))]
    said = {"app": "1.0 (12)", "system": "26.5.1", "data": "vision2-crop1/42600", "considered": considered}
    if pick.random() < 0.9: said["numbers"] = [f"{int(right[-3:])}/{CARDS + int(right.split('moss')[1].split('-')[0])}" if pick.random() < 0.95 else "7/77"]
    if luck > 0.92 and rule != "numberOnly": return said | {"answer": "asked", "cards": order}
    if luck < 0.05: return said | {"answer": "gave-up"}
    return said | {"answer": "card", "card": order[0], "rule": rule}


def scan(ids, at):
    # Some cards are scanned much more often than others.
    right = ids[int(len(ids) * pick.random() ** 2)]
    said = answer(right, ids)
    truth = {"truth": "unknown"} if said["answer"] == "gave-up" or pick.random() < 0.03 else \
        {"truth": "confirmed", "rightCard": right} if said.get("card") in (None, right) else {"truth": "corrected", "rightCard": right} if pick.random() < 0.8 else {"truth": "wrong"}
    more = {"frames": 4 + int(pick.expovariate(0.4))} if said["answer"] == "card" else {}
    return {"id": str(uuid.UUID(int=pick.getrandbits(128), version=4)), "revision": 2 if truth["truth"] != "unknown" else 1, "at": at, "device": pick.choice(["iPhone18,1", "iPhone18,1", "iPhone16,2", "iPad14,3"])} | said | more | truth, right


PLACE = {}
clean()
try:
    sh("docker", "network", "create", NET), sh("docker", "volume", "create", VOLUME)
    sh("docker", "run", "-d", "--name", DB, "--network", NET, "-e", "POSTGRES_DB=kortopia", "-e", "POSTGRES_USER=kortopia", "-e", f"POSTGRES_PASSWORD={DB_PASSWORD}", "postgres:18-alpine")
    until = time.time() + 60
    while "accepting" not in sh("docker", "exec", DB, "pg_isready", "-h", "127.0.0.1", "-U", "kortopia", check=False) and time.time() < until: time.sleep(0.2)
    start()
    admin, ids = deliver()
    PLACE = {card: n for n, card in enumerate(ids)}
    now, day = int(time.time() * 1000), 86_400_000
    keys = []
    for n in range(PEOPLE):
        call("POST", "/admin/users", user(n), admin)
        keys.append(call("POST", "/auth/sign-in", {"login": user(n)["username"], "password": user(n)["password"], "device": "measure"})[0]["key"])
    print(f"\n| What | Time | |\n|---|---|---|")

    made = [[scan(ids, now - pick.randrange(300 * day)) for _ in range(SCANS)] for _ in keys]
    size = len(json.dumps({"collection": 1, "scans": [one for one, _ in made[0][:AT_ONCE]]}))

    def send(person):
        times = []
        for at in range(0, SCANS, AT_ONCE):
            taken, seconds = call("POST", "/me/scans", {"collection": 1, "scans": [one for one, _ in made[person][at:at + AT_ONCE]]}, keys[person])
            if taken["refused"]: sys.exit(f"Refused: {taken['refused'][:3]}")
            times.append(seconds)
        return times

    begin = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(5) as pool: times = [t for person in pool.map(send, range(PEOPLE)) for t in person]
    say(f"{PEOPLE * SCANS:,} scans from {PEOPLE} people, 5 at a time", time.perf_counter() - begin, f"{statistics.median(times) * 1000:.0f} ms for each {AT_ONCE}, {size / 1000:.0f} KB before it is compressed")
    say(f"{AT_ONCE} scans that the server has already", statistics.median(call("POST", "/me/scans", {"collection": 1, "scans": [one for one, _ in made[0][:AT_ONCE]]}, keys[0])[1] for _ in range(20)))
    say(f"{AT_ONCE} scans that are corrected", statistics.median(call("POST", "/me/scans", {"collection": 1, "scans": [one | {"revision": 3 + r, "truth": "corrected", "rightCard": ids[r]} for one, _ in made[1][:AT_ONCE]]}, keys[1])[1] for r in range(10)))

    # Two versions of the scanner on the latest 300 of each, of which the second is better.
    replays = []
    for person, mine in enumerate(made):
        newest = sorted(mine, key=lambda one: -one[0]["at"])[:300]
        for app, skill in (("1.0 (12)", 0.0), ("1.1 (14)", 0.12)):
            for at in range(0, 300, AT_ONCE):
                sent = [{"scan": one["id"]} | {name: value for name, value in answer(right, ids, skill).items()} | {"app": app} for one, right in newest[at:at + AT_ONCE]]
                taken, seconds = call("POST", "/me/scans/replays", {"collection": 1, "replays": sent}, keys[person])
                if taken["refused"]: sys.exit(f"Refused: {taken['refused'][:3]}")
                replays.append(seconds)
    say(f"{AT_ONCE} replays", statistics.median(replays))
    say("How many the user has", statistics.median(call("GET", "/me/scans", None, keys[0])[1] for _ in range(20)))

    until = (now + 7 * 3600_000)
    psql(f"INSERT INTO backoffice_session VALUES ('measure', '{base64.urlsafe_b64encode(hashlib.sha256(COOKIE.encode()).digest()).decode().rstrip('=')}', 'main', 'http://localhost:1', 'nobody', 'admins', 'an administrator', {now}, {until})")
    psql("ANALYZE")
    for what, address in {"Overview, by rule": "", "Overview, by language": "?by=language", "Overview, by set": "?by=set", "Overview, by device": "?by=device", "Mixed up": "/mixed-up", "Limits: how alike": "/limits",
                          "Limits: how far ahead": "/limits?measure=ahead", "Limits: where it asked": "/limits?rule=it-asked", "Two versions": "/versions"}.items():
        first, times = page(address), sorted(page(address) for _ in range(9))
        say(f"Backoffice: {what}", times[4][0], f"{first[0] * 1000:.0f} ms the first time, {times[4][1] / 1000:.0f} KB")
    say("The tables and their indexes", 0, psql("SELECT pg_size_pretty(pg_total_relation_size('scan') + pg_total_relation_size('scan_replay'))"))

    if KEEP:
        print(f"\nhttp://localhost:{PORT}/backoffice/scans with the cookie kortopia-backoffice={COOKIE}")
        sys.exit()

    say(f"A user deletes {SCANS:,} scans", call("DELETE", "/me/scans", None, keys[0])[1])

    # The limit becomes a tenth: 81,000 are too many. The clean-up begins when somebody sends one too many.
    start(SCANS_PER_USER="1000")
    for one in range(3): call("GET", "/me/scans", None, keys[2])
    waited, begin = [], time.perf_counter()
    call("POST", "/me/scans", {"collection": 1, "scans": [scan(ids, now)[0]]}, keys[2])
    while int(psql("SELECT COUNT(*) FROM scan")) > (PEOPLE - 1) * 1000:
        waited.append(call("POST", "/me/scans", {"collection": 1, "scans": [scan(ids, now)[0]]}, keys[3])[1])
        if time.perf_counter() - begin > 60: sys.exit("The clean-up takes too long")
    say("81,000 scans too many are deleted", time.perf_counter() - begin, f"{len(waited)} times somebody sent a scan meanwhile: {statistics.median(waited) * 1000:.0f} ms, {max(waited) * 1000:.0f} ms at most")
    print(sh("docker", "logs", APP)[-600:] if " ERROR " in sh("docker", "logs", APP) else "", end="")
finally:
    if not KEEP: clean()

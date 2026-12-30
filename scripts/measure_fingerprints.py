#!/usr/bin/env python3
"""Measures the scanner's fingerprints in a server with 512 MB of memory: 40,000 cards with one each, delivered, and fetched by one phone and by five.

    scripts/measure_fingerprints.py [image] [an older image, to compare the start with]

About a minute, and half a minute more with an older image. Starts containers of its own (kortopia-prints...) and removes them with their data afterwards. Nothing in the data is real: the
fingerprints are random numbers of the right kind, which can be compressed as little as real ones.
"""
import base64, collections, concurrent.futures, gzip, json, random, secrets, statistics, struct, subprocess, sys, threading, time, urllib.request

IMAGE = sys.argv[1] if len(sys.argv) > 1 else "ghcr.io/frankbille/kortopia-server:latest"
OLDER = sys.argv[2] if len(sys.argv) > 2 else None
APP, DB, NET, VOLUME = (f"kortopia-prints{part}" for part in ("", "-db", "-net", "-data"))
PORT, PASSWORD, DB_PASSWORD = 18098, secrets.token_hex(16), secrets.token_hex(16)
LANGUAGES, CARDS, AT_ONCE, METHOD = {"en": 220, "ja": 130, "zh-tw": 50}, 100, 2000, "vision2-crop1"
pick = random.Random(1)


def sh(*command, check=True):
    done = subprocess.run(command, capture_output=True, text=True)
    if check and done.returncode: sys.exit(f"{' '.join(command[:4])}: {done.stderr}")
    return done.stdout + done.stderr


def clean():
    for name in (APP, DB): sh("docker", "rm", "-f", "-v", name, check=False)
    sh("docker", "volume", "rm", VOLUME, check=False), sh("docker", "network", "rm", NET, check=False)


def call(method, path, body=None, key=None):
    """The answer, seconds, and bytes on the wire. A list is sent as lines, and bytes as lines that are packed already."""
    headers = {"Accept-Encoding": "gzip", **({"Authorization": "Bearer " + key} if key else {})}
    if isinstance(body, list): body = pack(body)
    if isinstance(body, bytes): headers |= {"Content-Type": "application/x-ndjson", "Content-Encoding": "gzip"}
    elif body is not None: body, headers = json.dumps(body).encode(), headers | {"Content-Type": "application/json"}
    begin = time.perf_counter()
    with urllib.request.urlopen(urllib.request.Request(f"http://localhost:{PORT}/api/v1{path}", body, headers, method=method), timeout=300) as answer:
        data = answer.read()
        seconds, wire = time.perf_counter() - begin, len(data)
        if answer.headers.get("Content-Encoding") == "gzip": data = gzip.decompress(data)
    return data, seconds, wire


def pack(lines): return gzip.compress("\n".join(map(json.dumps, lines)).encode(), 6)
def ask(*what): return json.loads(call(*what)[0])
def say(what, seconds, size=None, note=""): print(f"| {what} | {f'{seconds:.1f} s' if seconds >= 1 else f'{seconds * 1000:.0f} ms'} | {'' if size is None else f'{size / 1e6:.1f} MB'} | {note} |", flush=True)


def start(image):
    sh("docker", "rm", "-f", APP, check=False)
    settings = {"ADMIN_USERNAME": "keeper", "ADMIN_PASSWORD": PASSWORD, "EXCHANGE_RATES": "false", "DB_URL": f"jdbc:postgresql://{DB}:5432/kortopia", "DB_USER": "kortopia", "DB_PASSWORD": DB_PASSWORD}
    begin = time.perf_counter()
    sh("docker", "run", "-d", "--name", APP, "--network", NET, "--cpus", "2", "--memory", "512m", "--memory-swap", "512m", "-p", f"127.0.0.1:{PORT}:8080", "-v", VOLUME + ":/data",
       *(part for name, value in settings.items() for part in ("-e", f"KORTOPIA_{name}={value}")), image)
    while True:
        try:
            urllib.request.urlopen(f"http://localhost:{PORT}/actuator/health", timeout=2)
            return time.perf_counter() - begin
        except OSError:
            if time.perf_counter() - begin > 60: sys.exit(sh("docker", "logs", APP))
            time.sleep(0.05)


class Memory:
    """The most the program itself has used (without the files that Linux keeps in memory while there is room), looked at ten times a second."""
    def __enter__(self):
        self.seen = []
        self.process = subprocess.Popen(["docker", "exec", APP, "sh", "-c", "while true; do grep '^anon ' /sys/fs/cgroup/memory.stat; sleep 0.1; done"], stdout=subprocess.PIPE, text=True)
        threading.Thread(target=lambda: self.seen.extend(int(line.split()[1]) for line in self.process.stdout), daemon=True).start()
        return self
    def __exit__(self, *_): self.process.kill()
    def __str__(self): return f"{max(self.seen) / 2**20:.0f} MB at most"


def psql(statement): return sh("docker", "exec", DB, "psql", "-qAt", "-v", "ON_ERROR_STOP=1", "-U", "kortopia", "-c", statement).strip()


def number_lines():
    """300 made-up pictures, each used again and again: too far apart for anything to see that they repeat."""
    def part():
        values = [pick.gauss(0, 1) for _ in range(768)]
        length = sum(v * v for v in values) ** 0.5
        return struct.pack("<768e", *(v / length for v in values))
    made = [part() + part() for _ in range(300)]
    return lambda n: base64.b64encode(made[n % 300][:-8] + n.to_bytes(8, "little")).decode()


def fetch(key, language=None, cursor="", cards=None):
    """As a phone does it: asks until there is no more. What it has of each card (only a number that tells them apart), seconds, bytes and the cursor."""
    seconds = size = 0
    cards, there = {} if cards is None else cards, f"&language={language}" if language else ""
    while True:
        data, took, wire = call("GET", f"/changes/fingerprints?method={METHOD}{there}&cursor={cursor}", None, key)
        page = json.loads(data)
        cards.update((card["card"], hash(tuple(card["fingerprints"]))) for card in page["cards"])
        seconds, size, cursor = seconds + took, size + wire, page["cursor"]
        if not page["more"]: return cards, seconds, size, cursor


def daily(key, cursors):
    """The ordinary sync of an app, over and over until stopped: the seconds of each request."""
    seconds = []
    def sync():
        for request in (("GET", f"/changes/cards?cursor={cursors['cards']}", None), ("GET", f"/changes/prices?cursor={cursors['prices']}", None), ("POST", "/portfolio/sync", {"changes": []}), ("GET", f"/sets/en/gen{pick.randrange(200)}", None)):
            seconds.append(call(*request, key)[1])
    return seconds, sync


def daily_while(key, cursors, work):
    """How long the ordinary sync takes while [work] is done, and what that gave."""
    seconds, sync = daily(key, cursors)
    with concurrent.futures.ThreadPoolExecutor(1) as other:
        running = other.submit(work)
        while not running.done(): sync(), time.sleep(0.02)
        return describe(seconds), running.result()


def describe(seconds):
    ordered = sorted(seconds)
    return f"median {statistics.median(ordered) * 1000:.0f} ms, 95 of 100 within {ordered[len(ordered) * 95 // 100] * 1000:.0f} ms, the slowest {ordered[-1] * 1000:.0f} ms"


def dump(*options):
    begin = time.perf_counter()
    size = int(sh("docker", "exec", DB, "sh", "-c", f"pg_dump -U kortopia -Fc {' '.join(options)} kortopia | wc -c"))
    return time.perf_counter() - begin, size


clean()
try:
    sh("docker", "network", "create", NET), sh("docker", "volume", "create", VOLUME)
    sh("docker", "run", "-d", "--name", DB, "--network", NET, "--cpus", "2", "-e", "POSTGRES_USER=kortopia", "-e", "POSTGRES_PASSWORD=" + DB_PASSWORD, "postgres:18-alpine")
    while "accepting" not in sh("docker", "exec", DB, "pg_isready", "-h", "127.0.0.1", "-U", "kortopia", check=False): time.sleep(0.2)
    print("| What | Time | Sent | |\n|---|---|---|---|")
    say("Start with an empty database", start(IMAGE))
    admin = ask("POST", "/auth/sign-in", {"login": "keeper", "password": PASSWORD, "device": "measure"})["key"]
    sync = ask("POST", "/admin/sync-keys", {"name": "measure"}, admin)["key"]
    sets = [f"{language}/gen{s}" for language, count in LANGUAGES.items() for s in range(count)]
    cards = [f"{one}-{n:03}" for one in sets for n in range(1, CARDS + 1)]
    call("POST", "/ingest/sets", [{"id": one, "name": f"Moss {one}", "official": CARDS} for one in sets], sync)
    call("POST", "/ingest/cards", [{"id": card, "set": card.rsplit("-", 1)[0], "name": "Pebblit", "number": card[-3:], "versions": ["normal"]} for card in cards], sync)
    prices = pack([{"card": card, "version": "normal", "market": pick.randrange(2, 9999)} for card in cards])
    day = "/ingest/prices?source=cardmarket&currency=EUR&day=" + time.strftime("%Y-%m-%d", time.gmtime(time.time() - 86400))
    call("POST", day, prices, sync)
    path, make, checksum = f"/ingest/fingerprints?method={METHOD}", number_lines(), lambda n: f"{n:064x}"
    def requests(turn): return [pack([{"card": cards[n], "fingerprints": [{"picture": checksum(n + turn), "data": make(n + turn)}]} for n in range(first, min(first + AT_ONCE, len(cards)))]) for first in range(0, len(cards), AT_ONCE)]
    with concurrent.futures.ThreadPoolExecutor(2) as packers: before, after = packers.map(requests, (0, 50_000))
    def deliver(bodies):
        counts, seconds, size = collections.Counter(), 0, 0
        for body in bodies:
            data, took, _ = call("POST", path, body, sync)
            answer = json.loads(data)
            assert answer["saved"] and not answer["refusedCount"], answer
            seconds, size = seconds + took, size + len(body)
            counts.update({name: answer[name] for name in ("added", "changed", "unchanged")})
        return seconds, size, ", ".join(f"{count:,} {name}" for name, count in counts.items() if count)
    cursors = {kind: ask("GET", f"/changes/{kind}?limit=1", None, admin)["cursor"] for kind in ("cards", "prices")}
    for kind in cursors:
        while (page := ask("GET", f"/changes/{kind}?limit=10000&cursor={cursors[kind]}", None, admin))["more"]: cursors[kind] = page["cursor"]
        cursors[kind] = page["cursor"]
    seconds, one_sync = daily(admin, cursors)
    for _ in range(100): one_sync()
    alone = describe(seconds[80:])
    with Memory() as memory: seconds, size, note = deliver(before)
    say(f"Deliver {len(cards):,} fingerprints, {AT_ONCE:,} at a time", seconds, size, f"{note}. {memory}")
    say("The same again", *deliver(before))
    data, seconds, size = call("GET", path, None, sync)
    say("The list of what the server has", seconds, size, f"{len(data.splitlines()):,} lines")
    with Memory() as memory: fetched, seconds, size, newest = fetch(admin)
    say("One phone fetches all", seconds, size, f"{len(fetched):,} cards. {memory}")
    fetched, seconds, size, _ = fetch(admin, "en")
    say("One phone fetches English", seconds, size, f"{len(fetched):,} cards")
    say("Nothing new", *call("GET", f"/changes/fingerprints?method={METHOD}&cursor={newest}", None, admin)[1:])
    def five():
        with concurrent.futures.ThreadPoolExecutor(5) as phones: return list(phones.map(lambda _: fetch(admin), range(5)))
    with Memory() as memory:
        begin = time.perf_counter()
        phones = five()
        seconds = time.perf_counter() - begin
    assert all(len(phone[0]) == len(cards) for phone in phones)
    say("Five phones fetch all at the same time", seconds, None, str(memory))
    with_five, _ = daily_while(admin, cursors, five)
    with_delivery, (seconds, size, note) = daily_while(admin, cursors, lambda: deliver(after))
    say("New ones for all cards", seconds, size, note)
    def everything():
        with concurrent.futures.ThreadPoolExecutor(3) as others:
            work = [others.submit(five), others.submit(deliver, before), others.submit(lambda: [call("POST", day, prices, sync) for _ in range(5)])]
            return [one.result() for one in work][0]
    with Memory() as memory:
        begin = time.perf_counter()
        phones = everything()
        seconds = time.perf_counter() - begin
    say("Five phones, new ones for all cards and five deliveries of prices, all at the same time", seconds, None, str(memory))
    # Cards that change meanwhile can come twice, or be missing until the phone asks again. Then it must have exactly what was delivered last.
    last = {card: hash((make(n),)) for n, card in enumerate(cards)}
    with concurrent.futures.ThreadPoolExecutor(5) as others: assert all(cards_now == last for cards_now, *_ in others.map(lambda phone: fetch(admin, None, phone[3], phone[0]), phones))
    print(f"\nThe ordinary sync of an app (cards, prices, portfolio and a set, each request):\n- alone: {alone}\n- while five phones fetch all: {with_five}\n- while new ones are delivered: {with_delivery}\n")
    psql("VACUUM FULL card_fingerprint")
    print(f"In the database: {int(psql('SELECT pg_total_relation_size($$card_fingerprint$$)')) / 1e6:.0f} MB of {int(psql('SELECT pg_database_size(current_database())')) / 1e6:.0f}")
    for what, options in {"with them": (), "without them": ("--exclude-table-data=card_fingerprint",)}.items():
        seconds, size = dump(*options)
        print(f"A backup {what}: {size / 1e6:.1f} MB, {seconds:.1f} s")
    oom = sh("docker", "inspect", "-f", "{{.State.OOMKilled}} {{.RestartCount}}", APP).strip()
    print(f"Killed for its memory, and started again: {oom}")
    for image in (IMAGE, OLDER) * 3 if OLDER else (IMAGE,):
        print(f"Start with all this in the database, {image}: {start(image):.1f} s")
finally:
    clean()

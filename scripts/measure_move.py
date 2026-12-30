#!/usr/bin/env python3
"""Measures moving the largest portfolio that is allowed, 200,000 copies, in a server with 512 MB of memory: there, back and there again, while another user syncs.

    scripts/measure_move.py [image]

About a minute. Starts containers of its own (kortopia-measure-move...) and removes them with their data afterwards. Nothing in the data is real: the users, the cards, the prices and
the copies are made up. Most of the copies are put straight into the database, as through the API that would take many minutes.
"""
import base64, concurrent.futures, gzip, hashlib, json, random, re, secrets, statistics, subprocess, sys, threading, time, urllib.error, urllib.parse, urllib.request, uuid

IMAGE = sys.argv[1] if len(sys.argv) > 1 else "ghcr.io/frankbille/kortopia-server:latest"
APP, DB, NET, VOLUME = (f"kortopia-measure-move{part}" for part in ("", "-db", "-net", "-data"))
PORT, PASSWORD, DB_PASSWORD = 18097, secrets.token_hex(16), secrets.token_hex(16)
SETS, CARDS, DAYS, THERE, REMOVED, PAST, TODAY = 20, 100, 60, 190_000, 10_000, 50_000, int(time.time()) // 86400
pick = random.Random(1)


def sh(*command, check=True):
    done = subprocess.run(command, capture_output=True, text=True)
    if check and done.returncode: sys.exit(f"{' '.join(command[:4])}: {done.stderr}")
    return done.stdout + done.stderr


def clean():
    for name in (APP, DB): sh("docker", "rm", "-f", "-v", name, check=False)
    sh("docker", "volume", "rm", VOLUME, check=False), sh("docker", "network", "rm", NET, check=False)


def psql(*statements): return sh("docker", "exec", DB, "psql", "-qAt", "-v", "ON_ERROR_STOP=1", "-U", "kortopia", *(part for one in statements for part in ("-c", one))).strip()


def call(method, path, body=None, key=None):
    """The answer, seconds, and bytes on the wire. A list is sent as lines."""
    headers = {"Accept-Encoding": "gzip", **({"Authorization": "Bearer " + key} if key else {})}
    if isinstance(body, list): body, headers = gzip.compress("\n".join(map(json.dumps, body)).encode(), 6), headers | {"Content-Type": "application/x-ndjson", "Content-Encoding": "gzip"}
    elif body is not None: body, headers = json.dumps(body).encode(), headers | {"Content-Type": "application/json"}
    begin = time.perf_counter()
    with urllib.request.urlopen(urllib.request.Request(f"http://localhost:{PORT}/api/v1{path}", body, headers, method=method), timeout=300) as answer:
        data = answer.read()
        seconds, wire = time.perf_counter() - begin, len(data)
        if answer.headers.get("Content-Encoding") == "gzip": data = gzip.decompress(data)
    return json.loads(data) if data else None, seconds, wire


class Stay(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *_): return None


def backoffice(path, cookies, form=None, timeout=60):
    """The status, seconds, bytes, the text and the cookies that are set."""
    request = urllib.request.Request(f"http://localhost:{PORT}/backoffice{path}", None if form is None else urllib.parse.urlencode(form).encode(),
                                     {"Cookie": "; ".join(f"{name}={value}" for name, value in cookies.items()), "Origin": f"http://localhost:{PORT}"})
    begin = time.perf_counter()
    try: answer = urllib.request.build_opener(Stay).open(request, timeout=timeout)
    except urllib.error.HTTPError as error: answer = error
    data = answer.read()
    cookies.update(one.split(";")[0].split("=", 1) for one in answer.headers.get_all("Set-Cookie") or [])
    return answer.status, time.perf_counter() - begin, len(data), data.decode()


def say(what, seconds, size=None, note=""): print(f"| {what} | {f'{seconds:.1f} s' if seconds >= 1 else f'{seconds * 1000:.0f} ms'} | {'' if size is None else f'{size / 1000:,.0f} KB'} | {note} |", flush=True)


def card_of(n):
    s, position = n // CARDS % SETS, n % CARDS + 1
    return {"id": f"en/gen{s}-{position:03}", "name": "Pebblit", "number": f"{position:03}/{CARDS}", "setID": f"gen{s}", "setName": "Moss Hollow", "image": None, "versions": ["normal"]}


def add(n): return {"id": str(uuid.uuid4()), "type": "add", "copy": str(uuid.uuid4()), "version": "normal", "at": int(time.time() * 1000), "card": card_of(n)}


class Syncing:
    """Cleo's two kinds of sync, each about every 20 ms in a thread of its own, while something else is done."""
    def __init__(self, key, cursor): self.key, self.cursor, self.seen = key, cursor, {"nothing new": [], "one new card": []}
    def run(self, kind):
        cursor = self.cursor
        while not self.done.is_set():
            begin = time.perf_counter()
            answer, seconds, _ = call("POST", "/portfolio/sync", {"changes": [add(pick.randrange(2000))] if kind == "one new card" else [], "cursor": cursor}, self.key)
            assert not answer["refused"], answer["refused"]
            cursor = answer["cursor"]
            self.seen[kind].append((begin, seconds))
            time.sleep(0.02)
    def __enter__(self):
        self.done, self.threads = threading.Event(), concurrent.futures.ThreadPoolExecutor(2)
        self.running = [self.threads.submit(self.run, kind) for kind in self.seen]
        time.sleep(0.2)
        return self
    def __exit__(self, *_):
        self.done.set(), self.threads.shutdown()
        for one in self.running: one.result()
    def during(self, begin, end):
        """Those that were on their way at some time between the two."""
        return {kind: [seconds for start, seconds in seen if start < end and start + seconds > begin] for kind, seen in self.seen.items()}


def describe(seconds):
    ordered = sorted(seconds)
    return f"{len(ordered)} requests, median {statistics.median(ordered) * 1000:.0f} ms, 95 of 100 within {ordered[len(ordered) * 95 // 100] * 1000:.0f} ms, the slowest {ordered[-1] * 1000:.0f} ms"


def wait_values(*users):
    """Seconds until no day is left to work out for them."""
    begin = time.perf_counter()
    while psql(f"SELECT count(*) FROM portfolio_value_work w JOIN app_user u ON u.id = w.user_id WHERE u.username IN ({','.join(map(repr, users))}) AND w.from_day IS NOT NULL") != "0":
        if time.perf_counter() - begin > 120: sys.exit("The days were never worked out: " + sh("docker", "logs", "--tail", "50", APP))
        time.sleep(0.05)
    return time.perf_counter() - begin


clean()
try:
    sh("docker", "network", "create", NET), sh("docker", "volume", "create", VOLUME)
    sh("docker", "run", "-d", "--name", DB, "--network", NET, "-e", "POSTGRES_USER=kortopia", "-e", "POSTGRES_PASSWORD=" + DB_PASSWORD, "postgres:18-alpine")
    while "accepting" not in sh("docker", "exec", DB, "pg_isready", "-h", "127.0.0.1", "-U", "kortopia", check=False): time.sleep(0.2)
    # The backoffice, with a provider that isn't there: it is only asked when somebody signs in.
    settings = {"ADMIN_USERNAME": "keeper", "ADMIN_PASSWORD": PASSWORD, "EXCHANGE_RATES": "false", "PUBLIC_URL": f"http://localhost:{PORT}", "OIDC_MAIN_ISSUER": "http://localhost:1",
                "OIDC_MAIN_CLIENTID": "measure", "OIDC_MAIN_ADMINSGROUP": "admins", "DB_URL": f"jdbc:postgresql://{DB}:5432/kortopia", "DB_USER": "kortopia", "DB_PASSWORD": DB_PASSWORD}
    sh("docker", "run", "-d", "--name", APP, "--network", NET, "--cpus", "2", "--memory", "512m", "--memory-swap", "512m", "-p", f"127.0.0.1:{PORT}:8080", "-v", VOLUME + ":/data",
       *(part for name, value in settings.items() for part in ("-e", f"KORTOPIA_{name}={value}")), IMAGE)
    begin = time.perf_counter()
    while True:
        try:
            urllib.request.urlopen(f"http://localhost:{PORT}/actuator/health", timeout=2)
            break
        except OSError:
            if time.perf_counter() - begin > 60: sys.exit(sh("docker", "logs", APP))
            time.sleep(0.05)

    def sign_in(name, password): return call("POST", "/auth/sign-in", {"login": name, "password": password, "device": "measure"})[0]["key"]
    admin = sign_in("keeper", PASSWORD)
    sync = call("POST", "/admin/sync-keys", {"name": "measure"}, admin)[0]["key"]
    ids, keys = {}, {}
    for name in ("anna", "ben", "cleo"):
        password = secrets.token_hex(16)
        ids[name] = call("POST", "/admin/users", {"username": name, "password": password}, admin)[0]["id"]
        keys[name] = sign_in(name, password)
    cards = [card_of(n) for n in range(SETS * CARDS)]
    call("POST", "/ingest/sets", [{"id": f"en/gen{s}", "name": f"Moss Hollow {s}", "official": CARDS} for s in range(SETS)], sync)
    call("POST", "/ingest/cards", [{"id": c["id"], "set": f"en/{c['setID']}", "name": c["name"], "number": c["number"], "versions": c["versions"]} for c in cards], sync)
    for offset in range(DAYS, 0, -1):
        day = time.strftime("%Y-%m-%d", time.gmtime((TODAY - offset) * 86400))
        call("POST", f"/ingest/prices?source=cardmarket&currency=EUR&day={day}", [{"card": c["id"], "version": "normal", "market": pick.randrange(2, 9999)} for c in cards], sync)

    key = "kpb_" + secrets.token_urlsafe(32)
    hashed = base64.urlsafe_b64encode(hashlib.sha256(key.encode()).digest()).decode().rstrip("=")
    number = f"lpad((n % {CARDS} + 1)::text, 3, '0')"
    added = f"(({TODAY - DAYS} + n % {DAYS})::bigint * 86400000 + 36000000)"
    body = (f"""'{{"id":"en/gen' || n / {CARDS} % {SETS} || '-' || {number} || '","name":"Pebblit","number":"' || {number} || '/{CARDS}","setID":"gen' || n / {CARDS} % {SETS} """
            f"""|| '","setName":"Moss Hollow","image":"/images/' || md5(n::text) || md5('s' || n) || '","versions":["normal"]}}'""")
    psql(f"INSERT INTO backoffice_session VALUES ('measure', '{hashed}', 'main', 'http://localhost:1', 'nobody', 'admins', 'measure', 0, {(TODAY + 9) * 86400_000})",
         f"""INSERT INTO portfolio_copy SELECT '{ids["anna"]}', md5('copy' || n)::uuid::text, 'en/gen' || n / {CARDS} % {SETS} || '-' || {number}, {body}, 'normal',
             CASE WHEN n % 2 = 0 THEN 'good' ELSE '' END, {added}, CASE WHEN n > {THERE} THEN {added} + 3600000 END, 1 FROM generate_series(1, {THERE + REMOVED}) n""",
         f"""INSERT INTO portfolio_copy_past SELECT '{ids["anna"]}', md5('copy' || n)::uuid::text, {added} + 1800000, 'normal', 'mint' FROM generate_series(4, {PAST * 4}, 4) n""",
         f"""UPDATE app_user SET portfolio_rev = 1 WHERE id = '{ids["anna"]}'""",
         f"""INSERT INTO portfolio_value_work VALUES ('{ids["anna"]}', 0, 0, 1)""", "VACUUM ANALYZE portfolio_copy, portfolio_copy_past",
         # The worst case: the database doesn't find out by itself that somebody else has the rows after a move.
         *(f"ALTER TABLE {table} SET (autovacuum_enabled = false)" for table in ("portfolio_copy", "portfolio_copy_past")))
    mine = call("POST", "/portfolio/sync", {"changes": [add(n) for n in range(1000)]}, keys["cleo"])[0]
    assert not mine["refused"], mine["refused"]
    first = wait_values("anna", "cleo")
    size = psql("SELECT round(avg(octet_length(card))) FROM portfolio_copy")
    print(f"{THERE:,} copies and {REMOVED:,} removed ones, {PAST:,} rows of what they were before, {size} bytes of card each, {DAYS} days of prices. The days of all of it were worked out in {first:.1f} s.\n")
    print("| What | Time | Sent | |\n|---|---|---|---|")

    def count(name, what="removed_at IS NULL"): return int(psql(f"SELECT count(*) FROM portfolio_copy WHERE user_id = '{ids[name]}' AND {what}"))
    cookies = {"kortopia-backoffice": key}
    with Syncing(keys["cleo"], mine["cursor"]) as alone: time.sleep(4)
    quiet = alone.during(0, float("inf"))
    moving, working = {kind: [] for kind in quiet}, {kind: [] for kind in quiet}
    for giver, receiver in (("anna", "ben"), ("ben", "anna"), ("anna", "ben")):
        status, seconds, size, text = backoffice(f"/users/{ids[giver]}/move?to={ids[receiver]}", cookies)
        assert status == 200 and 'name="name"' in text, f"{status} {re.sub('<[^>]+>', ' ', text)}"
        say(f"The page that asks, {giver} to {receiver}", seconds, size)
        form = {"_csrf": re.search(r'name="_csrf" value="([^"]+)"', text)[1], "to": ids[receiver], "name": receiver}
        late, waited = add(0), {}
        def send_late():
            time.sleep(0.2)
            waited["begin"] = time.perf_counter()
            answer, waited["seconds"], _ = call("POST", "/portfolio/sync", {"changes": [late], "limit": 1}, keys[giver])
            waited["refused"] = answer["refused"]
        with Syncing(keys["cleo"], mine["cursor"]) as meanwhile, concurrent.futures.ThreadPoolExecutor(1) as other:
            begin = time.perf_counter()
            sending = other.submit(send_late)
            try: status, seconds, _, text = backoffice(f"/users/{ids[giver]}/move", cookies, form)
            except TimeoutError:
                running = psql("SELECT now() - query_start, left(query, 300) FROM pg_stat_activity WHERE datname = 'kortopia' AND state = 'active' AND pid <> pg_backend_pid()")
                clean()  # Before the syncs, which wait for the move.
                sys.exit(f"The move from {giver} to {receiver} wasn't done within a minute. The database was busy with:\n{running}")
            end = time.perf_counter()
            sending.result()
            time.sleep(0.2)
        assert status == 303, f"{status} {re.sub('<[^>]+>', ' ', text)}"
        for kind, times in meanwhile.during(begin, end).items(): moving[kind] += times
        with Syncing(keys["cleo"], mine["cursor"]) as after:
            begin = time.perf_counter()
            wait_values("anna", "ben")
            done = time.perf_counter()
        for kind, times in after.during(begin, done).items(): working[kind] += times
        stayed = count(giver, f"id = '{late['copy']}' AND removed_at IS NULL")
        psql(f"DELETE FROM portfolio_copy WHERE id = '{late['copy']}'")
        has = {name: count(name) for name in (giver, receiver)}
        say(f"Move {giver} to {receiver}", seconds, note=f"afterwards {giver} has {has[giver]:,} and {receiver} {has[receiver]:,}, and {count(receiver, 'removed_at > 0'):,} removed ones")
        say(f"{giver}'s sync with a new card, sent 0.2 s after the move began", waited["seconds"], note=f"refused: {len(waited['refused'])}, stayed with {giver}: {stayed}")
        say("Until the days of value are worked out for both, after the answer", done - begin)
        assert has == {giver: 0, receiver: THERE} and not waited["refused"], has

    cursor, pages, seconds, size, got = "", 0, 0, 0, 0
    while True:
        answer, took, wire = call("POST", "/portfolio/sync", {"changes": [], "limit": 500, "cursor": cursor}, keys["ben"])
        cursor, pages, seconds, size, got = answer["cursor"], pages + 1, seconds + took, size + wire, got + len(answer["copies"])
        if not answer["more"]: break
    say("ben's first fetch of the moved portfolio, 500 at a time", seconds, size, f"{pages} requests, {got:,} copies")
    assert got == THERE

    print("\nCleo's sync, each request by itself:\n")
    for what, times in {"no move going on": quiet, "during the three moves": moving, "while the days are worked out": working}.items():
        for kind, seconds in times.items(): print(f"- {kind}, {what}: {describe(seconds)}")
    peak = int(sh("docker", "exec", APP, "cat", "/sys/fs/cgroup/memory.peak"))
    print(f"\nMemory of the server at most, with the files that Linux keeps: {peak / 2**20:.0f} of 512 MB. {sh('docker', 'exec', APP, 'grep', '-E', '^oom', '/sys/fs/cgroup/memory.events').strip()}".replace("\noom", ", oom"))
    print(f"Killed for its memory, and started again: {sh('docker', 'inspect', '-f', '{{.State.OOMKilled}} {{.RestartCount}}', APP).strip()}")
finally:
    clean()

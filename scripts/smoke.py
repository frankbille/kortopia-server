#!/usr/bin/env python3
"""Goes through a running server from outside: sign-in, delivery, sync, prices and images. Everything it sends is invented.

    KORTOPIA_ADMIN_USERNAME=... KORTOPIA_ADMIN_PASSWORD=... scripts/smoke.py http://localhost:8080

Only for a server to try out: it leaves a set named "Smoke test", and removes the user and the key it made.
"""
import base64, gzip, hashlib, json, os, struct, sys, time, urllib.error, urllib.request, uuid, zlib

BASE = sys.argv[1].rstrip("/")
DAY = time.strftime("%Y-%m-%d", time.gmtime())


def call(method, path, body=None, key=None, headers=None, status=200):
    headers = {"Accept-Encoding": "gzip", **(headers or {})}
    if key: headers["Authorization"] = "Bearer " + key
    if isinstance(body, (dict, list)):
        body = json.dumps(body).encode()
        headers.setdefault("Content-Type", "application/json")
    request = urllib.request.Request(BASE + "/api/v1" + path, body, headers, method=method)
    try:
        answer = urllib.request.urlopen(request, timeout=30)
    except urllib.error.HTTPError as error:
        answer = error
    data = answer.read()
    if answer.headers.get("Content-Encoding") == "gzip": data = gzip.decompress(data)
    assert status in (answer.status, None), f"{method} {path}: {answer.status}, not {status}: {data[:300]}"
    return (json.loads(data) if "json" in answer.headers.get("Content-Type", "") and "ndjson" not in answer.headers["Content-Type"] else data), answer.headers


def deliver(path, lines, key):
    return call("POST", path, gzip.compress("\n".join(map(json.dumps, lines)).encode()), key, {"Content-Type": "application/x-ndjson", "Content-Encoding": "gzip"})[0]


def picture(shade):
    """A PNG of 300 x 420, drawn here."""
    rows = b"".join(b"\0" + bytes((shade, (x * 255) // 300, (y * 255) // 420)[c] for x in range(300) for c in range(3)) for y in range(420))
    chunk = lambda kind, data: struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 300, 420, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")


def sign_in(login, password, device):
    return call("POST", "/auth/sign-in", {"login": login, "password": password, "device": device})[0]["key"]


def step(text): print("ok  " + text, flush=True)


for _ in range(120):
    try:
        urllib.request.urlopen(BASE + "/actuator/health", timeout=5)
        break
    except (urllib.error.URLError, ConnectionError, TimeoutError):
        time.sleep(0.5)
else:
    sys.exit("The server didn't start")
info = call("GET", "/server")[0]
step(f"the server is up, version {info['version']}")

call("GET", "/me", status=401)
try: closed = urllib.request.urlopen(BASE + "/backoffice", timeout=30).geturl()
except urllib.error.HTTPError as error: closed = error.code
assert closed == 401 or str(closed).endswith("/backoffice/sign-in"), closed
step("the backoffice is closed" if closed == 401 else "the backoffice asks to sign in")
call("POST", "/auth/sign-in", {"login": os.environ["KORTOPIA_ADMIN_USERNAME"], "password": "a wrong password", "device": "smoke"}, status=401)
admin = sign_in(os.environ["KORTOPIA_ADMIN_USERNAME"], os.environ["KORTOPIA_ADMIN_PASSWORD"], "smoke")
name, password = "smoke-" + uuid.uuid4().hex[:8], uuid.uuid4().hex
user = call("POST", "/admin/users", {"username": name, "password": password}, admin, status=201)[0]
phone, tablet = sign_in(name, password, "phone"), sign_in(name, password, "tablet")
sync = call("POST", "/admin/sync-keys", {"name": name}, admin, status=201)[0]
step("signing in, with a new user and a new sync key")

sets = [{"id": "en/smoke", "name": "Smoke test", "releaseDate": "2020-01-01", "official": 3}]
cards = [{"id": f"en/smoke-{n:03}", "set": "en/smoke", "name": f"Testling {n}", "number": f"{n:03}", "position": n, "versions": ["normal", "reverse"]} for n in (1, 2, 3)]
prices = [{"card": card["id"], "version": version, "market": 125 * n, "low": 50} for n, card in enumerate(cards, 1) for version in card["versions"]]
deliver("/ingest/sets", sets, sync["key"])
deliver("/ingest/cards", cards, sync["key"])
deliver(f"/ingest/prices?source=smoke&currency=EUR&day={DAY}", prices, sync["key"])
before = call("GET", "/changes/cards", key=phone)[0]["cursor"]
again = [deliver("/ingest/sets", sets, sync["key"]), deliver("/ingest/cards", cards, sync["key"]), deliver(f"/ingest/prices?source=smoke&currency=EUR&day={DAY}", prices, sync["key"])]
assert [d["unchanged"] for d in again] == [1, 3, 6] and not any(d["added"] + d["changed"] for d in again), again
assert call("GET", "/changes/cards?cursor=" + before, key=phone)[0]["cards"] == []
call("POST", "/ingest/cards", {}, phone, status=403)
step("delivery, and nothing changes when it is sent again")

full, headers = call("GET", "/sets/en/smoke", key=phone)
assert [c["name"] for c in full["cards"]] == ["Testling 1", "Testling 2", "Testling 3"], full
call("GET", "/sets/en/smoke", key=phone, headers={"If-None-Match": headers["ETag"]}, status=304)
assert len(call("GET", "/sets/en/smoke/prices", key=phone)[0]["prices"]) == 6
history = call("GET", "/cards/en/smoke-002/prices/history", key=phone)[0]["series"]
assert history[0]["points"][-1] == {"day": DAY, "market": 250, "low": 50}, history
step("a full set, its prices and the history of a card")

rates, headers = call("GET", "/rates", key=phone, status=None)
if "rates" in rates:
    assert rates["base"] == "EUR" and rates["rates"]["EUR"] == 1 and {"DKK", "USD"} <= rates["rates"].keys(), rates
    call("GET", "/rates", key=phone, headers={"If-None-Match": headers["ETag"]}, status=304)
    assert call("GET", "/rates/history?from=" + rates["day"], key=phone)[0]["days"] == [{"day": rates["day"], "rates": rates["rates"]}]
    step(f"exchange rates from {rates['day']}")
else:
    assert rates["code"] == "no_rates" and call("GET", "/rates/history", key=phone)[0]["days"] == [], rates
    step("no exchange rates yet, and it says so")

boundary, image = uuid.uuid4().hex, picture(int(time.time()) % 256)
form = (f'--{boundary}\r\nContent-Disposition: form-data; name="large:en/smoke-001"; filename="1.png"\r\nContent-Type: image/png\r\n\r\n').encode() + image + f"\r\n--{boundary}--\r\n".encode()
call("POST", "/ingest/images", form, sync["key"], {"Content-Type": "multipart/form-data; boundary=" + boundary})
changed = call("GET", "/changes/cards?cursor=" + before, key=phone)[0]["cards"]
assert [c["id"] for c in changed] == ["en/smoke-001"], changed
large, headers = call("GET", "/images/en/smoke-001/large?v=" + changed[0]["images"]["large"], key=phone)
assert large == image and "immutable" in headers["Cache-Control"]
small, headers = call("GET", "/images/en/smoke-001/small", key=phone)
assert small[:2] == b"\xff\xd8" and headers["Content-Type"] == "image/jpeg"
call("GET", "/images/en/smoke-001/small", status=200 if info["publicCatalog"] else 401)
step("a picture, and the small one the server made")

fingerprint, checksum, method = os.urandom(3072), hashlib.sha256(image).hexdigest(), "?method=vision2-crop1"
deliver("/ingest/fingerprints" + method, [{"card": "en/smoke-001", "fingerprints": [{"picture": checksum, "data": base64.b64encode(fingerprint).decode()}]}], sync["key"])
listed = call("GET", "/ingest/fingerprints" + method, key=sync["key"])[0]
assert {"card": "en/smoke-001", "pictures": [checksum]} in map(json.loads, listed.splitlines()), listed[:300]
fetched = {c["card"]: c["fingerprints"] for c in call("GET", "/changes/fingerprints" + method, key=phone)[0]["cards"]}
assert [base64.b64decode(f) for f in fetched["en/smoke-001"]] == [fingerprint]
step("a fingerprint for the scanner, listed and fetched as it was sent")


# Two days ago: the server's days are Central European, so a copy from "now" can belong to the day after DAY, which has no prices yet.
def add(n, condition=""): return {"id": str(uuid.uuid4()), "type": "add", "condition": condition, "copy": str(uuid.uuid4()), "version": "normal", "at": int((time.time() - 2 * 86400) * 1000),
                    "card": {"id": f"en/smoke-{n:03}", "name": f"Testling {n}", "number": f"{n:03}/003", "setID": "smoke", "setName": "Smoke test", "versions": ["normal", "reverse"]}}


from_phone, from_tablet = [add(1), add(2)], [add(2), add(3, "good")]
mine = call("POST", "/portfolio/sync", {"changes": from_phone}, phone)[0]
call("POST", "/portfolio/sync", {"changes": from_tablet}, tablet)
call("POST", "/portfolio/sync", {"changes": from_tablet}, tablet)
theirs = call("POST", "/portfolio/sync", {"changes": [], "cursor": mine["cursor"]}, phone)[0]
assert {c["id"] for c in mine["copies"] + theirs["copies"]} == {c["copy"] for c in from_phone + from_tablet}
step("two devices that added cards without a connection have all of them")
shares = theirs["conditionShares"]
assert shares["near-mint"] == 100 and 0 < shares["poor"] < shares["good"] < 100, shares

# Worked out a moment after the answer.
for _ in range(100):
    values = call("GET", "/portfolio/values", key=phone)[0]
    today = [(d["value"], d["copies"], d["unpriced"]) for d in values["days"] if (d["day"], d["source"]) == (DAY, "smoke")]
    if today == [(125 + 250 + 250 + (375 * shares["good"] + 99) // 100, 4, 0)]: break
    time.sleep(0.1)
else:
    sys.exit(f"The value of {DAY} is {today}")
assert call("GET", "/portfolio/values?cursor=" + values["cursor"], key=phone)[0]["days"] == []
step("the value of the portfolio today, with a worn card, and nothing more with the cursor")

# The worn card is graded, on a new app. An app that doesn't know about it then changes the condition.
company = next(c for c in theirs["gradingCompanies"] if c["code"] == "psa")
grading = {"company": "psa", "grade": company["grades"][0]["code"], "number": company["numberExample"]}
worn = from_tablet[1]["copy"]
def change(**fields): return call("POST", "/portfolio/sync", {"changes": [{"id": str(uuid.uuid4()), "type": "change", "copy": worn, **fields}]}, phone)[0]
def saved(answer): return next(c for c in answer["copies"] if c["id"] == worn)
assert saved(change(grading=grading))["grading"] == grading
kept = saved(change(condition="poor"))
assert (kept["condition"], kept["grading"]) == ("poor", grading), kept
assert [r["code"] for r in change(grading={"company": "psa", "grade": "9.5"})["refused"]] == ["invalid"]
ungraded = saved(change(grading={"company": ""}))
assert "grading" not in ungraded and ungraded["condition"] == "poor", ungraded
step("a graded card, that an older app changed without losing the grading, and that isn't graded any more")

# Prices for graded copies are kept apart from the ordinary ones. A copy of its own, from two days ago, so that it is graded on DAY too.
call("POST", "/portfolio/sync", {"changes": [{**add(3), "grading": grading}]}, phone)
slab = {"card": "en/smoke-003", "version": "normal", "company": "psa", "grade": grading["grade"]}
assert slab in map(json.loads, call("GET", "/ingest/graded-cards", key=sync["key"])[0].splitlines())
ordinary = call("GET", "/changes/prices", key=phone)[0]
graded_prices = f"/ingest/graded-prices?source=smokeslabs&currency=USD&day={DAY}"
first, second = [deliver(graded_prices, [{**slab, "market": 4200}], sync["key"]) for _ in range(2)]
assert first["refusedCount"] == 0 and (second["unchanged"], second["added"], second["changed"]) == (1, 0, 0), (first, second)
def graded_price(): return [(p["source"], p.get("market")) for p in call("GET", "/portfolio/graded-prices", key=phone)[0]["prices"] if all(p[k] == v for k, v in slab.items()) and p["source"] == "smokeslabs"]
assert graded_price() == [("smokeslabs", 4200)], graded_price()
assert call("GET", "/changes/prices?cursor=" + ordinary["cursor"], key=phone)[0]["prices"] == []
def graded_today():
    days = call("GET", "/portfolio/values?graded=true", key=phone)[0]["days"]
    return [(g["value"], g["copies"]) for d in days if (d["day"], d["source"]) == (DAY, "smoke") for g in d["graded"] if g["source"] == "smokeslabs"]
def wait_for(expected):
    for _ in range(100):
        if graded_today() == expected: return
        time.sleep(0.1)
    sys.exit(f"The graded value of {DAY} is {graded_today()}, not {expected}")
wait_for([(4200, 1)])
step("a price for a graded copy, delivered twice, in the value with graded=true and not among the ordinary prices")
deliver(graded_prices, [slab], sync["key"])
assert graded_price() == [("smokeslabs", None)], graded_price()
wait_for([])
step("and it is taken away again")

mine = call("GET", "/me/scans", key=phone)[0]
if info["scanResults"]:
    def scan(revision, truth, card=None, **more): return {"id": name_of_scan, "revision": revision, "at": int(time.time() * 1000) - 60_000, "app": "1.0 (1)", "system": "26.0", "device": "iPhone18,1", "data": "vision2-crop1/3", "answer": "card",
                                                          "card": "en/smoke-001", "rule": "artwork", "considered": [{"card": "en/smoke-001", "similarity": 0.8}], "truth": truth, **({"rightCard": card} if card else {}), **more}
    def send(*scans, status=200): return call("POST", "/me/scans", {"collection": mine["collection"], "scans": scans}, phone, status=status)[0]
    name_of_scan = str(uuid.uuid4())
    corrected = scan(3, "corrected", "en/smoke-002")
    assert send(corrected) == send(corrected) == send(scan(1, "unknown")) == {"scans": 1, "replays": 0, "refused": []}
    assert [r["code"] for r in send(corrected, {**corrected, "picture": "x"})["refused"]] == ["invalid"]
    call("DELETE", "/me/scans", key=tablet)
    assert send(corrected, status=409)["code"] == "scans_deleted" and call("GET", "/me/scans", key=phone)[0]["scans"] == 0
    step("a scan that was sent twice and corrected, and that didn't come back when it was deleted")
else:
    step("no scans are taken in, and it says so")

call("DELETE", "/admin/users/" + user["id"], key=admin, status=204)
call("GET", "/me", key=phone, status=401)
call("DELETE", "/admin/sync-keys/" + sync["id"], key=admin, status=204)
call("POST", "/ingest/cards", b"", sync["key"], {"Content-Type": "application/x-ndjson"}, status=401)
step("the user and the key are gone, and no longer work")
call("POST", "/auth/sign-out", key=admin, status=204)

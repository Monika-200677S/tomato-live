#!/usr/bin/env python3
"""Load simulator (standard library only): moving riders, many orders, invariant checks.

  python3 scripts/simulate.py --base http://localhost:8080            # 100 riders, 200 orders
  python3 scripts/simulate.py --base http://localhost:8080 --eval     # 300 orders in 2 minutes
Needs EVALUATION_ENABLED=true on the server.
"""
import argparse, hashlib, hmac, json, random, threading, time, uuid
import urllib.error, urllib.request
from concurrent.futures import ThreadPoolExecutor

p = argparse.ArgumentParser()
p.add_argument("--base", default="http://localhost:8080")
p.add_argument("--riders", type=int, default=100)
p.add_argument("--orders", type=int, default=200)
p.add_argument("--seconds", type=int, default=120, help="spread order creation over this long")
p.add_argument("--secret", default="whsec_aiopen_r2_test")
p.add_argument("--eval", action="store_true", help="300 orders spread over 120 seconds")
p.add_argument("--report", help="also write the results to this JSON file")
args = p.parse_args()
if args.eval:
    args.orders, args.seconds = 300, 120

lock = threading.Lock()
assigned = {}      # order id -> set of rider ids that got a successful accept
carrying = {}      # rider id -> orders accepted and not yet delivered
peak = {}          # rider id -> highest load seen
errors = []
delivered = set()
stop = threading.Event()
latency = []       # seconds per HTTP request
ready_at = {}      # order id -> when it was marked READY
dispatch = {}      # order id -> seconds from READY to accepted


def percentile(values, q):
    if not values:
        return None
    ordered = sorted(values)
    return round(ordered[min(len(ordered) - 1, int(q * len(ordered)))], 3)


def call(method, path, token=None, body=None, headers=None, raw=None):
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(args.base + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    started = time.time()
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        # 409 on accept is the expected answer to a lost or expired offer.
        if not (e.code == 409 and path.endswith("/accept")):
            errors.append(f"{e.code} {method} {path}")
        return e.code, {}
    except Exception as e:  # network trouble is reported, not fatal
        errors.append(f"{type(e).__name__} {method} {path}")
        return 0, {}
    finally:
        latency.append(time.time() - started)


def ride(rider, start):
    lat, lng = start
    mine = {}          # order id -> time accepted
    last_ping = 0
    base = f"/api/riders/{rider['id']}"
    while not stop.is_set():
        if time.time() - last_ping >= 5:
            lat += random.uniform(-0.0005, 0.0005)
            lng += random.uniform(-0.0005, 0.0005)
            call("POST", base + "/location", rider["token"], {"lat": lat, "lng": lng})
            last_ping = time.time()
        for offer in call("GET", base + "/offers", rider["token"])[1].get("offers", []):
            status, _ = call("POST", f"{base}/offers/{offer['offer_id']}/accept", rider["token"])
            if status == 200:
                order = offer["order_id"]
                mine[order] = time.time()
                with lock:
                    assigned.setdefault(order, set()).add(rider["id"])
                    if order in ready_at:
                        dispatch.setdefault(order, time.time() - ready_at[order])
                    carrying.setdefault(rider["id"], set()).add(order)
                    peak[rider["id"]] = max(peak.get(rider["id"], 0), len(carrying[rider["id"]]))
        for order, since in list(mine.items()):
            if time.time() - since > 8:
                path = f"/api/orders/{order}/status"
                call("POST", path, rider["token"], {"status": "PICKED_UP"})
                with lock:
                    carrying[rider["id"]].discard(order)
                if call("POST", path, rider["token"], {"status": "DELIVERED"})[0] == 200:
                    with lock:
                        delivered.add(order)
                del mine[order]
        stop.wait(2)


def place(i, restaurants, customers):
    # Wait until this order's slot, so orders really arrive within --seconds.
    time.sleep(max(0, started + i * args.seconds / max(args.orders, 1) - time.time()))
    restaurant = random.choice(restaurants)
    customer = random.choice(customers)
    status, order = call("POST", "/api/orders", customer["token"],
                         {"restaurant_id": restaurant["id"], "total": 250,
                          "drop": {"lat": 19.08 + random.uniform(-.01, .01),
                                   "lng": 72.88 + random.uniform(-.01, .01)}},
                         {"Idempotency-Key": str(uuid.uuid4())})
    if status != 201:
        errors.append(f"create failed {status}")
        return None
    body = json.dumps({"id": str(uuid.uuid4()), "type": "payment.succeeded",
                       "data": {"order_id": order["id"], "amount": 250}}).encode()
    t = str(int(time.time()))
    sig = hmac.new(args.secret.encode(), t.encode() + b"." + body, hashlib.sha256).hexdigest()
    call("POST", "/api/payments/webhook", raw=body, headers={"X-Signature": f"t={t},v1={sig}"})
    ready_at[order["id"]] = time.time()
    call("POST", f"/api/orders/{order['id']}/status", restaurant["token"], {"status": "READY"})
    return order["id"]


status, actors = call("POST", "/api/eval/actors", body={
    "riders": args.riders, "restaurants": 20, "customers": 50,
    "near": {"lat": 19.076, "lng": 72.8777}, "rider_capacity": 2})
if status != 200:
    raise SystemExit(f"Could not create actors (HTTP {status}). Is EVALUATION_ENABLED=true?")

threads = [threading.Thread(target=ride, daemon=True, args=(r, (19.076 + random.uniform(-.01, .01),
                                                               72.8777 + random.uniform(-.01, .01))))
           for r in actors["riders"]]
for t in threads:
    t.start()

started = time.time()
with ThreadPoolExecutor(max_workers=40) as pool:
    ids = [i for i in pool.map(lambda n: place(n, actors["restaurants"], actors["customers"]),
                               range(args.orders)) if i]
deadline = time.time() + 180
while time.time() < deadline and len(delivered) < len(ids):
    time.sleep(2)
stop.set()

results = {
    "orders_requested": args.orders,
    "orders_created": len(ids),
    "orders_assigned": len(assigned),
    "orders_delivered": len(delivered),
    "dispatch_latency_s": {"p50": percentile(list(dispatch.values()), .5),
                           "p95": percentile(list(dispatch.values()), .95)},
    "api_latency_s": {"p50": percentile(latency, .5), "p95": percentile(latency, .95)},
    "requests": len(latency),
    "failed_requests": len(errors),
    "failed_examples": errors[:5],
    "duplicate_assignments": sum(1 for r in assigned.values() if len(r) > 1),
    "capacity_violations": sum(1 for n in peak.values() if n > 2),
    "elapsed_s": round(time.time() - started),
}
print(json.dumps(results, indent=2))
if args.report:
    with open(args.report, "w") as f:
        json.dump(results, f, indent=2)
passed = (len(ids) == args.orders and len(delivered) == len(ids) and not errors
          and not results["duplicate_assignments"] and not results["capacity_violations"])
print("PASS" if passed else "FAIL")
raise SystemExit(0 if passed else 1)

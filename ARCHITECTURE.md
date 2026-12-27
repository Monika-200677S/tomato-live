# Architecture

One Spring Boot deployable with separate modules, PostgreSQL for durable state, Redis for live state.

```mermaid
flowchart LR
  C[Customer] -->|POST /api/orders| API[Order API]
  P[Payment provider] -->|signed webhook| API
  R[Restaurant] -->|status| API
  API --> PG[(PostgreSQL)]
  API -->|READY: job row in same transaction| Q[(dispatch_jobs queue)]
  W[Dispatch worker] -->|claim: FOR UPDATE SKIP LOCKED| Q
  W -->|nearest riders: GEOSEARCH| RD[(Redis)]
  W -->|offer, 30s| PG
  D[Rider] -->|ping every 5s| LOC[Location ingestion]
  LOC -->|GEOADD + ZADD| RD
  D -->|accept offer| API
  LOC -->|publish order id| RD
  RD -->|pub/sub| GW[SSE gateway]
  GW -->|status, position, ETA| C
```

## Modules (`src/main/java/tomato_live`)

| Package | Job |
|---|---|
| auth, user, config | JWT, roles, security rules, rate limit |
| order | creation, idempotency, state machine |
| dispatch | queue, worker, offers, accept |
| rider | location store, rider-order index |
| tracking | SSE gateway, ETA |
| payment | signature check, idempotent processing |
| support | tools, optional LLM loop, delay classification |
| evaluation | test actor hook |

## Data model

- `app_users(id, email unique, password bcrypt, role, lat, lng)`
- `riders(id, user_id unique, capacity, active_orders)`
- `customer_orders(id, customer_id, restaurant_id, rider_id, status, total, paid, idempotency_key, request_hash, locations, stage timestamps)`; unique `(customer_id, idempotency_key)`
- `rider_offers(id, order_id, rider_id, status, created_at, expires_at)`
- `dispatch_jobs(order_id primary key, run_at)`
- `payment_events(event_id primary key, processed_at)`

Relationships (by id): a customer and a restaurant have many orders; an order has at most one rider and many offers, at most one of them PENDING or ACCEPTED (partial unique index); a queued order has one dispatch job.

- Redis: `riders:moved` (hash of last movement over 25 m), `riders:geo` (geo set), `riders:seen` (sorted set of last ping), `rider:{id}:orders` (set), channel `order-updates`

## Redis GEO design

`riders:geo` holds positions, `riders:seen` the last ping time. Queries use `GEOSEARCH` by radius, then keep only riders seen in the last 60 s. The sweeper removes silent riders' positions but keeps their last-seen time so support can say the data is stale.

## Dispatch worker flow

```mermaid
flowchart TD
  A[job due] --> B[lock order, claim job SKIP LOCKED]
  B --> C{still READY without rider?}
  C -- no --> X[delete job]
  C -- yes --> D{live offer?}
  D -- yes --> E[run again at its expiry]
  D -- no --> F[GEOSEARCH, rank with batching cost and surge radius]
  F --> G{rider row free and has capacity?}
  G -- yes --> H[create 30 s offer]
  G -- none --> I[retry in 2 s]
```

## Payment event processing

Verify HMAC over the raw bytes and the timestamp, parse, lock the order, stop if the event id or the payment was already applied, check the amount, then record the event and move PLACED to ACCEPTED in one transaction.

## SSE event flow

Subscribe (ownership check) sends a snapshot. After a commit or a rider ping the order id is published on `order-updates`; the instance holding the connection re-reads the order and sends `order-update`. Heartbeats every 15 s drop dead connections; a client reconnects and receives a fresh snapshot.

## AI tool-calling

```mermaid
sequenceDiagram
  participant C as Client
  participant S as SupportService
  participant M as LlmProvider
  participant T as SupportTools
  C->>S: question
  S->>T: get_order_details (ownership)
  S->>M: question + tool allowlist
  M-->>S: tool request
  S->>T: authorize and run
  T-->>S: facts
  S->>M: tool result
  M-->>S: answer
  S->>S: grounding check
  S-->>C: answer, source LLM or FALLBACK
```

## Failure handling

| Failure | Behaviour |
|---|---|
| Redis down during dispatch | transaction fails, job stays queued and is retried |
| Redis down on location ping | 503, rider retries in 5 s |
| Redis down on publish or rate limit | logged; the request still succeeds |
| LLM down, slow or ungrounded | rule-based answer marked FALLBACK |
| Two workers, one job | second skips it |

## How double assignment is prevented

1. Every accept runs in a transaction that first locks the order row (`SELECT ... FOR UPDATE`). Accepts for one order run one at a time.
2. After the lock it checks: offer still pending and not expired, order READY and without rider.
3. It then locks the rider row and checks `active_orders < capacity`.
4. The worker never creates a second live offer for an order, and counts a rider's live offers as reserved capacity.

Lock order is always order, then job, then rider. The worker takes rider locks with `SKIP LOCKED`, so it never waits on a rider.

## Accept after the timeout

An offer lives 30 seconds. A later accept gets `409 OFFER_EXPIRED` and changes nothing else. The worker has the job scheduled for the expiry time, marks the offer EXPIRED and offers the next nearest rider. A rider who let it time out is skipped for 2 minutes.

## How location writes scale

A ping is two `O(log N)` Redis writes and no SQL write; rider ownership is cached in memory. 100 riders every 5 s is 20 pings/s. To grow: run more API instances (they are stateless apart from SSE connections, which are fed by Redis pub/sub), then partition the geo key by city or geohash cell. Riders silent for 60 s are ignored at once by queries and removed by a sweeper.

## Why a database table as the queue

The job is inserted in the same transaction that sets READY, so there is no window where one succeeds without the other. `SKIP LOCKED` lets several instances consume it. The cost is polling; at much higher volume I would move to Redis Streams or Kafka with an outbox.

## Trade-offs and limits

- ETA is straight-line distance x 1.3 at 20 km/h plus estimated prep time; there is no road or traffic data.
- Batching ranks a rider higher when the new order is near the one not yet picked up, and lower otherwise; it is a preference, so an incompatible second order is still possible when nobody else is free. No route optimiser.
- Surge score is queued orders per online rider; above `SURGE_THRESHOLD` the radius is multiplied.
- A worker instance wakes for orders it committed itself; other instances find work at their next sweep.
- Delay confidence values are fixed heuristics per rule, not probabilities.
- The LLM only words the answer. A reply that does not quote the real status is discarded for a rule-based one. Without an LLM key, support is rule-based over the same tools.
- Redis is required. If it restarts, riders reappear on their next ping.

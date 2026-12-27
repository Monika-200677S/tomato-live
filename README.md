# Tomato Live: order dispatch and live tracking backend

A food delivery backend: order lifecycle with idempotency, queue-driven rider dispatch, live SSE tracking with ETA, signed payment webhooks and a tool-calling support assistant.

Java 21, Spring Boot 4, PostgreSQL 16 (Flyway), Redis 7 (GEO, pub/sub), SSE. Design: [ARCHITECTURE.md](ARCHITECTURE.md). OpenAPI UI: `/docs`.

## Prerequisites

Java 21, and Docker (for PostgreSQL and Redis) or your own PostgreSQL 14+ and Redis 6.2+. Maven comes with the wrapper.

## Run locally

```bash
docker compose up -d                    # PostgreSQL
docker run -d -p 6379:6379 redis:7      # Redis
export JWT_SECRET=any-long-random-string-of-32-characters
export PAYMENT_WEBHOOK_SECRET=whsec_aiopen_r2_test
export EVALUATION_ENABLED=true
export DEMO_PASSWORD=TomatoDemo@2026
./mvnw spring-boot:run        # Windows: use $env:NAME="value" and .\mvnw.cmd
```

All settings are listed in [.env.example](.env.example).

## Test

```bash
./mvnw verify                                   # needs the compose services running
```

### Load simulator

Needs a running server with `EVALUATION_ENABLED=true`.

```bash
python3 scripts/simulate.py --base http://localhost:8080            # 100 riders, 200 orders
python3 scripts/simulate.py --base http://localhost:8080 --eval --report load.json   # 300 orders in 2 minutes
```

It reports created, assigned and delivered orders, dispatch and API latency (p50/p95), failed requests, duplicate assignments and capacity violations. It exits non-zero on any failure. GitHub Actions runs the tests and the 300-order profile on every push.

## Test logins

Created at startup when `DEMO_PASSWORD` is set (password `TomatoDemo@2026` on the deployment):

`customer@demo.tomatolive.test`, `restaurant@demo.tomatolive.test`, `rider@demo.tomatolive.test`, `admin@demo.tomatolive.test`

## API

| Method | Path | Who |
|---|---|---|
| POST | `/api/auth/register`, `/api/auth/login` | public |
| POST | `/api/orders` (`Idempotency-Key`) | customer |
| GET | `/api/orders`, `/api/orders/:id` | people on the order |
| POST | `/api/orders/:id/status` | restaurant, assigned rider, customer (cancel), admin |
| POST | `/api/riders/:id/location` | that rider |
| GET | `/api/riders/:id/offers` | that rider |
| POST | `/api/riders/:id/offers/:offerId/accept` | that rider |
| GET | `/api/orders/:id/track` (SSE) | people on the order |
| POST | `/api/payments/webhook` | signed |
| POST | `/api/support/ask` | customer, admin |
| GET | `/api/ops/delays` | admin |
| GET | `/api/orders/:id/delay` | people on the order |
| POST | `/api/riders` | rider (create own profile) |
| POST | `/api/riders/:id/orders/:orderId/status` | assigned rider |
| GET | `/health`, `/health/ready` | public |
| POST | `/api/eval/actors` | only if `EVALUATION_ENABLED=true` |

### Request examples

```json
POST /api/orders
{"restaurant_id": "<uuid>", "total": 450, "drop": {"lat": 19.08, "lng": 72.88}}

POST /api/riders/:id/location
{"lat": 19.076, "lng": 72.877}

POST /api/orders/:id/status
{"status": "READY"}

POST /api/support/ask
{"order_id": "<uuid>", "question": "why is it late?"}
```

A successful payment webhook marks the order paid and moves it to ACCEPTED. An unpaid order cannot be accepted.

### Payment webhook signature

```bash
BODY='{"id":"evt-1","type":"payment.succeeded","data":{"order_id":"<uuid>","amount":450}}'
T=$(date +%s)
SIG=$(printf '%s.%s' "$T" "$BODY" | openssl dgst -sha256 -hmac "$PAYMENT_WEBHOOK_SECRET" -r | cut -d' ' -f1)
curl -X POST localhost:8080/api/payments/webhook -H "X-Signature: t=$T,v1=$SIG" -H 'Content-Type: application/json' -d "$BODY"
```

Timestamps older than 5 minutes are rejected. A repeated event id returns `{"status":"duplicate"}` and changes nothing.

### Evaluation hook

`POST /api/eval/actors` exists only when `EVALUATION_ENABLED=true` (default `false`, returns 404).

### Live tracking

`GET /api/orders/:id/track` sends `order-update` events with status, rider position, `etaMinutes` and `etaAt`. Send the JWT as a Bearer header, or `?token=` for a browser `EventSource`.

### Errors

Every error has the same shape: `{"timestamp","status","code","message","path"}`.

## AI support: how tool calling works

`POST /api/support/ask` with `{"question": "...", "order_id": "<optional>"}`.

1. The server loads the order for the caller (ownership check).
2. The model receives the question and an allowlist of tools, and asks for the ones it needs.
3. The server authorizes and runs each call, and returns the result to the model.
4. The reply is checked: no different status, no number that is not in a tool result, no false "delivered". Otherwise it is discarded. This check is a safety net, not a proof.

Tools: `get_order_details`, `get_rider_location`, `calculate_order_eta`, `get_order_event_history`, `classify_delivery_delay`, and for admins `get_operations_delay_summary`.

The response has `source` = `LLM` or `FALLBACK` (with `fallback_reason`), and every `tool_calls` entry with its result.

| Variable | Meaning |
|---|---|
| `LLM_PROVIDER` | `openai` (any OpenAI-compatible API) or `none` |
| `LLM_API_URL` | full chat completions URL |
| `LLM_API_KEY`, `LLM_MODEL` | key and a model that supports tool calling |
| `LLM_TIMEOUT_SECONDS` | per call, default 8 |

Another vendor API can be added by implementing `LlmProvider`.

## Deployment (Render + Neon)

1. Push to a public GitHub repository and wait for the Actions run to pass.
2. Create a PostgreSQL database on Neon. Note host, database, user and password.
3. In Render choose New, Blueprint, and select the repository (`render.yaml` adds the web service and Redis-compatible store).
4. Set `DB_URL` (`jdbc:postgresql://HOST/DB?sslmode=require`), `DB_USERNAME`, `DB_PASSWORD`, `DEMO_PASSWORD` and the `LLM_*` variables.
5. Check `/health/ready` and `/docs`.

Free Render services sleep after 15 minutes without traffic and have 0.1 CPU. Ping `/health` with an uptime monitor, and use a larger instance if the load test is slow.

## Database migrations

Flyway, in `src/main/resources/db/migration`. The upgrade from the first version is additive: old columns and rows are kept.

## Feature status

"Implemented" means the code exists. It counts as verified only when the GitHub Actions run for that commit is green.

| Item | Automated check |
|---|---|
| M1 auth, roles | `TrackingAndSupportIT` (ownership, 403) |
| M2 state machine, idempotency | `RulesTest`, `DispatchRaceIT` |
| M3 locations, offline riders | `DispatchRaceIT` |
| M4 dispatch, timeout, capacity, Redis failure | `DispatchRaceIT` |
| M5 live tracking | `TrackingAndSupportIT` |
| M6 payments | `RulesTest`, `DispatchRaceIT` |
| M7 tools, fallback, delay categories | `SupportRulesTest`, `TrackingAndSupportIT` |
| Batching, surge, rate limiting | no dedicated test |

## AI usage log

- 25-26 Dec: Claude (Anthropic) reviewed my first version and rewrote most of the backend: queue-based dispatch, Redis GEO, payment and tracking changes, AI support tools, migrations, tests, simulator, deployment files and documentation.
- Add other tools you used (for example Cursor or Copilot) here.

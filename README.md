# Tomato Live

A Spring Boot backend for food orders, payment-gated order acceptance, asynchronous rider dispatch, and live delivery tracking.

See [ARCHITECTURE.md](ARCHITECTURE.md) for system components, order and payment flow, dispatch concurrency, tracking, and deployment trade-offs.

## Run locally

Requirements: Java 21. The frontend also needs Node.js 20.19+ and npm. Maven Wrapper downloads Maven and project dependencies on the first run.

```powershell
.\mvnw.cmd spring-boot:run
```

The default profile uses an in-memory H2 database. Enable the automated actor setup endpoint in the same terminal before starting:

```powershell
$env:APP_EVAL_ACTORS_ENABLED = "true"
.\mvnw.cmd spring-boot:run
```

OpenAPI UI: `http://localhost:8080/docs`  
Health check: `http://localhost:8080/actuator/health`

If port `8080` is already occupied on your machine, run the backend and frontend on the available port `8081` instead:

```powershell
$env:APP_EVAL_ACTORS_ENABLED = "true"
$env:SERVER_PORT = "8081"
.\mvnw.cmd spring-boot:run
```

In the frontend terminal, set its proxy to the same backend port before starting Vite:

```powershell
$env:VITE_API_PROXY_TARGET = "http://localhost:8081"
Set-Location frontend
npm run dev
```

## Frontend dispatch desk

The React/TypeScript demo uses the real API through a Vite development proxy. Start the backend with `APP_EVAL_ACTORS_ENABLED=true`, then in another PowerShell terminal:

```powershell
Set-Location frontend
npm install
npm run dev
```

Open `http://localhost:5173`. Choose **Open demo workspace** to create real test actors, then place an order. The order remains unpaid until a correctly signed mock webhook is sent; the UI shows a copyable command without exposing the webhook secret in browser code:

```powershell
Set-Location ..
python scripts\pay_order.py --order-id <order-id> --amount 28.50
```

After payment succeeds, refresh the order, mark it READY as the restaurant, accept the rider offer, send location pings, and watch the customer SSE tracking panel update. Set `VITE_API_PROXY_TARGET` if the backend is not on `http://localhost:8080`. Set `VITE_API_BASE_URL` when the UI is served separately from the API.

The Docker image builds the frontend and serves it from the Spring Boot app, so the UI and API share one origin. For deployment, use PostgreSQL and set secrets through the hosting provider rather than committing them.

## Authentication and actors

All API requests except the actor setup endpoint and payment webhook require `Authorization: Bearer <JWT>`. Tokens carry `sub`, `actor_id`, and a `roles` claim; roles are `CUSTOMER`, `RESTAURANT`, `RIDER`, and `ADMIN`. Test actors receive valid JWTs signed with `JWT_SECRET`.

`POST /api/eval/actors` is disabled unless `APP_EVAL_ACTORS_ENABLED=true`.

```json
{
  "riders": 2,
  "restaurants": 1,
  "customers": 1,
  "near": { "lat": 37.7749, "lng": -122.4194 },
  "rider_capacity": 2
}
```

The response contains `riders` (`id`, `token`, `capacity`), `restaurants` (`id`, `token`), and `customers` (`id`, `token`). This hook creates persisted actors at the given coordinates.

## Order lifecycle and API examples

1. A customer creates an unpaid `PLACED` order. The `Idempotency-Key` is scoped to the customer; retries return the original order.
2. A valid `payment.succeeded` webhook changes `PLACED` to `ACCEPTED`. A restaurant can then change it to `READY`.
3. `READY` creates a durable dispatch job. A separate scheduled worker offers it to the nearest online rider with capacity. Rider acceptance assigns the rider; the order remains `READY` until pickup.
4. The assigned rider advances the order through `PICKED_UP` and `DELIVERED`. A customer can cancel only while `PLACED` or `ACCEPTED`.

Create an order:

```http
POST /api/orders
Authorization: Bearer <customer-token>
Idempotency-Key: order-001
Content-Type: application/json

{
  "restaurant_id": "<restaurant-id>",
  "total": 24.50,
  "delivery_lat": 37.7751,
  "delivery_lng": -122.4189
}
```

`delivery_lat` and `delivery_lng` can both be omitted; the customer's actor location is then used. The response includes `id`, `status`, and `total`.

Webhook payloads must be signed exactly as received:

```json
{
  "id": "evt-001",
  "type": "payment.succeeded",
  "data": { "order_id": "<order-id>", "amount": 24.50 }
}
```

Header format: `X-Signature: t=<unix-seconds>,v1=<hex-HMAC-SHA256>`, where the HMAC key is `PAYMENT_WEBHOOK_SECRET` and the signed bytes are UTF-8 timestamp, a dot, then the exact raw request body. Timestamps older/newer than five minutes are rejected. Event IDs are persisted for idempotency; reusing an event ID with different data is rejected.

Status update:

```http
POST /api/orders/<order-id>/status
Authorization: Bearer <restaurant-token>
Content-Type: application/json

{ "status": "READY" }
```

Other required routes:

| Method | Path | Role |
|---|---|---|
| `POST` | `/api/orders` | Customer |
| `POST` | `/api/orders/{id}/status` | Restaurant, assigned rider, or customer (cancellation only) |
| `GET` | `/api/orders/{id}` | Order participants or admin |
| `POST` | `/api/riders/{id}/location` | Rider |
| `GET` | `/api/riders/{id}/offers` | Rider |
| `POST` | `/api/riders/{id}/offers/{offerId}/accept` | Rider |
| `POST` | `/api/riders/{id}/orders/{orderId}/batch` | Rider |
| `POST` | `/api/payments/webhook` | Signed provider request |
| `GET` | `/api/orders/{id}/track` | Order's customer (SSE) |
| `POST` | `/api/support/ask` | Customer |
| `GET` | `/api/ops/orders/{id}/delay` | Admin |

Errors use one JSON shape: `timestamp`, `status`, `error`, `message`, and `path`.

## Dispatch and concurrency

Dispatch is not performed on the status HTTP request. The request transaction changes the order to `READY` and inserts a uniquely keyed dispatch job. A scheduled worker claims jobs under a database row lock, checks rider freshness and capacity under a rider row lock, then creates a 30-second offer and marks the job `OFFERED` in the same transaction.

Pending offers reserve rider capacity. Acceptance locks the offer, dispatch job, rider, and order; it commits the rider assignment and job completion atomically. The job lock permits only one active offer for an order. Expired offers are marked expired and the job is re-queued; late accepts return `409` and cannot assign the order. Riders already offered that order are skipped on retry.

The latest rider position and `last_seen_at` are stored on the rider row rather than appending every five-second ping. Indexed latitude/longitude/time bounding-box filtering around the restaurant limits dispatch candidates, with Haversine distance used to choose the nearest rider. A rider is online only if a location ping was received within 60 seconds. For a larger multi-region deployment, move this lookup to Redis GEO or PostGIS; the dispatch lock/queue protocol remains the same.

When at least four unassigned `READY` orders from the same restaurant are nearby, dispatch expands its search radius by 10% for each additional order, up to 2x. It still offers to the nearest eligible rider within that surge-adjusted radius. Riders may batch a second unassigned `READY` order with an already assigned `READY` order using `POST /api/riders/{id}/orders/{orderId}/batch` and `{"second_order_id":"..."}`. The two orders must share a restaurant, have delivery points within 2 km, and fit the rider's capacity; the assignment and queue completion happen transactionally.

API requests are rate-limited per authenticated actor (or source IP for unauthenticated hooks). The default is 600 requests per minute per caller and route group; configure it with `API_REQUESTS_PER_MINUTE`.

## Tracking and support

`GET /api/orders/{id}/track` uses Server-Sent Events (`text/event-stream`). It sends an initial snapshot, then committed order-status and rider-location updates. Event data includes `order_id`, `status`, `rider_id`, `lat`, `lng`, and `eta_minutes` where available. ETA is a straight-line distance estimate at 25 km/h, not a traffic-aware promise.

Support uses explicit order-data tools (order lookup, rider-location lookup, delay classification). It only reports persisted order status and location; where data is absent, it says so rather than guessing. Delay categories are derived from the order state, such as `PAYMENT_PENDING`, `RESTAURANT_PREPARATION`, `WAITING_FOR_RIDER`, and `IN_TRANSIT`.

## Deploy on Render

The repository includes a Dockerfile that builds the Vite frontend and serves it from the Spring Boot app. The UI, API, OpenAPI docs, and SSE tracking then use one origin.

1. Create a Render Postgres database. Choose the same region for the database and web service.
2. Create a Render Web Service connected to this GitHub repository, select the `main` branch, and choose **Docker** as the runtime. Leave the root directory blank.
3. In the web service's environment settings, add:
   - `DB_URL`: `jdbc:postgresql://<internal-host>:5432/<database-name>` using the database's internal host and database name.
   - `DB_USERNAME`: the database username.
   - `DB_PASSWORD`: the database password.
   - `JWT_SECRET`: a newly generated random value of at least 32 bytes. Do not use the local development default.
   - `PAYMENT_WEBHOOK_SECRET`: `whsec_aiopen_r2_test` for the evaluation webhook.
   - `APP_EVAL_ACTORS_ENABLED`: `true` for the evaluation actor setup endpoint.
4. Set the health check path to `/actuator/health` and deploy.

The dispatch desk is at the service root URL, the API docs are at `/docs`, and health is at `/actuator/health`. Render's free web services can sleep after 15 minutes without traffic, and free Postgres databases expire after 30 days; use this setup for a short demo/evaluation rather than long-term production.

## Tests

```powershell
.\mvnw.cmd test
```

## Dispatch simulator

With the API running and `APP_EVAL_ACTORS_ENABLED=true`, run the standard-library-only simulator:

```powershell
python scripts\simulate.py
```

It creates 200 customers' paid orders, sets them READY, and then moves 100 riders with five-second location pings while accepting and delivering offers for two minutes. Override `TOMATO_API_URL` or pass `--base-url` when the API is not on localhost:8080. The script accepts `--orders`, `--riders`, `--duration-seconds`, `--lat`, and `--lng`. The rider capacity remains two concurrent orders; riders can accept more orders after completing deliveries. To exercise the evaluation load, run `python scripts\simulate.py --orders 300 --riders 100 --duration-seconds 120 --base-url http://localhost:8081`.

The local defaults are intended for development and evaluation. For production, use PostgreSQL via `DB_URL`, set secret values through the deployment secret manager, use schema migrations, and put SSE behind a shared pub/sub gateway when running multiple app replicas.

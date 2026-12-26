# Tomato Live Architecture

## Overview

Tomato Live is a Spring Boot application backed by a relational database, with a React and TypeScript dispatch desk served by the same application in the Docker deployment. The backend separates HTTP controllers, domain entities, repositories, services, security, and tracking into packages under `src/main/java/com/tomato/live`.

```text
Browser / API client
        |
        v
Spring Boot API ---- PostgreSQL (deployment) / H2 (local default)
        |                         ^
        |                         |
        +--> persisted dispatch queue --> scheduled dispatch worker
        |
        +--> committed tracking events --> SSE clients
        |
        +--> signed payment webhook
```

## Order and payment flow

1. An authenticated customer creates an order with an `Idempotency-Key`. The key is scoped to that customer, so retries return the existing order instead of creating duplicates.
2. New orders start in `PLACED` and remain unpaid. The payment webhook verifies an HMAC-SHA256 signature over the timestamp and raw request body, enforces a five-minute timestamp window, validates the amount, and stores event IDs for idempotent processing.
3. A valid payment changes the order to `ACCEPTED`. The restaurant may then mark it `READY`; only legal, role-authorized state transitions are accepted.
4. When an order becomes `READY`, the API records a dispatch job in the database. Dispatch is performed asynchronously by a scheduled worker, not in the status request.

## Dispatch and concurrency

Dispatch jobs are claimed under a database row lock. Before creating an offer, the worker:

- Confirms the order is still ready and unassigned.
- Finds online riders within the configured radius using an indexed coordinate/time bounding-box query, then sorts candidates by Haversine distance.
- Locks each candidate rider and checks assigned orders plus unexpired pending offers against rider capacity.
- Creates a rider offer that expires after 30 seconds and marks the job offered in the same transaction.

Accepting an offer locks the offer, dispatch job, rider, and order, then commits the assignment and job completion atomically. The job lock allows at most one active offer per order. Expired offers are rejected and the job is re-queued for another eligible rider. The rider lock and reservation count prevent parallel dispatch from exceeding capacity.

Under high nearby demand, the search radius can increase up to 2x. A rider may batch a second nearby ready order when both orders share a restaurant and fit the rider's capacity.

## Rider locations

Each location ping replaces the rider's latest latitude, longitude, and `last_seen_at` values; pings are not appended to a growing location-history table. Riders with no ping in the last 60 seconds are treated as offline. The current database-backed geographic filtering is suitable for the project scale; Redis GEO or PostGIS would be a next step for higher location-query volume.

## Live tracking and ETA

Customers subscribe to `GET /api/orders/{id}/track` using Server-Sent Events. The gateway sends an initial snapshot and broadcasts order-status and rider-location changes after their database transaction commits. ETA is estimated from straight-line distance at 25 km/h and is not traffic-aware.

SSE subscribers are held in application memory. A multi-replica deployment would need a shared event channel such as Redis pub/sub so updates reach subscribers connected to any replica.

## Support

Support uses explicit tools to look up the customer's persisted order, assigned rider location, and delay category. Answers are deterministic and based on stored data; missing rider data is reported rather than guessed. Delay classification is also exposed for operations. This implementation is tool-grounded but does not call an LLM.

## Security and API

JWT bearer tokens carry actor identity and role. Customer, restaurant, rider, and admin permissions are checked at the API/service boundary. Requests use validation and a consistent JSON error format. The payment webhook is authenticated by its signature; the evaluation actor-setup route is disabled unless `APP_EVAL_ACTORS_ENABLED=true`.

OpenAPI and Swagger UI are available at `/docs`. The frontend, API, docs, and SSE endpoint share one origin in the Docker deployment.

## Deployment and current limitations

The Dockerfile builds the frontend and Spring Boot application together. Local development defaults to in-memory H2; deployment should set PostgreSQL connection values and secrets through the hosting provider. The included Render free deployment can sleep while idle, and its free database is temporary. For production, use a durable database plan, schema migrations, shared SSE pub/sub, and load testing against production-like infrastructure.

The simulator verified 300 orders with 100 riders over a two-minute movement window locally. This is a targeted dispatch scenario, not a claim of a production benchmark at 50,000 orders per day.

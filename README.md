# SeatSure v1

[![CI](https://github.com/pranavahvarun/seatsure/actions/workflows/ci.yml/badge.svg)](https://github.com/pranavahvarun/seatsure/actions/workflows/ci.yml)

A high-concurrency seat booking service: thousands of users try to book the same seats at once, and SeatSure guarantees **no overselling**, **no double booking on retries**, and **automatic release of abandoned holds**.

**Stack:** Java 21 · Spring Boot 3 · PostgreSQL 16 · Redis · Kafka (Redpanda) · Flyway · Docker Compose · GitHub Actions · Terraform · AWS

**Live demo:** [Swagger UI](http://52.65.93.211:8080/swagger-ui.html) · `curl http://52.65.93.211:8080/events/1`
(AWS EC2, Sydney; the demo may be paused at times.)

Design: [`docs/SeatSure Design.pdf`](docs/SeatSure%20Design.pdf)

![SeatSure v1 architecture](docs/images/architecture.png)

## Run locally

Requirements: JDK 21, Docker Desktop.

```bash
docker compose up -d          # Postgres (5433), Redis (6379), Redpanda/Kafka (19092)
# booking API (port 8080):   run SeatSureApplication, or: mvn spring-boot:run
# notification worker (8081): run NotificationWorkerApplication in notification-worker/
```

- API docs (Swagger UI): http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health

## API

| Method | Path | Description |
|---|---|---|
| GET | `/events` | list events |
| GET | `/events/{id}` | one event (404 if missing) |
| GET | `/events/{id}/seats` | seat map with available / held / booked counts |
| POST | `/events/{id}/holds` | hold seats for 5 minutes (`X-User-Id` header, body `{"seatIds":[1,2]}`) → 201, or **409** if any seat is taken |
| GET | `/holds/{holdId}` | your hold (404 if it isn't yours) |
| DELETE | `/holds/{holdId}` | release your hold → 204 |
| POST | `/holds/{holdId}/confirm` | pay and book (`X-User-Id` + `Idempotency-Key` headers) → 201; a retry with the same key → **200 with the same booking** |
| GET | `/bookings/{bookingId}` | your booking |

Holds are **all-or-nothing**: one atomic `UPDATE … WHERE status = 'AVAILABLE'` grabs the seats, and if fewer rows change than requested the whole transaction rolls back. A scheduled job releases expired holds every 5 s using `FOR UPDATE SKIP LOCKED`, so several app instances can run it safely. All expiry decisions (setting the timer, the expiry job, confirm) use the **database clock**, so app servers with drifting clocks can never disagree about whether a hold is still valid. A test caught exactly this bug when the app's and the database's clocks drifted apart.

Confirming is **idempotent**: the `Idempotency-Key` header is stored with a `UNIQUE` constraint, the hold row is locked during checkout, and a retry returns the original booking instead of charging again. Payment is simulated (configurable latency and failure rate). The seat update, hold status, booking row and a `BookingConfirmed` **outbox** event are written in one transaction, ready to be published to Kafka.

**Redis** does two jobs, and the app keeps working if Redis goes down (it fails open):
- **Rate limiting:** a per-user token bucket (burst 10, refill 5/s) runs as an atomic Lua script, so the limit holds across every app instance. Over the limit → `429` with `Retry-After`.
- **Seat-map cache:** cache-aside with a 1 s TTL. A stale map can't cause an oversell, because holds always go through the atomic update in Postgres.

**Events (outbox → Kafka → worker):** the booking transaction writes a `BookingConfirmed` row to the `outbox` table. A relay polls it every 500 ms (`FOR UPDATE SKIP LOCKED`), publishes to the `booking-events` topic (key = bookingId, `acks=all`, idempotent producer), waits for the broker's ack, and only then marks the row as sent. If Kafka is down, events wait safely in Postgres and go out when it recovers; the `seatsure.outbox.pending` gauge shows the backlog.

The separate **notification-worker** service consumes the topic. Delivery is at-least-once, so the worker records each `eventId` in its own `processed_event` table (primary key) **in the same transaction** as the notification. A duplicate is detected and skipped. A message that keeps failing is retried, then moved to `booking-events-dlt` (dead-letter topic), so one bad message can't block the rest.

```
booking-api ──(same DB transaction)──► outbox table ──relay──► Kafka: booking-events ──► notification-worker
                                                                                          │ dedup by eventId
                                                                                          └► booking-events-dlt (poison messages)
```

## Deploy to AWS

![SeatSure v1 build and deployment](docs/images/deployment.png)

Infrastructure is defined in [`infra/`](infra) with Terraform: one EC2 instance (t3.small, Amazon Linux 2023,
encrypted gp3 disk, IMDSv2), a security group (API open, SSH only from one IP), an SSH key pair and an Elastic IP.
On first boot the instance installs Docker and starts [`deploy/compose.prod.yaml`](deploy/compose.prod.yaml),
which runs the images CI publishes to GitHub Container Registry. Postgres, Redis and Kafka are not exposed.

```bash
cd infra
echo 'my_ip_cidr = "<your-ip>/32"' > terraform.tfvars
terraform init && terraform apply     # prints api_url, swagger_url, ssh_command
terraform destroy                     # removes everything
```

Update the running server to the latest images: `ssh` in, then
`cd /opt/seatsure && sudo docker compose pull && sudo docker compose up -d`.

## Load test (k6)

Flash sale on a laptop (full stack in Docker Compose): for 60 s, 200 seat-map reads/s plus up to
200 concurrent buyers grabbing random seat pairs and paying ([`loadtest/flash-sale.js`](loadtest/flash-sale.js)).

| Metric | Result |
|---|---|
| Throughput | **72,765 requests in 60 s (~1,200 req/s)**, 0 errors |
| p95 latency | seat map **66 ms** · hold **318 ms** · confirm **154 ms** |
| Contention | 60,420 hold attempts lost with 409 (seat already taken) |
| Correctness | 214 bookings = 428 seats booked, **0 oversold, 0 booked seats without a booking**, money taken = value of booked seats (Rs. 124,600) |
| Cache | ~95% of seat-map reads served from Redis |

The remaining 72 seats are isolated single seats: every buyer wanted two neighbours, so those can't be sold as pairs.

Reproduce:

```bash
docker compose --profile app --profile monitoring up -d --build   # Grafana on http://localhost:3000
docker exec -i seatsure-postgres psql -U seatsure -d seatsure < loadtest/reset.sql
k6 run loadtest/flash-sale.js
docker exec -i seatsure-postgres psql -U seatsure -d seatsure < loadtest/verify.sql
```

## Locking strategy comparison

[`LockingStrategyComparisonIT`](src/test/java/com/seatsure/hold/LockingStrategyComparisonIT.java) runs the same
flash sale (2,000 buyers, 64 concurrent, seat pairs from 200 hot seats) against three ways of preventing double
booking. The JVM is warmed up first and the strategies run in all 6 orders; values are medians of 6 runs.

| Strategy | How it works | req/s | p50 | p99 |
|---|---|---|---|---|
| **Atomic UPDATE** (used) | `UPDATE ... WHERE status = 'AVAILABLE'`, check and write in one statement | 2,405 | 23.3 ms | 87.6 ms |
| Pessimistic | `SELECT ... FOR UPDATE` (rows locked in id order, no deadlocks), then update | 2,343 | 22.8 ms | 97.6 ms |
| Optimistic | read, then `UPDATE ... WHERE version = ?`; a version conflict becomes 409 | 2,462 | 22.3 ms | 88.3 ms |

All three were correct in all 18 runs (0 oversold, all-or-nothing). Throughput is within about 5%, because every
request is dominated by the same work (insert the hold, wait on the hot rows). Pessimistic has the worst tail
latency, since buyers queue behind row locks. SeatSure keeps the atomic UPDATE: one round trip, no entity loading,
no retry logic, and the rule "only change it if it's still available" is visible in a single SQL statement.

An earlier single-run version of this test showed the atomic strategy as slowest (784 req/s) only because it ran
first on a cold JVM; warming up and rotating the order removed that bias.

## Failure drills

Steady traffic of 10 bookings/s for 3 minutes; one component is stopped for ~60 s mid-run, then started again
([`drills/`](drills)). After each run, a consistency check compares bookings, booked seats, notifications and the outbox.

| Drill | What users saw | Data after recovery |
|---|---|---|
| Redis down | All 1,800 bookings succeeded; p95 rose to ~280 ms (200 ms Redis timeout, then fail-open) | 1,800 = 1,800 seats = 1,800 notified |
| Kafka down | All 1,800 succeeded, no slowdown (p95 82 ms); ~600 events waited in the outbox, drained in seconds | 1,800 notified, 0 duplicates |
| Worker down | All 1,801 succeeded, no slowdown; events waited in Kafka, worker resumed from its committed offset | 1,801 notified, 0 duplicates |
| Postgres down | Bookings fail while it's down (expected); the service recovers by itself | consistent, 0 duplicates |

The drills surfaced two real bugs, both fixed:

| Problem | Before | After |
|---|---|---|
| API hung while Postgres was down (HikariCP waited 30 s for a connection; all 200 Tomcat threads stuck) | 451 requests timed out at 10 s, p95 = 10 s | 609 clean `503 Service Unavailable` + `Retry-After`, p95 = 2 s, 0 timeouts |
| Worker sent valid events to the dead-letter topic when Postgres was briefly down while it had a backlog | 301 bookings, **298 notified, 3 lost** to the DLT | 301 bookings, **301 notified**, 0 new DLT messages |

Fixes: a 2 s connection timeout, a `503` handler for "database unreachable", and a worker error handler that retries
database outages every 2 s until Postgres is back, while still sending genuinely broken messages to the DLT.

![Kafka drill: outbox backlog and duplicate deliveries discarded](docs/images/drill-kafka-outage.png)

During the Kafka drill the worker also logged ~23 duplicate deliveries/s right after the restart (the relay re-sent
part of an in-flight batch, as at-least-once delivery allows); the `processed_event` check discarded them all.

## Proven by tests

Integration tests run against a **real PostgreSQL 16, Redis 7 and Redpanda (Kafka)** started in Docker by Testcontainers (`src/test`). Concurrency tests release all threads at the same instant through a starting gate:

| Scenario | Result |
|---|---|
| 200 users grab the **same seat** at the same instant | **1 winner, 199 conflicts, 0 oversold** |
| **1,000 requests** for random seats out of 500 (436 distinct seats wanted) | **436 holds, 436 seats held, 0 oversold** |
| 150 overlapping 2-seat holds | 13 complete holds, **0 partial** (all-or-nothing) |
| **50 parallel retries** of one checkout with the same `Idempotency-Key` | **1 booking, 1 outbox event, 49 replays** |
| 20 parallel confirms of one hold with different keys | 1 booking, 19 conflicts |
| Burst of 20 requests from one user | 10 allowed, 10 rejected with `429` |
| 1,000 seat-map reads | 2 Postgres queries, the rest from the Redis cache |
| Confirmed booking | published to Kafka by the outbox relay, row marked sent |
| Same Kafka event delivered 3× to the worker | **1 notification** |
| Malformed message on the topic | retried → dead-letter topic; later messages still processed |

Run them: `mvn test` (Docker must be running), or *Run All Tests* in your IDE.

## Progress

- [x] Seat map API, Flyway schema, seeded demo event (500 seats)
- [x] Seat holds: atomic conditional update, cancel, scheduled expiry
- [x] Idempotent booking confirmation with a transactional outbox
- [x] Testcontainers integration tests: 1,000 concurrent requests, 0 oversells; 50 parallel retries, 1 booking
- [x] Redis token-bucket rate limiter and seat-map cache
- [x] Outbox relay to Kafka (Redpanda), notification worker with dedup and a dead-letter topic
- [x] CI on GitHub Actions; images published to GHCR
- [x] Docker images and full-stack Docker Compose
- [x] Deployed to AWS EC2 with Terraform
- [x] Prometheus metrics and a Grafana dashboard
- [x] k6 flash-sale load test: ~1,200 req/s, 0 errors, 0 oversold
- [x] Locking strategy comparison (atomic UPDATE vs pessimistic vs optimistic)
- [x] Failure drills (Redis, Kafka, worker, Postgres) and the two bugs they exposed

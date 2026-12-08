# SeatSure

[![CI](https://github.com/pranavahvarun/seatsure/actions/workflows/ci.yml/badge.svg)](https://github.com/pranavahvarun/seatsure/actions/workflows/ci.yml)

A high-concurrency seat booking service: thousands of users try to book the same seats at once, and SeatSure guarantees **no overselling**, **no double booking on retries**, and **automatic release of abandoned holds**.

**Stack:** Java 21 · Spring Boot 3 · PostgreSQL 16 · Redis · Kafka (Redpanda) · Flyway · Docker Compose · GitHub Actions · Terraform · AWS

> Work in progress. Design: [`docs/SeatSure Design.pdf`](docs/SeatSure%20Design.pdf)

## Run locally

Requirements: JDK 21, Docker Desktop.

```bash
docker compose up -d          # Postgres (5433), Redis (6379), Redpanda/Kafka (19092)
# booking API (port 8080):   run SeatSureApplication, or: mvn spring-boot:run
# notification worker (8081): run NotificationWorkerApplication in notification-worker/
```

- API docs (Swagger UI): http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health

## API (so far)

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

- [x] Week 1 · Step 1: project skeleton, schema (Flyway), demo event with 500 seats, seat map API
- [x] Step 2: seat holds (atomic conditional update), release, expiry job
- [x] Step 3: confirm booking with idempotency key + outbox event
- [x] Step 4: Testcontainers integration tests: 1,000 concurrent requests, 0 oversells; 50 parallel retries, 1 booking
- [x] Week 2 · Step 5: Redis token-bucket rate limiter + seat-map cache
- [x] Week 2 · Step 6: outbox relay → Kafka (Redpanda) → notification worker (dedup + dead-letter topic)
- [ ] Week 3: GitHub Actions CI/CD, Terraform → AWS, metrics + Grafana
- [ ] Week 4: k6 load tests, locking strategy comparison, failure drills

# SeatSure

A high-concurrency seat booking service: thousands of users try to book the same seats at once, and SeatSure guarantees **no overselling**, **no double booking on retries**, and **automatic release of abandoned holds**.

**Stack:** Java 21 · Spring Boot 3 · PostgreSQL 16 · Redis · Kafka (Redpanda) · Flyway · Docker Compose · GitHub Actions · Terraform · AWS

> Work in progress. Design: [`docs/SeatSure Design.pdf`](docs/SeatSure%20Design.pdf)

## Run locally

Requirements: JDK 21, Docker Desktop.

```bash
docker compose up -d          # Postgres (port 5433) + Redis (6379)
# run SeatSureApplication from your IDE, or: ./mvnw spring-boot:run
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

Holds are **all-or-nothing**: one atomic `UPDATE … WHERE status = 'AVAILABLE'` grabs the seats, and if fewer rows change than requested the whole transaction rolls back. A scheduled job releases expired holds every 5 s using `FOR UPDATE SKIP LOCKED`, so several app instances can run it safely.

Confirming is **idempotent**: the `Idempotency-Key` header is stored with a `UNIQUE` constraint, the hold row is locked during checkout, and a retry returns the original booking instead of charging again. Payment is simulated (configurable latency and failure rate). The seat update, hold status, booking row and a `BookingConfirmed` **outbox** event are written in one transaction, ready to be published to Kafka.

## Progress

- [x] Week 1 · Step 1: project skeleton, schema (Flyway), demo event with 500 seats, seat map API
- [x] Step 2: seat holds (atomic conditional update), release, expiry job
- [x] Step 3: confirm booking with idempotency key + outbox event
- [ ] Step 4: concurrency test: 1,000 parallel holds, 0 oversells
- [ ] Week 2: Redis rate limit + cache, outbox → Kafka → notification worker
- [ ] Week 3: GitHub Actions CI/CD, Terraform → AWS, metrics + Grafana
- [ ] Week 4: k6 load tests, locking strategy comparison, failure drills

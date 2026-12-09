# Failure drills

Each drill: steady traffic of 10 bookings/s for 3 minutes, one component stopped at ~0:30 and
started again at ~1:30, then a consistency check.

```bash
docker compose --profile app --profile monitoring up -d --build      # Grafana: http://localhost:3000
docker exec -i seatsure-postgres psql -U seatsure -d seatsure < drills/setup.sql
k6 run drills/drill.js                      # window 1
docker stop <container>   # at ~0:30          window 2
docker start <container>  # at ~1:30
# ~15 s after k6 ends:
docker exec -i seatsure-postgres psql -U seatsure -d seatsure < drills/verify.sql
```

| Drill | Container | Expected |
|---|---|---|
| Redis down | `seatsure-redis` | bookings continue (rate limiter fails open, cache bypassed), slightly slower |
| Kafka down | `seatsure-redpanda` | bookings continue; outbox pending grows, drains after restart; nothing lost |
| Worker down | `seatsure-notification-worker` | bookings continue; consumer lag grows, catches up; no duplicate emails |
| Postgres down | `seatsure-postgres` | bookings fail while it is down; service recovers by itself |

**Drill 4b** (Postgres down while the worker has a backlog):

```bash
docker exec -i seatsure-postgres psql -U seatsure -d seatsure < drills/setup.sql
docker pause seatsure-notification-worker
k6 run -e DURATION=30s drills/drill.js           # ~300 events queue up in Kafka
docker stop seatsure-postgres
docker unpause seatsure-notification-worker      # worker meets its backlog with the database down
# wait 3 minutes
docker start seatsure-postgres
# wait 1 minute, then verify.sql and:
docker exec seatsure-redpanda rpk topic describe booking-events-dlt -p
```
Expected: notified_bookings = bookings and no new messages in the dead-letter topic.

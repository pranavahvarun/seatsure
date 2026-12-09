// Flash-sale load test for SeatSure.
//   browse: 200 seat-map reads per second for 60 s (mostly served by the Redis cache)
//   buy:    up to 200 users at once grab random seat pairs and pay; most lose with 409
// Run:  k6 run loadtest/flash-sale.js        (BASE_URL defaults to http://localhost:8080)
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const SEATS = 500;

const bookingsConfirmed = new Counter('bookings_confirmed');
const holdConflicts = new Counter('hold_conflicts');

// 409 (seat already taken) is a correct answer in a flash sale, not an error.
http.setResponseCallback(http.expectedStatuses(200, 201, 409));

export const options = {
  scenarios: {
    browse: {
      executor: 'constant-arrival-rate', exec: 'browse',
      rate: 200, timeUnit: '1s', duration: '60s',
      preAllocatedVUs: 50, maxVUs: 200,
    },
    buy: {
      executor: 'ramping-vus', exec: 'buy',
      startVUs: 0,
      stages: [
        { duration: '15s', target: 100 },
        { duration: '30s', target: 200 },
        { duration: '15s', target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],                       // under 1% real errors
    'http_req_duration{name:seatmap}': ['p(95)<200'],
    'http_req_duration{name:hold}': ['p(95)<500'],
    'http_req_duration{name:confirm}': ['p(95)<800'],
  },
};

export function browse() {
  const r = http.get(`${BASE}/events/1/seats`, { tags: { name: 'seatmap' } });
  check(r, { 'seat map 200': (x) => x.status === 200 });
}

export function buy() {
  const user = `u${__VU}-${__ITER}`;                     // unique user, so the per-user rate limit doesn't kick in
  const first = 1 + Math.floor(Math.random() * SEATS);
  const seats = [first, (first % SEATS) + 1];             // two neighbouring seats

  const hold = http.post(`${BASE}/events/1/holds`, JSON.stringify({ seatIds: seats }), {
    headers: { 'Content-Type': 'application/json', 'X-User-Id': user },
    tags: { name: 'hold' },
  });
  check(hold, { 'hold 201 or 409': (x) => x.status === 201 || x.status === 409 });
  if (hold.status === 409) { holdConflicts.add(1); return; }
  if (hold.status !== 201) return;

  const holdId = hold.json('holdId');
  const confirm = http.post(`${BASE}/holds/${holdId}/confirm`, null, {
    headers: { 'X-User-Id': user, 'Idempotency-Key': `k-${holdId}` },
    tags: { name: 'confirm' },
  });
  check(confirm, { 'confirm 201': (x) => x.status === 201 });
  if (confirm.status === 201) bookingsConfirmed.add(1);
}

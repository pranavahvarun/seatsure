// Steady traffic for failure drills: 10 bookings/second (hold + confirm), each on a fresh seat.
// While it runs, stop and restart one component (see drills/README.md) and watch what users get.
// Run:  k6 run drills/drill.js
import http from 'k6/http';
import exec from 'k6/execution';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';

const booked = new Counter('booked');                   // confirm returned 201
const rejected = new Counter('rejected_4xx');           // the API said no (409/410/429...)
const serverErrors = new Counter('failed_5xx');         // the API broke
const networkErrors = new Counter('failed_no_response'); // timeout / connection refused

http.setResponseCallback(http.expectedStatuses({ min: 200, max: 499 }));

export const options = {
  scenarios: {
    steady: {
      executor: 'constant-arrival-rate',
      rate: 10, timeUnit: '1s', duration: __ENV.DURATION || '3m',
      preAllocatedVUs: 20, maxVUs: 300,
    },
  },
  summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  const ev = http.get(`${BASE}/events`).json().find((e) => e.name === 'Drill Night');
  if (!ev) throw new Error('Drill Night not found: run drills/setup.sql first');
  const map = http.get(`${BASE}/events/${ev.id}/seats`).json();
  return { eventId: ev.id, seats: map.seats.filter((s) => s.status === 'AVAILABLE').map((s) => s.id) };
}

function outcome(res) {
  if (res.status === 0) { networkErrors.add(1); return false; }
  if (res.status >= 500) { serverErrors.add(1); return false; }
  if (res.status >= 400) { rejected.add(1); return false; }
  return true;
}

export default function (data) {
  const i = exec.scenario.iterationInTest;
  if (i >= data.seats.length) return;
  const user = `drill-${i}`;

  const hold = http.post(`${BASE}/events/${data.eventId}/holds`, JSON.stringify({ seatIds: [data.seats[i]] }), {
    headers: { 'Content-Type': 'application/json', 'X-User-Id': user },
    timeout: '10s', tags: { name: 'hold' },
  });
  if (!outcome(hold)) return;

  const confirm = http.post(`${BASE}/holds/${hold.json('holdId')}/confirm`, null, {
    headers: { 'X-User-Id': user, 'Idempotency-Key': `drill-${hold.json('holdId')}` },
    timeout: '10s', tags: { name: 'confirm' },
  });
  if (outcome(confirm)) booked.add(1);
}

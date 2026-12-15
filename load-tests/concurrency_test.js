/**
 * StagePass flash-sale concurrency stress test (k6).
 *
 * 200 virtual users start at the same moment and fight over the SAME 10 seats. Each VU targets one of the
 * 10 seats (20 buyers per seat), tries to hold it via Redis SET NX, and if it wins, confirms the booking with an
 * Idempotency-Key and then replays that request to prove idempotency.
 *
 * Pass criteria (thresholds):
 *   - at most 10 bookings succeed overall
 *   - every individual seat is booked at most once
 *   - the backend integrity audit reports 0 double-booked seats
 *
 * Run:  k6 run load-tests/concurrency_test.js
 *       k6 run -e BASE_URL=http://localhost:8080 -e VUS=200 load-tests/concurrency_test.js
 *       docker run --rm -i --network host grafana/k6 run - < load-tests/concurrency_test.js
 */
import http from "k6/http";
import { check, fail } from "k6";
import { Counter, Trend } from "k6/metrics";
import exec from "k6/execution";

const BASE_URL = (__ENV.BASE_URL || "http://localhost:8080").replace(/\/+$/, "");
const VUS = parseInt(__ENV.VUS || "200", 10);
const SEAT_COUNT = parseInt(__ENV.SEATS || "10", 10);
const EVENT_ID = __ENV.EVENT_ID || "";

const holdSucceeded = new Counter("hold_succeeded");
const holdConflicts = new Counter("hold_conflicts");
const holdRateLimited = new Counter("hold_rate_limited");
const bookingsSucceeded = new Counter("bookings_succeeded");
const bookingConflicts = new Counter("booking_conflicts");
const seatBookings = new Counter("seat_bookings");
const idempotentReplays = new Counter("idempotent_replays_ok");
const doubleBookings = new Counter("double_bookings");
const unexpectedResponses = new Counter("unexpected_responses");
const holdLatency = new Trend("hold_latency", true);
const confirmLatency = new Trend("confirm_latency", true);

const perSeatThresholds = {};
for (let i = 0; i < SEAT_COUNT; i++) {
  perSeatThresholds[`seat_bookings{seat:${i}}`] = ["count<=1"];
}

export const options = {
  scenarios: {
    flash_sale: {
      executor: "per-vu-iterations",
      vus: VUS,
      iterations: 1,
      maxDuration: "2m",
    },
  },
  thresholds: {
    bookings_succeeded: [`count<=${SEAT_COUNT}`],
    double_bookings: ["count==0"],
    unexpected_responses: ["count==0"],
    checks: ["rate==1.0"],
    ...perSeatThresholds,
  },
  setupTimeout: "30s",
  teardownTimeout: "30s",
  summaryTrendStats: ["avg", "p(50)", "p(95)", "p(99)", "max"],
};

const JSON_HEADERS = { "Content-Type": "application/json" };

function uuidv4() {
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === "x" ? r : (r & 0x3) | 0x8).toString(16);
  });
}

function signUpLoadTester() {
  // Checkout needs a signed-in account, so the test registers one throwaway buyer and every VU uses its token.
  const res = http.post(
    `${BASE_URL}/api/auth/signup`,
    JSON.stringify({ fullName: "k6 Load Tester", email: `k6-${Date.now()}-${uuidv4().slice(0, 8)}@loadtest.stagepass.dev`, password: "LoadTest123" }),
    { headers: JSON_HEADERS },
  );
  if (res.status !== 201) fail(`Cannot sign up a load-test user: HTTP ${res.status} ${res.body}`);
  return res.json("token");
}

export function setup() {
  const token = signUpLoadTester();
  const eventsRes = http.get(`${BASE_URL}/api/events`);
  if (eventsRes.status !== 200) fail(`Cannot list events at ${BASE_URL}: HTTP ${eventsRes.status}`);
  const events = eventsRes.json();

  const candidates = EVENT_ID ? events.filter((e) => e.id === EVENT_ID) : events;
  for (const event of candidates) {
    const mapRes = http.get(`${BASE_URL}/api/events/${event.id}/seats`);
    if (mapRes.status !== 200) continue;
    const free = mapRes.json().seats.filter((s) => s.status === "AVAILABLE");
    if (free.length >= SEAT_COUNT) {
      const seats = free.slice(0, SEAT_COUNT);
      console.log(
        `Target: "${event.title}" (${event.id}) — seats ${seats.map((s) => s.rowLabel + s.seatNumber).join(", ")}; ` +
          `${VUS} VUs, ~${Math.ceil(VUS / SEAT_COUNT)} buyers per seat`,
      );
      return { token, eventId: event.id, seatIds: seats.map((s) => s.id), seatLabels: seats.map((s) => s.rowLabel + s.seatNumber) };
    }
  }
  fail(`No event with ${SEAT_COUNT} AVAILABLE seats. Reset data: docker compose down -v && docker compose up --build`);
}

export default function (data) {
  const vu = exec.vu.idInTest;
  const seatIndex = (vu - 1) % data.seatIds.length;
  const seatId = data.seatIds[seatIndex];
  const sessionId = uuidv4();
  const tags = { seat: String(seatIndex) };

  // 1) Try to hold the contested seat (Redis SET NX EX 300).
  const holdRes = http.post(
    `${BASE_URL}/api/events/${data.eventId}/seats/hold`,
    JSON.stringify({ seatIds: [seatId], sessionId }),
    { headers: { ...JSON_HEADERS, "X-Session-Id": sessionId }, tags: { name: "hold" } },
  );
  holdLatency.add(holdRes.timings.duration);
  check(holdRes, { "hold → 200, 409 or 429": (r) => [200, 409, 429].includes(r.status) });

  if (holdRes.status === 409) {
    holdConflicts.add(1, tags);
    return;
  }
  if (holdRes.status === 429) {
    holdRateLimited.add(1, tags);
    return;
  }
  if (holdRes.status !== 200) {
    unexpectedResponses.add(1, { step: "hold", status: String(holdRes.status) });
    return;
  }
  holdSucceeded.add(1, tags);

  // 2) Confirm the booking with an Idempotency-Key.
  const idempotencyKey = uuidv4();
  const body = JSON.stringify({ eventId: data.eventId, seatIds: [seatId], sessionId });
  const params = {
    headers: { ...JSON_HEADERS, "Idempotency-Key": idempotencyKey, Authorization: `Bearer ${data.token}` },
    tags: { name: "confirm" },
  };
  const confirmRes = http.post(`${BASE_URL}/api/bookings/confirm`, body, params);
  confirmLatency.add(confirmRes.timings.duration);
  check(confirmRes, { "confirm → 201 or 409": (r) => r.status === 201 || r.status === 409 });

  if (confirmRes.status === 409) {
    bookingConflicts.add(1, tags);
    return;
  }
  if (confirmRes.status !== 201) {
    unexpectedResponses.add(1, { step: "confirm", status: String(confirmRes.status) });
    return;
  }
  bookingsSucceeded.add(1, tags);
  seatBookings.add(1, tags);
  const reference = confirmRes.json("bookingReference");

  // 3) Retry the exact same request: must replay (200) the same booking, never create a second one.
  const replayRes = http.post(`${BASE_URL}/api/bookings/confirm`, body, { ...params, tags: { name: "confirm_replay" } });
  const replayOk = check(replayRes, {
    "replay → 200 OK": (r) => r.status === 200,
    "replay → same booking reference": (r) => r.status === 200 && r.json("bookingReference") === reference,
  });
  if (replayOk) idempotentReplays.add(1, tags);
}

export function teardown(data) {
  const auditRes = http.get(`${BASE_URL}/api/events/${data.eventId}/integrity`);
  const audit = auditRes.json();
  const mapRes = http.get(`${BASE_URL}/api/events/${data.eventId}/seats`);
  const targetIds = new Set(data.seatIds);
  const bookedTargets = mapRes.json().seats.filter((s) => targetIds.has(s.id) && s.status === "BOOKED").length;

  doubleBookings.add(audit.doubleBookedSeatIds ? audit.doubleBookedSeatIds.length : 0);
  check(audit, {
    "audit: no seat in two bookings": (a) => a.doubleBookedSeatIds && a.doubleBookedSeatIds.length === 0,
    "audit: every BOOKED seat has exactly one booking": (a) => a.consistent === true,
  });
  check(bookedTargets, { [`at most ${data.seatIds.length} contested seats booked`]: (n) => n <= data.seatIds.length });

  console.log(
    `Integrity audit → bookings=${audit.confirmedBookings}, seatsBooked=${audit.seatsMarkedBooked}, ` +
      `doubleBooked=${audit.doubleBookedSeatIds.length}, consistent=${audit.consistent}; ` +
      `contested seats booked=${bookedTargets}/${data.seatIds.length}`,
  );
}

export function handleSummary(summary) {
  const m = summary.metrics;
  const count = (name) => (m[name] && m[name].values ? m[name].values.count || 0 : 0);
  const p95 = (name) => (m[name] && m[name].values ? Math.round(m[name].values["p(95)"]) : 0);
  const passed = Object.values(m).every((metric) => !metric.thresholds || Object.values(metric.thresholds).every((t) => t.ok));
  const lines = [
    "",
    "════════════════ StagePass concurrency report ════════════════",
    `  Virtual users                 : ${VUS} fighting over ${SEAT_COUNT} seats`,
    `  Holds won (SET NX)            : ${count("hold_succeeded")}`,
    `  Holds rejected 409 (locked)   : ${count("hold_conflicts")}`,
    `  Holds rejected 429 (limiter)  : ${count("hold_rate_limited")}`,
    `  Bookings confirmed (201)      : ${count("bookings_succeeded")}  (must be ≤ ${SEAT_COUNT})`,
    `  Booking conflicts (409)       : ${count("booking_conflicts")}`,
    `  Idempotent replays verified   : ${count("idempotent_replays_ok")}`,
    `  Double bookings detected      : ${count("double_bookings")}  (must be 0)`,
    `  p95 hold / confirm latency    : ${p95("hold_latency")} ms / ${p95("confirm_latency")} ms`,
    `  RESULT                        : ${passed ? "PASS ✅  zero double-bookings" : "FAIL ❌"}`,
    "══════════════════════════════════════════════════════════════",
    "",
  ];
  return { stdout: lines.join("\n") };
}

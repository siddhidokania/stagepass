# 🎟️ StagePass — High-Concurrency Ticket Booking Engine

StagePass is a flash-sale ticketing engine designed so that **no seat is ever sold twice**, even when hundreds of
buyers click the same seat in the same millisecond. It uses three layers of defence:

1. **Redis `SET NX EX` seat holds.** A distributed, self-expiring 5-minute lock per seat.
2. **PostgreSQL optimistic locking (`@Version`).** The final ACID write can never overwrite a sold seat.
3. **Idempotency keys.** Payment retries and double-clicks replay the same ticket instead of booking again.

Every hold, release, expiry and sale is pushed live to every open browser over WebSockets (STOMP), with automatic
2-second polling when a socket can't connect.

```
stagepass/
├── backend/            Java 21 · Spring Boot 3.3 · JPA · Redis · WebSocket · Flyway · springdoc
├── frontend/           Next.js 14 (App Router) · TypeScript · Tailwind · Framer Motion · Lucide · qrcode.react
├── load-tests/         k6 flash-sale stress test (200 VUs × the same 10 seats)
└── docker-compose.yml  PostgreSQL 16 · Redis 7 · backend · frontend (with healthchecks)
```

---

## System architecture

```
                         ┌───────────────────────────────────────────────┐
   Browser tab A ──┐     │             Next.js 14 frontend  :3000         │
   Browser tab B ──┼────▶│  /  · /events/[id] · /bookings/[reference]     │
   k6 (200 VUs) ───┘     └───────────────┬───────────────────┬───────────┘
                                 REST (fetch)          STOMP over WebSocket
                     Idempotency-Key, X-Session-Id     /topic/events/{id}/seats
                                         │                   ▲  (2s polling fallback)
                                         ▼                   │
        ┌────────────────────────────────────────────────────┴──────────────────────┐
        │                      Spring Boot 3.3 backend  :8080                       │
        │                                                                           │
        │  HoldRateLimitInterceptor ── INCR+EXPIRE rate_limit:hold:{ip|session} ──┐ │
        │            │ (429 after 20/min)                                         │ │
        │            ▼                                                            │ │
        │  SeatHoldController ─▶ SeatHoldService ─▶ SeatLockService ──SET NX EX───┤ │
        │                                │              (sorted, all-or-nothing)  │ │
        │  BookingController ─▶ BookingService                                    │ │
        │     1. idempotency:{key} cache / bookings.idempotency_key ──────────────┤ │
        │     2. verify seat_lock owners == sessionId (MGET) ─────────────────────┤ │
        │     3. BookingTransactionService  @Transactional ──────────────┐        │ │
        │        UPDATE seats ... WHERE id=? AND version=?               │        │ │
        │        INSERT bookings                                         │        │ │
        │     4. DEL locks · SET idempotency:{key} EX 86400 · broadcast  │        │ │
        │                                                                │        │ │
        │  HoldExpiryListener ◀── __keyevent@*__:expired (Redis Ex) ─────┼────────┤ │
        │  SeatBroadcastService ─▶ SimpMessagingTemplate (/topic/...)    │        │ │
        └────────────────────────────────────────────────────────────────┼────────┼─┘
                                                                         ▼        ▼
                                                          ┌──────────────────┐ ┌──────────────────────┐
                                                          │  PostgreSQL 16   │ │       Redis 7        │
                                                          │ events           │ │ seat_lock:{e}:{s}    │
                                                          │ seats (@Version) │ │   = sessionId, TTL 5m│
                                                          │ bookings         │ │ idempotency:{key} 24h│
                                                          │  (unique idem key│ │ idempotency_lock:{k} │
                                                          │   + reference)   │ │ rate_limit:hold:*    │
                                                          └──────────────────┘ └──────────────────────┘
```

**Durable vs. transient state.** PostgreSQL stores only `AVAILABLE` / `BOOKED`. The temporary `HELD` state lives
exclusively in Redis as TTL keys, so an abandoned cart simply evaporates after 300 seconds. There are no cleanup
jobs and no stale rows. The API merges both sources into the live seat status `AVAILABLE | HELD | BOOKED`.

---

## How double-booking is prevented

### 1. Redis `SETNX` seat locks (the hold)

`POST /api/events/{eventId}/seats/hold`

```
for seat in sorted(seatIds):                     # canonical order, see below
    SET seat_lock:{eventId}:{seatId} {sessionId} NX EX 300
    if it fails:
        owner = GET seat_lock:{eventId}:{seatId}
        owner == sessionId → refresh TTL (already mine)
        otherwise          → compare-and-delete every lock acquired in THIS request, return 409
```

* **Atomic:** `SET … NX` is a single Redis command, so across any number of backend replicas exactly one session
  can own a seat at a time.
* **All-or-nothing:** a batch either holds every seat or none. Rollback uses a Lua *compare-and-delete*
  (`if GET == sessionId then DEL`), so a request can never delete a lock someone else owns.
* **Live-lock free:** seats are locked in sorted UUID order. Without this, two buyers asking for `{A1, A2}` and
  `{A2, A1}` could each grab one seat, collide, and both roll back. With a global order the first contended seat
  acts as a gate, so exactly one buyer wins. An integration test covers this case.
* **Self-healing:** the 5-minute `EX` TTL means crashed clients never strand inventory. With Redis
  `notify-keyspace-events Ex`, the backend hears each expiry and broadcasts `AVAILABLE` instantly.
* Seats are validated as `AVAILABLE` in PostgreSQL before locking, and re-checked after locking to close the
  window where a booking commits between those two steps.

### 2. PostgreSQL optimistic locking (the sale)

`POST /api/bookings/confirm` runs `BookingTransactionService.bookSeats` in one `@Transactional` unit:

```sql
UPDATE seats SET status = 'BOOKED', version = version + 1 WHERE id = ? AND version = ?;  -- per seat
INSERT INTO bookings (...);
```

If any other transaction touched one of those rows first, the update count is `0`. Hibernate then raises an
`OptimisticLockException`, the **whole** transaction (all seats and the booking row) rolls back, and the client gets
`409 Conflict`. The Redis lock is the fast path that keeps 99% of contenders away from the database. `@Version` is
the last line of defence that guarantees correctness even if Redis were flushed mid-sale.

### 3. Idempotency keys (the payment)

Every confirm call must carry `Idempotency-Key: <uuid>` (missing → `400`):

| Situation | Result |
|---|---|
| Key already succeeded (Redis `idempotency:{key}` or `bookings.idempotency_key`) | `200 OK` with the **original** ticket, header `Idempotent-Replayed: true` |
| Same key, still in flight (double-click) | `409`. A short `idempotency_lock:{key}` (`SET NX EX 30`) serialises it |
| Same key, different seats/event | `422 Unprocessable Entity` |
| New key, holds valid | `201 Created`, then locks deleted, response cached 24h, `BOOKED` broadcast |
| New key, hold expired or owned by someone else | `409` "Seat hold expired. Please reselect seats." |

The `UNIQUE` constraint on `bookings.idempotency_key` is the durable guarantee. The Redis cache is only the fast path.

### 4. Anti-scalper rate limiting

`HoldRateLimitInterceptor` runs a Lua `INCR` + `EXPIRE 60` fixed window on `rate_limit:hold:ip:{ip}` and
`rate_limit:hold:session:{X-Session-Id}`. Past **20 hold requests per minute**, the API returns `429 Too Many
Requests` with `Retry-After`. It fails open if Redis hiccups, because the locks still protect correctness.

---

## Run it locally

**Prerequisites:** Docker Desktop (or Docker Engine + Compose v2). Ports `3000`, `8080`, `5432` and `6379` must be free.

```bash
cd stagepass
docker-compose up --build          # or: docker compose up --build
```

Compose starts PostgreSQL and Redis, waits until both report `service_healthy`, starts the backend (Flyway creates
the schema and the seeder inserts 3 events × 60 seats), waits for the backend health check, then starts the frontend.
The first build downloads Maven and npm dependencies and takes a few minutes.

| URL | What |
|---|---|
| http://localhost:3000 | StagePass web app |
| http://localhost:8080/swagger-ui.html | Swagger UI / OpenAPI |
| http://localhost:8080/actuator/health | Backend health |

Useful commands:

```bash
docker compose ps                         # all four services should be "healthy"
docker compose logs -f backend            # watch holds/bookings
docker compose down                       # stop
docker compose down -v                    # stop AND wipe the database (re-seeds on next start)
```

### Test multi-tab live seat locking

1. Open http://localhost:3000 and click **Open 2 demo tabs** (or open the same event in two tabs or two browsers
   yourself). Each tab is a separate buyer: the session id lives in `sessionStorage` and shows in the header chip.
2. Put the tabs side by side. Both should show **Live · WebSocket**.
3. In **tab A** click seat `C5`. It glows emerald/indigo, and the sticky checkout bar appears with a `04:59`
   countdown synced to the backend's `expiresAt`.
4. In **tab B**, `C5` turns into a **pulsing amber lock** within a few hundred milliseconds and can't be clicked.
5. Click `C5` again in tab A to release it. Tab B sees it free up instantly.
6. Hold a few seats in tab A → **Proceed to Checkout** → enter a name and email → **Pay & Confirm**. Tab A opens the
   QR e-ticket at `/bookings/SP-XXXXXX` (print it or save it as PDF, or download the QR). Tab B shows the seats as
   **sold (X)**.
7. Optional: hold a seat and wait 5 minutes. The hold expires in Redis and every tab sees the seat become available.
8. Optional: block WebSockets (e.g. DevTools → Network → offline the WS, or a restrictive proxy). The badge switches to
   **Polling every 2s** and updates keep arriving.

You can also drive it from the terminal:

```bash
EVENT=$(curl -s localhost:8080/api/events | jq -r '.[0].id')
SEAT=$(curl -s localhost:8080/api/events/$EVENT/seats | jq -r '[.seats[]|select(.status=="AVAILABLE")][0].id')

# Buyer 1 holds the seat → 200
curl -s -X POST localhost:8080/api/events/$EVENT/seats/hold -H 'Content-Type: application/json' \
  -d "{\"seatIds\":[\"$SEAT\"],\"sessionId\":\"buyer-1\"}" | jq
# Buyer 2 tries the same seat → 409
curl -s -X POST localhost:8080/api/events/$EVENT/seats/hold -H 'Content-Type: application/json' \
  -d "{\"seatIds\":[\"$SEAT\"],\"sessionId\":\"buyer-2\"}" | jq .message
# Checkout needs an account: sign up (or POST /api/auth/login) to get a JWT
TOKEN=$(curl -s -X POST localhost:8080/api/auth/signup -H 'Content-Type: application/json' \
  -d '{"fullName":"Asha Rao","email":"asha@example.com","password":"secret123"}' | jq -r .token)
# Buyer 1 confirms → 201; run it again with the same key → 200 with the same booking reference
KEY=$(uuidgen)
curl -s -X POST localhost:8080/api/bookings/confirm -H 'Content-Type: application/json' -H "Idempotency-Key: $KEY" \
  -H "Authorization: Bearer $TOKEN" \
  -d "{\"eventId\":\"$EVENT\",\"seatIds\":[\"$SEAT\"],\"sessionId\":\"buyer-1\"}" | jq .bookingReference
# Your bookings, newest first
curl -s localhost:8080/api/bookings/me -H "Authorization: Bearer $TOKEN" | jq '.[].bookingReference'
```

---

## Accounts, My bookings and cancellation

* **Sign up / sign in** (`/signup`, `/login`). Passwords are stored as BCrypt hashes. The API returns a signed
  HS256 JWT (24 h) that the browser keeps in `localStorage` and sends as `Authorization: Bearer …`. Five wrong
  passwords for one email lock sign-in for that email for 15 minutes (Redis counter).
* **Browsing and holding seats stay public.** Checkout needs a signed-in account: if you are signed out, the checkout
  dialog shows a sign-in form while your seats stay held. The ticket holder is always the signed-in account.
* **My bookings** (`/my-bookings`) lists your tickets in Upcoming, Past and Cancelled tabs. Tickets are private: another
  account asking for your booking reference gets `404`.
* **Cancellation** is allowed until 2 hours before the show. It locks the booking row (`SELECT … FOR UPDATE`) so ten
  simultaneous cancel clicks cancel it once, returns the seats to `AVAILABLE` through the same `@Version` check used
  for booking, then broadcasts `AVAILABLE` so every open seat map updates live.
* **Profile** (`/profile`) edits your name and phone number and changes your password.

## Discover, save and save money

Three features inspired by going-out apps such as District. [docs/DISCOVERY-COUPONS-WISHLIST.md](docs/DISCOVERY-COUPONS-WISHLIST.md)
explains how each one works, file by file.

* **City, categories, search and filters.** The home page filters by city, category (Music, Comedy, Theatre, Sports,
  Workshops), free-text search, date (Today, This weekend, Next 7 days…) and price, and sorts by date, price or
  popularity. Filters live in the URL (`/?city=Mumbai&category=comedy`), so a filtered page can be shared, and the
  last city you picked is remembered. The backend builds one SQL query from whichever filters are set
  (Spring Data JPA `Specification`).
* **Offers and coupon codes.** Checkout lists current offers and takes a code. `FIRST50`, `STAGE200`, `VIP10` and
  `EARLYBIRD` (only 100 uses) are seeded. A code is checked for expiry, minimum order, first-booking-only and one use
  per account. Limited codes are used up with a single atomic `UPDATE … WHERE used_count < usage_limit`, so a
  1-in-100 code can never be used 101 times, even with everyone pressing Pay at once. Cancelling gives the use back.
* **Wishlist ("Interested").** A heart on every event saves it to `/saved`, and cards show how many people are
  interested. Saving is idempotent (`PUT` / `DELETE`), so double taps and retries are harmless.

## Emails

StagePass sends three emails to the address the user signed up with:

| When | Email |
|---|---|
| Account created (first sign-in) | Welcome email with links to events and My bookings |
| Booking confirmed | E-ticket: booking reference, seats, total, a scannable **QR code** (same payload as the web ticket) and an **.ics calendar invite** with a 2-hour reminder |
| Booking cancelled | Notice that the ticket is void, listing the released seats, with a "Book again" link |

Emails are rendered with Thymeleaf (`backend/src/main/resources/templates/mail`) and sent on a background virtual
thread **after** the booking commits, retried up to 3 times. A mail outage is logged and never fails a checkout or
slows down seat locking.

**Out of the box** every email goes to **Mailpit**, a local test inbox started by docker compose: open
**http://localhost:8025** to read them. Nothing leaves your machine.

**To deliver to real inboxes** (for example through Gmail), copy `.env.example` to `.env`, fill in your SMTP details
(Gmail needs a 16-letter App Password, not your normal password) and run `docker compose up -d`. `.env` is
git-ignored.

---

## Run the k6 concurrency stress test

`load-tests/concurrency_test.js` launches **200 virtual users at once, all fighting over the same 10 seats**
(about 20 buyers per seat). Each VU holds one contested seat, and the winner confirms with an `Idempotency-Key`
and then replays that request. Thresholds fail the run unless:

* at most 10 bookings succeed, and every seat is booked at most once (`seat_bookings{seat:N} count<=1`)
* the backend audit `GET /api/events/{id}/integrity` reports **0 double-booked seats** and full consistency
* every idempotent replay returns `200` with the same booking reference

With the stack running:

```bash
# Option A: k6 installed locally (brew install k6 / choco install k6 / https://k6.io/docs/get-started/installation/)
k6 run load-tests/concurrency_test.js

# Option B: k6 in Docker (Linux)
docker run --rm -i --network host grafana/k6 run - < load-tests/concurrency_test.js

# Option B on macOS / Windows (Docker Desktop)
docker run --rm -i -e BASE_URL=http://host.docker.internal:8080 grafana/k6 run - < load-tests/concurrency_test.js
```

All 200 VUs come from one IP, so with the default anti-scalper limit (20 holds/min per IP) about 180 of them are
turned away with `429` before they reach the lock layer. That alone is a useful demonstration. To make **all 200**
contend on the Redis locks, temporarily raise the limit:

```bash
HOLD_RATE_LIMIT_PER_MINUTE=100000 docker compose up -d backend    # restart backend with a high limit
k6 run load-tests/concurrency_test.js
docker compose up -d backend                                      # back to 20/min
```

Sample output (high limit):

```
════════════════ StagePass concurrency report ════════════════
  Virtual users                 : 200 fighting over 10 seats
  Holds won (SET NX)            : 10
  Holds rejected 409 (locked)   : 190
  Holds rejected 429 (limiter)  : 0
  Bookings confirmed (201)      : 10  (must be ≤ 10)
  Booking conflicts (409)       : 0
  Idempotent replays verified   : 10
  Double bookings detected      : 0  (must be 0)
  RESULT                        : PASS ✅  zero double-bookings
══════════════════════════════════════════════════════════════
```

Each run picks the next 10 free seats. Once an event sells out it moves to the next event. Run
`docker compose down -v && docker compose up -d` to reset all inventory. Options: `-e VUS=500`, `-e SEATS=10`,
`-e EVENT_ID=<uuid>`, `-e BASE_URL=...`.

---

## Backend tests

```bash
cd backend
mvn test                                   # unit tests (Mockito): locks, rollback, idempotency, rate limiter, seeding, auth, cancel

docker compose up -d postgres redis        # from the repo root
mvn verify -Pit                            # + 15 integration tests against real PostgreSQL 16 and Redis 7
```

The integration suite (`ConcurrencyIT`) fires real concurrent HTTP requests and checks that:

* exactly 1 of 100 concurrent sessions can hold the same seat
* overlapping multi-seat holds are all-or-nothing, with one winner and no partial locks
* 50 sessions racing to hold and book the same seat produce exactly 1 booking, and the integrity audit stays consistent
* 10 concurrent confirms with the same Idempotency-Key create exactly 1 booking, and later retries replay it with `200`
* a stale `@Version` update is rejected with `ObjectOptimisticLockingFailureException`
* release only deletes locks the caller owns, and a missing `Idempotency-Key` returns `400`
* checkout and tickets need a signed-in user (`401` otherwise), and another account gets `404` for your ticket
* 10 concurrent cancels of one booking succeed exactly once, and the freed seat can be held and booked again

`DiscoveryCouponWishlistIT` checks that:

* city, category, search, price and date filters combine correctly, past events are hidden and `%` in a search is literal
* 10 buyers racing to use a coupon limited to 3 uses get exactly 3 discounts, and the other 7 keep their seats
  and can still pay full price
* a discount is saved on the booking, the same account can't reuse a code, and cancelling gives the use back
* minimum-order and first-booking-only rules are enforced, both when previewing and when paying
* saving an event twice keeps one row, other accounts' saves are counted, and the wishlist needs sign-in

Integration tests read `IT_DATASOURCE_URL` / `IT_REDIS_HOST` / `IT_REDIS_PORT` when PostgreSQL or Redis are not on
the default local ports (the compose file publishes PostgreSQL on host port `5433`).

## Frontend development

```bash
cd frontend
cp .env.example .env.local     # NEXT_PUBLIC_API_URL / NEXT_PUBLIC_WS_URL
npm install
npm run dev                    # http://localhost:3000 (needs the backend on :8080)
npm run typecheck && npm run lint && npm run build
```

---

## API reference

🔒 = needs `Authorization: Bearer <token>` from sign-up or sign-in.

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/events?city=&category=&q=&from=&to=&maxPrice=&sort=` | Upcoming events with live counts, starting price and `interestedCount`. Every filter is optional; `sort` is `date`, `price` or `popular` |
| `GET` | `/api/events/filters` | Cities and categories that have upcoming events, with counts |
| `GET` | `/api/coupons` | Offers that can be used right now |
| `POST` | `/api/coupons/preview` 🔒 | `{code, eventId, seatIds}` → `{subtotal, discount, total}`. Uses nothing up · 422 with `details.reason` |
| `GET` | `/api/users/me/wishlist` 🔒 | My saved events, newest first (`/ids` returns just the IDs) |
| `PUT` / `DELETE` | `/api/users/me/wishlist/{eventId}` 🔒 | Save / remove an event → 204 (idempotent) |
| `GET` | `/api/events/{id}` | Single event summary |
| `GET` | `/api/events/{id}/seats?sessionId=` | Live seat map. `heldByYou` flags your own holds, and `expiresAt` is the hold expiry |
| `POST` | `/api/events/{id}/seats/hold` | `{seatIds, sessionId}` → `{heldSeatIds, expiresInSeconds: 300, expiresAt}` · 409 · 429 |
| `POST` | `/api/events/{id}/seats/release` | `{seatIds, sessionId}`. Compare-and-delete, then broadcasts `AVAILABLE` |
| `POST` | `/api/auth/signup` | `{fullName, email, password, phone?}` → `{token, expiresAt, user}` · 201 · 400 · 409 email taken |
| `POST` | `/api/auth/login` | `{email, password}` → `{token, expiresAt, user}` · 401 · 429 after 5 failures |
| `GET` / `PUT` | `/api/users/me` 🔒 | My profile / update `{fullName, phone}` |
| `PUT` | `/api/users/me/password` 🔒 | `{currentPassword, newPassword}` → 204 |
| `POST` | `/api/bookings/confirm` 🔒 | Header `Idempotency-Key`, optional `couponCode`. 201 created · 200 replay · 400 · 401 · 409 · 422 |
| `GET` | `/api/bookings/me` 🔒 | My bookings, newest first, with `cancellable` |
| `GET` | `/api/bookings/{reference}` 🔒 | One of my e-tickets, e.g. `SP-8F3K9A` (404 if it is not mine) |
| `POST` | `/api/bookings/{reference}/cancel` 🔒 | Cancel and release the seats · 404 · 409 already cancelled / within 2 h of the show |
| `GET` | `/api/events/{id}/integrity` | Audit: double-booked seats, orphaned booked seats, consistency flag |
| `WS` | `ws://localhost:8080/ws` (STOMP; SockJS at `/ws-sockjs`) | Subscribe to `/topic/events/{id}/seats` |

WebSocket payload:

```json
{ "eventId": "…", "timestamp": "…",
  "updates": [ { "seatId": "…", "status": "HELD", "expiresAt": "2026-12-12T14:45:17Z" } ] }
```

## Deploy it (free tier)

**Live demo:** https://stagepass-xi.vercel.app (API: https://stagepass-api-cr9m.onrender.com/swagger-ui.html)

The live demo runs entirely on free plans:

| Piece | Host | Why |
|---|---|---|
| Next.js frontend | **Vercel** | Zero-config Next.js hosting |
| Spring Boot API | **Render** web service (Docker, Singapore) | Runs the `backend/Dockerfile` as is; 512 MB is enough with the JVM flags in `render.yaml` |
| Redis | **Render Key Value** (free) | Private network next to the API |
| PostgreSQL | **Neon** (free, Singapore) | Unlike Render's free Postgres it does not expire after 30 days |
| Email | **Brevo** SMTP relay on port 2525 | Render's free tier blocks ports 25, 465 and 587, so Gmail SMTP can't be used there |

1. **Neon:** create a project in AWS Singapore with a database named `stagepass`. From *Connect*, take the pooled
   host and build `jdbc:postgresql://<pooled-host>/stagepass?sslmode=require`; keep the role name and password.
   Flyway creates the schema and seeds the events on first boot.
2. **Brevo:** create a free account, verify your sender address under *Senders*, and create an SMTP key under
   *SMTP & API*. The SMTP login shown there is `MAIL_USERNAME`, the key is `MAIL_PASSWORD`.
3. **Render:** *New → Blueprint*, pick this repo. `render.yaml` creates `stagepass-api` and `stagepass-redis` and asks
   for the Neon and Brevo values, `MAIL_FROM` (e.g. `StagePass Tickets <you@gmail.com>`) and, for now,
   `CORS_ALLOWED_ORIGINS` / `APP_URL` (fill in after step 4). A random `JWT_SECRET` is generated for you.
4. **Vercel:** import the repo with root directory `frontend` and set
   `NEXT_PUBLIC_API_URL=https://<your-api>.onrender.com` and `NEXT_PUBLIC_WS_URL=wss://<your-api>.onrender.com/ws`.
5. Back on Render, set `CORS_ALLOWED_ORIGINS` and `APP_URL` to the Vercel URL and redeploy.

Free Render services sleep after 15 idle minutes and take about a minute to wake. The `Keep API warm` GitHub Action
pings `/actuator/health/liveness` every 10 minutes to avoid that; set the repository variable `STAGEPASS_API_URL`
if your API URL differs from the one in `.github/workflows/keep-warm.yml`. The liveness probe skips the database, so Neon
can still scale to zero.

## Configuration (backend environment variables)

| Variable | Default | Purpose |
|---|---|---|
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | `jdbc:postgresql://localhost:5432/stagepass`, `stagepass`, `stagepass` | PostgreSQL |
| `SPRING_DATA_REDIS_HOST` / `_PORT` | `localhost` / `6379` | Redis |
| `SPRING_DATA_REDIS_URL` | unset | Full Redis URL (`redis://` or `rediss://`); overrides host and port |
| `PORT` / `SERVER_PORT` | `8080` | HTTP port (`SERVER_PORT` wins; `PORT` is what hosts like Render set) |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:3000` | Comma-separated origins for REST and WebSocket |
| `SEAT_HOLD_TTL_SECONDS` | `300` | Hold duration |
| `MAX_SEATS_PER_HOLD` | `10` | Max seats per hold request |
| `HOLD_RATE_LIMIT_ENABLED` / `HOLD_RATE_LIMIT_PER_MINUTE` | `true` / `20` | Anti-scalper limiter |
| `REDIS_KEYSPACE_NOTIFICATIONS` | `true` | Broadcast hold expiries via Redis `Ex` events |
| `SEED_DATA` | `true` | Seed 3 events on first boot (only when `events` is empty) |
| `DB_POOL_SIZE` | `30` | Hikari pool size |
| `DB_MIN_IDLE` / `DB_IDLE_TIMEOUT_MS` | `5` / `600000` | Idle connections kept open, and how long before extras close |
| `JWT_SECRET` | local-dev value | HMAC key for login tokens, 32+ bytes. **Set your own outside local development** |
| `JWT_TTL_HOURS` | `24` | How long a sign-in lasts |
| `MAIL_HOST` / `MAIL_PORT` | `localhost` / `1025` (compose: `mailpit`) | SMTP server |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | empty | SMTP login (Gmail: your address + App Password) |
| `MAIL_SMTP_AUTH` / `MAIL_SMTP_STARTTLS` | `false` / `false` | `true` / `true` for Gmail on port 587 |
| `MAIL_FROM` | `StagePass Tickets <tickets@stagepass.local>` | Sender shown in the inbox |
| `MAIL_ENABLED` | `true` | Set `false` to send no email at all |
| `APP_URL` | `http://localhost:3000` | Base URL for links inside emails |

## Database schema (Flyway `V1__init_schema.sql`, `V2__users_and_booking_owner.sql`, `V3__discovery_coupons_wishlist.sql`)

* `events(id uuid pk, title, venue, city, category, event_date, description, banner_gradient, created_at)`, indexed on
  `(city, event_date)` and `(category, event_date)`
* `seats(id uuid pk, event_id fk→events indexed, row_label varchar(5), seat_number int, tier seat_tier{VIP,GOLD,SILVER},
  price decimal(10,2), status seat_status{AVAILABLE,BOOKED}, version int, UNIQUE(event_id,row_label,seat_number))`
* `bookings(id uuid pk, booking_reference unique, event_id fk, user_email, user_name, seat_ids jsonb,
  total_amount decimal(10,2), status booking_status{CONFIRMED,CANCELLED}, idempotency_key unique (indexed), created_at,
  user_id fk→users, cancelled_at, subtotal_amount, discount_amount, coupon_code)`, indexed on `(user_id, created_at desc)`,
  with a partial unique index on `(user_id, coupon_code)` for confirmed bookings (one use of a code per account)
* `coupons(id uuid pk, code unique, description, discount_type{PERCENT,FLAT}, discount_value, max_discount,
  min_order_amount, usage_limit, used_count, first_booking_only, valid_from, valid_until, active)` with
  `CHECK (used_count <= usage_limit)`
* `wishlist_items(user_id fk→users, event_id fk→events, created_at, PRIMARY KEY(user_id, event_id))`
* `users(id uuid pk, email unique on lower(email), full_name, phone, password_hash, created_at, updated_at)`

Timestamps use `TIMESTAMPTZ` so instants are stored unambiguously in UTC. Standard seed pricing: Row A = VIP ₹2,500,
Rows B–C = Gold ₹1,500, Rows D–E = Silver ₹800; smaller events scale these down (an open mic starts at ₹240). The seeder
adds any catalogue event that isn't in the database yet, so existing databases pick up new events on the next deploy.

## Troubleshooting

* **Port already in use:** stop local PostgreSQL or Redis, or change the host ports in `docker-compose.yml`.
* **Frontend can't reach the API:** the browser calls `http://localhost:8080` directly. If you serve the app from
  another host, rebuild the frontend with `NEXT_PUBLIC_API_URL` / `NEXT_PUBLIC_WS_URL` build args and add the
  origin to `CORS_ALLOWED_ORIGINS`.
* **k6 says "No event with 10 AVAILABLE seats":** inventory is sold out. Reset with `docker compose down -v`.

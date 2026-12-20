# How discovery, coupons and the wishlist work

This guide walks through the three District-style features one at a time: what the user sees, what happens on the
server, and which files to open. Each section ends with ideas for extending it yourself.

---

## 1. City, categories, search and filters

**What the user sees.** A filter bar above the event list: a search box, a city picker, a sort menu, category chips
(Music, Comedy, Theatre, Sports, Workshops), date chips (Today, This weekend, Next 7 days…) and price chips
(Under ₹500…). The heading changes to match, for example "Comedy in Mumbai".

**How it works, step by step.**

1. **The database knows each event's city and category.** Migration `V3__discovery_coupons_wishlist.sql` adds two
   columns to `events`. Events that already existed (the live site's original three) are back-filled from their
   venue and title before the columns become `NOT NULL`, so the migration is safe on a database that has real data.
2. **The URL holds the filters.** `frontend/src/app/page.tsx` reads them from the address bar
   (`/?city=Mumbai&category=comedy`) and writes them back when a chip is clicked. Because the URL is the single
   source of truth, a filtered page can be bookmarked, shared or refreshed without losing anything.
3. **Friendly dates become real times.** `frontend/src/lib/dateRanges.ts` turns "This weekend" into a `from` and `to`
   instant. It works in IST (always UTC+05:30) so "today" means today in India wherever the visitor is.
4. **The search box waits for you to stop typing.** `EventFilters.tsx` only sends the search 300 ms after the last
   key press ("debouncing"), so typing "comedy" sends one request, not six.
5. **One query, built from whichever filters are on.** `EventController.listEvents` collects the query parameters
   into an `EventFilter`. `EventSpecifications.matching` turns each filter that is set into a piece of SQL and joins
   them with `AND`. A filter that is not set adds nothing. This is the Spring Data JPA **Specification** pattern,
   and it saves writing a separate query for every combination of filters.
6. **Indexes keep it fast.** The most common question is "events in this city, soonest first", so there is an index
   on exactly `(city, event_date)`. The price filter ("has any seat at or under ₹X?") uses an index on
   `seats(event_id, price)`.
7. **Old answers can't overwrite new ones.** If you click Comedy and then quickly Music, the Comedy response might
   arrive last. `page.tsx` numbers every request and ignores any answer that isn't from the latest one.

**Small details worth knowing.**

* A search for `50%` must not treat `%` as a SQL wildcard. `EventSpecifications.escapeLike` escapes it.
* Past events are hidden unless the request asks for an earlier `from`.
* The last city you picked is remembered in `localStorage`, like District's city picker.

**Files:** `backend/.../repository/EventSpecifications.java`, `dto/EventFilter.java`, `controller/EventController.java`,
`service/EventService.java`, `frontend/src/components/EventFilters.tsx`, `frontend/src/app/page.tsx`,
`frontend/src/lib/dateRanges.ts`.

**Try next:** add a "Free entry" filter, show category counts for the chosen city only, or add pagination
(`Pageable`) once there are hundreds of events.

---

## 2. Offers and coupon codes

**What the user sees.** At checkout there is an Offers box with a code field and a list of current offers. Tapping
one applies it and the total updates, for example "FIRST50 applied, you save ₹500". The ticket, My bookings and the
confirmation email all show the saving.

**The seeded codes.**

| Code | Rule |
|---|---|
| `FIRST50` | 50% off, up to ₹500, first booking only |
| `STAGE200` | Flat ₹200 off orders of ₹1,500 or more |
| `VIP10` | 10% off, up to ₹1,000, on orders of ₹5,000 or more |
| `EARLYBIRD` | 15% off, up to ₹750, only for the first 100 bookings |

**How it works, step by step.**

1. **Preview first, use later.** When you press Apply, the frontend calls `POST /api/coupons/preview`. The server
   looks up the seat prices itself (never trusting prices sent by the browser), checks the rules and returns the new
   total. Nothing is used up yet.
2. **The rules** live in `CouponService.checkUsable`: the code must exist, be active and in date, have uses left,
   meet the minimum order, not already be used by this account, and (for `FIRST50`) the account must have no
   bookings yet. Each broken rule gives a clear message, such as "Add ₹700 more".
3. **The money maths** is one small pure function, `CouponService.discountFor`: a percentage of the subtotal capped at
   `max_discount`, or a flat amount, never more than the order itself, rounded to whole rupees. Pure functions like
   this are the easiest code to unit test (see `CouponServiceTest`).
4. **Paying uses the code inside the booking transaction.** `BookingTransactionService.bookSeats` marks the seats
   `BOOKED` and then calls `CouponService.redeem` in the **same** database transaction. If anything fails afterwards,
   PostgreSQL rolls back both the seats and the coupon use together.
5. **The concurrency part (the interview story).** Imagine `EARLYBIRD` has 1 use left and 50 people press Pay at the
   same moment. If the code did "read `used_count`, check it, write `used_count + 1`", many of them would read 99
   and all succeed. Instead `CouponRepository.redeem` does the check and the increment in **one** statement:

   ```sql
   UPDATE coupons SET used_count = used_count + 1
   WHERE id = ? AND (usage_limit IS NULL OR used_count < usage_limit) ...
   ```

   PostgreSQL locks the row while updating it, so the requests queue up, each one re-checks the condition against
   the latest value, and once the limit is hit the update matches 0 rows and that buyer is told the code ran out.
   A `CHECK (used_count <= usage_limit)` constraint on the table is a second safety net.
   `DiscoveryCouponWishlistIT` proves it: 10 buyers race for a 3-use code and exactly 3 get the discount.
6. **One use per account, enforced by the database.** A partial unique index on
   `bookings(user_id, coupon_code) WHERE status = 'CONFIRMED'` makes a second confirmed booking with the same code
   impossible, even from two tabs at once. Cancelling a booking (status becomes `CANCELLED`) frees it again, and
   `CouponRepository.release` gives the use back.
7. **A bad coupon never costs you your seats.** Coupon errors are HTTP `422`, not `409`. The checkout screen treats
   `409` as "your seat hold was lost", so a `422` simply removes the offer and lets you pay full price.
8. **Changing the coupon gets a new Idempotency-Key.** The server refuses to reuse a key for a different request
   (that is how it tells a retry apart from a new purchase), so `CheckoutModal` makes a fresh key whenever the
   coupon changes.

**Files:** `backend/.../model/Coupon.java`, `repository/CouponRepository.java`, `service/CouponService.java`,
`service/BookingTransactionService.java`, `controller/CouponController.java`,
`frontend/src/components/CheckoutModal.tsx` (the `OffersBox` at the bottom).

**Try next:** an admin endpoint to create coupons, codes limited to one city or category, or "buy 3 get 1 free".

---

## 3. Wishlist ("Interested")

**What the user sees.** A heart on every event card and on the event page. Saved events are listed at `/saved`
(also in the navbar and account menu), and cards say "12 people are interested". Signed-out visitors who tap a heart
are sent to sign in.

**How it works, step by step.**

1. **A plain many-to-many table.** `wishlist_items(user_id, event_id, created_at)` with the pair as the primary key,
   so the same user can't save the same event twice. Deleting a user or an event deletes their rows too
   (`ON DELETE CASCADE`).
2. **Idempotent endpoints.** Saving is `PUT /api/users/me/wishlist/{eventId}` and removing is `DELETE` on the same
   path. In HTTP both are idempotent: sending one twice leaves things exactly as sending it once. The insert uses
   `ON CONFLICT DO NOTHING`, so even two simultaneous taps can't collide on the primary key.
3. **Interested counts without slowing the list down.** `WishlistRepository.countByEventIds` counts saves for all
   events on the page in one `GROUP BY` query, instead of one query per event.
4. **Optimistic UI.** `WishlistProvider.tsx` keeps one shared set of saved IDs for the whole app, so every heart
   agrees. A tap flips the heart immediately and sends the request in the background; if the request fails, the
   heart flips back and a toast explains why. It also ignores a second tap while the first is still in flight.

**Files:** `backend/.../model/WishlistItem.java`, `repository/WishlistRepository.java`, `service/WishlistService.java`,
`controller/WishlistController.java`, `frontend/src/components/WishlistProvider.tsx`, `WishlistButton.tsx`,
`frontend/src/app/saved/page.tsx`.

**Try next:** email people 24 hours before an event they saved, or add a "Trending" sort that uses recent saves.

---

## Testing it yourself

```bash
cd backend
mvn test                                   # unit tests, including CouponServiceTest
docker compose up -d postgres redis        # from the repo root
mvn verify -Pit                            # integration tests, including DiscoveryCouponWishlistIT
```

Then run the app, sign up with a new account and try `FIRST50` on your first booking.

package com.stagepass.integration;

import com.stagepass.model.Booking;
import com.stagepass.model.Coupon;
import com.stagepass.model.DiscountType;
import com.stagepass.model.Event;
import com.stagepass.model.EventCategory;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.model.SeatTier;
import com.stagepass.repository.BookingRepository;
import com.stagepass.repository.CouponRepository;
import com.stagepass.repository.EventRepository;
import com.stagepass.repository.SeatRepository;
import com.stagepass.repository.UserRepository;
import com.stagepass.repository.WishlistRepository;
import com.stagepass.service.RedisKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end tests for search and filters, coupons and the wishlist, against real PostgreSQL and Redis.
 * Run with: docker compose up -d postgres redis && mvn verify -Pit
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("it")
class DiscoveryCouponWishlistIT {

    @Autowired
    private TestRestTemplate rest;
    @LocalServerPort
    private int port;
    @Autowired
    private EventRepository eventRepository;
    @Autowired
    private SeatRepository seatRepository;
    @Autowired
    private BookingRepository bookingRepository;
    @Autowired
    private CouponRepository couponRepository;
    @Autowired
    private WishlistRepository wishlistRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private StringRedisTemplate redis;

    /** A city name unique to this test run, so other data in the database never matches our filters. */
    private String city;
    private final List<Event> events = new ArrayList<>();
    private final List<UUID> users = new ArrayList<>();
    private final List<String> couponCodes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        city = "Testpur-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @AfterEach
    void cleanUp() {
        for (Event event : events) {
            List<Booking> bookings = bookingRepository.findAll().stream()
                    .filter(b -> b.getEventId().equals(event.getId())).toList();
            bookings.forEach(b -> redis.delete(RedisKeys.idempotency(b.getIdempotencyKey())));
            bookingRepository.deleteAll(bookings);
            List<Seat> seats = seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(event.getId());
            seats.forEach(s -> redis.delete(RedisKeys.seatLock(event.getId(), s.getId())));
            seatRepository.deleteAll(seats);
            eventRepository.deleteById(event.getId()); // wishlist rows go with it (ON DELETE CASCADE)
        }
        couponCodes.forEach(code -> couponRepository.findByCode(code).ifPresent(couponRepository::delete));
        users.forEach(userRepository::deleteById);
    }

    // ----- search and filters -------------------------------------------------------------------------------------

    @Test
    void filtersCombineByCityCategorySearchPriceAndDate() {
        Event comedy = createEvent("Late Laughs", EventCategory.COMEDY, Duration.ofDays(3), "500.00");
        Event music = createEvent("Rooftop Jazz", EventCategory.MUSIC, Duration.ofDays(10), "2000.00");
        createEvent("Yesterday's Gig", EventCategory.MUSIC, Duration.ofDays(-1), "300.00");

        assertThat(titles("city=" + city)).containsExactly("Late Laughs", "Rooftop Jazz"); // past event hidden
        assertThat(titles("city=" + city.toUpperCase())).hasSize(2);                       // city is case-insensitive
        assertThat(titles("city=" + city + "&category=comedy")).containsExactly("Late Laughs");
        assertThat(titles("city=" + city + "&q=JAZZ")).containsExactly("Rooftop Jazz");
        assertThat(titles("city=" + city + "&maxPrice=1000")).containsExactly("Late Laughs");
        assertThat(titles("city=" + city + "&to=" + Instant.now().plus(Duration.ofDays(5)))).containsExactly("Late Laughs");
        assertThat(titles("city=" + city + "&sort=price")).containsExactly("Late Laughs", "Rooftop Jazz");
        assertThat(titles("city=" + city + "&q=100%25")).isEmpty(); // a literal "%" is not a wildcard

        Map<?, ?> filters = rest.getForObject("/api/events/filters", Map.class);
        assertThat((List<Map<String, Object>>) filters.get("cities"))
                .anySatisfy(c -> {
                    assertThat(c.get("value")).isEqualTo(city);
                    assertThat(((Number) c.get("count")).intValue()).isEqualTo(2);
                });

        ResponseEntity<Map> bad = rest.getForEntity("/api/events?category=opera", Map.class);
        assertThat(bad.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(comedy.getId()).isNotEqualTo(music.getId());
    }

    // ----- coupons ------------------------------------------------------------------------------------------------

    @Test
    void couponWithThreeUsesIsGrantedExactlyThreeTimesUnderConcurrency() throws Exception {
        Event event = createEvent("Coupon Rush", EventCategory.MUSIC, Duration.ofDays(5), "1000.00");
        List<Seat> seats = seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(event.getId());
        String code = createCoupon(DiscountType.FLAT, "100", null, 3, false);

        int buyers = 10;
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < buyers; i++) {
            String token = signup();
            tokens.add(token);
            assertThat(post(token, "/api/events/" + event.getId() + "/seats/hold",
                    Map.of("seatIds", List.of(seats.get(i).getId()), "sessionId", "buyer-" + i), null)
                    .getStatusCode()).isEqualTo(HttpStatus.OK);
        }

        List<Integer> statuses = runConcurrently(buyers, i -> post(tokens.get(i), "/api/bookings/confirm",
                Map.of("eventId", event.getId(), "seatIds", List.of(seats.get(i).getId()),
                        "sessionId", "buyer-" + i, "couponCode", code.toLowerCase()),
                UUID.randomUUID().toString()).getStatusCode().value());

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(3);
        assertThat(statuses).filteredOn(s -> s == 422).hasSize(buyers - 3);
        assertThat(couponRepository.findByCode(code).orElseThrow().getUsedCount()).isEqualTo(3);

        // Losers kept their seat holds (a bad coupon is not a lost hold), so they can still pay full price.
        int loser = statuses.indexOf(422);
        ResponseEntity<Map> fullPrice = post(tokens.get(loser), "/api/bookings/confirm",
                Map.of("eventId", event.getId(), "seatIds", List.of(seats.get(loser).getId()), "sessionId", "buyer-" + loser),
                UUID.randomUUID().toString());
        assertThat(fullPrice.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(new BigDecimal(fullPrice.getBody().get("totalAmount").toString())).isEqualByComparingTo("1000");
    }

    @Test
    void discountIsSavedOnTheBookingAndCancellingGivesTheCodeBack() {
        Event event = createEvent("Coupon Show", EventCategory.THEATRE, Duration.ofDays(5), "1000.00");
        List<Seat> seats = seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(event.getId());
        String code = createCoupon(DiscountType.PERCENT, "50", "600", 5, false);
        String token = signup();
        List<UUID> two = List.of(seats.get(0).getId(), seats.get(1).getId());

        ResponseEntity<Map> preview = post(token, "/api/coupons/preview",
                Map.of("code", code, "eventId", event.getId(), "seatIds", two), null);
        assertThat(preview.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(new BigDecimal(preview.getBody().get("discount").toString())).isEqualByComparingTo("600"); // capped
        assertThat(couponRepository.findByCode(code).orElseThrow().getUsedCount()).isZero(); // preview uses nothing

        post(token, "/api/events/" + event.getId() + "/seats/hold", Map.of("seatIds", two, "sessionId", "s1"), null);
        ResponseEntity<Map> booked = post(token, "/api/bookings/confirm",
                Map.of("eventId", event.getId(), "seatIds", two, "sessionId", "s1", "couponCode", code),
                UUID.randomUUID().toString());
        assertThat(booked.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(booked.getBody().get("couponCode")).isEqualTo(code);
        assertThat(new BigDecimal(booked.getBody().get("subtotalAmount").toString())).isEqualByComparingTo("2000");
        assertThat(new BigDecimal(booked.getBody().get("discountAmount").toString())).isEqualByComparingTo("600");
        assertThat(new BigDecimal(booked.getBody().get("totalAmount").toString())).isEqualByComparingTo("1400");
        assertThat(couponRepository.findByCode(code).orElseThrow().getUsedCount()).isEqualTo(1);

        // Same account, same code again: refused, and the seat hold survives.
        UUID third = seats.get(2).getId();
        post(token, "/api/events/" + event.getId() + "/seats/hold", Map.of("seatIds", List.of(third), "sessionId", "s1"), null);
        ResponseEntity<Map> again = post(token, "/api/bookings/confirm",
                Map.of("eventId", event.getId(), "seatIds", List.of(third), "sessionId", "s1", "couponCode", code),
                UUID.randomUUID().toString());
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(((Map<?, ?>) again.getBody().get("details")).get("reason")).isEqualTo("COUPON_ALREADY_USED");

        // Cancel the discounted booking: the use comes back and the code works for this account again.
        String reference = (String) booked.getBody().get("bookingReference");
        assertThat(post(token, "/api/bookings/" + reference + "/cancel", Map.of(), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(couponRepository.findByCode(code).orElseThrow().getUsedCount()).isZero();
        ResponseEntity<Map> afterCancel = post(token, "/api/bookings/confirm",
                Map.of("eventId", event.getId(), "seatIds", List.of(third), "sessionId", "s1", "couponCode", code),
                UUID.randomUUID().toString());
        assertThat(afterCancel.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void minimumOrderAndFirstBookingRulesAreEnforcedAtCheckout() {
        Event event = createEvent("Rules Night", EventCategory.MUSIC, Duration.ofDays(5), "1000.00");
        List<Seat> seats = seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(event.getId());
        String firstOnly = createCoupon(DiscountType.FLAT, "100", null, null, true);
        String token = signup();

        ResponseEntity<Map> tooSmall = post(token, "/api/coupons/preview",
                Map.of("code", "STAGE200", "eventId", event.getId(), "seatIds", List.of(seats.get(0).getId())), null);
        assertThat(tooSmall.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(((Map<?, ?>) tooSmall.getBody().get("details")).get("reason")).isEqualTo("MIN_ORDER_NOT_MET");

        UUID a = seats.get(0).getId();
        post(token, "/api/events/" + event.getId() + "/seats/hold", Map.of("seatIds", List.of(a), "sessionId", "s"), null);
        assertThat(post(token, "/api/bookings/confirm", Map.of("eventId", event.getId(), "seatIds", List.of(a),
                "sessionId", "s"), UUID.randomUUID().toString()).getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<Map> notFirst = post(token, "/api/coupons/preview",
                Map.of("code", firstOnly, "eventId", event.getId(), "seatIds", List.of(seats.get(1).getId())), null);
        assertThat(((Map<?, ?>) notFirst.getBody().get("details")).get("reason")).isEqualTo("FIRST_BOOKING_ONLY");

        List<Map<String, Object>> offers = rest.getForObject("/api/coupons", List.class);
        assertThat(offers).extracting(o -> o.get("code")).contains("FIRST50", "STAGE200", firstOnly);
    }

    // ----- wishlist -----------------------------------------------------------------------------------------------

    @Test
    void wishlistIsIdempotentPrivateAndCounted() throws Exception {
        Event event = createEvent("Save Me", EventCategory.WORKSHOP, Duration.ofDays(4), "400.00");
        String token = signup();
        String other = signup();
        String path = "/api/users/me/wishlist/" + event.getId();

        assertThat(exchange(token, path, HttpMethod.PUT).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(exchange(token, path, HttpMethod.PUT).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(exchange(other, path, HttpMethod.PUT).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        List<Object> ids = rest.exchange("/api/users/me/wishlist/ids", HttpMethod.GET, new HttpEntity<>(auth(token)), List.class).getBody();
        assertThat(ids).containsExactly(event.getId().toString());
        List<Map<String, Object>> saved = rest.exchange("/api/users/me/wishlist", HttpMethod.GET,
                new HttpEntity<>(auth(token)), List.class).getBody();
        assertThat(saved).singleElement().satisfies(e -> {
            assertThat((String) e.get("title")).startsWith("Save Me");
            assertThat(((Number) e.get("interestedCount")).intValue()).isEqualTo(2); // two accounts, not three taps
        });

        assertThat(exchange(token, path, HttpMethod.DELETE).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(exchange(token, path, HttpMethod.DELETE).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(rest.exchange("/api/users/me/wishlist/ids", HttpMethod.GET, new HttpEntity<>(auth(token)), List.class)
                .getBody()).isEmpty();
        Map<?, ?> summary = rest.getForObject("/api/events/" + event.getId(), Map.class);
        assertThat(((Number) summary.get("interestedCount")).intValue()).isEqualTo(1);

        assertThat(exchange(token, "/api/users/me/wishlist/" + UUID.randomUUID(), HttpMethod.PUT).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        HttpResponse<String> anonymous = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/users/me/wishlist")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(anonymous.statusCode()).isEqualTo(401);
    }

    // ----- helpers ------------------------------------------------------------------------------------------------

    private Event createEvent(String title, EventCategory category, Duration fromNow, String price) {
        Event event = eventRepository.save(Event.builder()
                .title(title + " " + UUID.randomUUID())
                .venue("Test Hall")
                .city(city)
                .category(category)
                .eventDate(Instant.now().plus(fromNow))
                .build());
        events.add(event);
        List<Seat> seats = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            seats.add(Seat.builder().eventId(event.getId()).rowLabel("A").seatNumber(i).tier(SeatTier.GOLD)
                    .price(new BigDecimal(price)).status(SeatStatus.AVAILABLE).build());
        }
        seatRepository.saveAll(seats);
        return event;
    }

    private String createCoupon(DiscountType type, String value, String max, Integer limit, boolean firstOnly) {
        String code = "IT" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        couponRepository.save(Coupon.builder().id(UUID.randomUUID()).code(code).description("Test offer")
                .discountType(type).discountValue(new BigDecimal(value)).maxDiscount(max == null ? null : new BigDecimal(max))
                .minOrderAmount(BigDecimal.ZERO).usageLimit(limit).firstBookingOnly(firstOnly)
                .validFrom(Instant.now().minus(Duration.ofDays(1))).validUntil(Instant.now().plus(Duration.ofDays(1)))
                .active(true).build());
        couponCodes.add(code);
        return code;
    }

    private List<String> titles(String query) {
        List<Map<String, Object>> list = rest.getForObject("/api/events?" + query, List.class);
        return list.stream().map(e -> ((String) e.get("title")).replaceAll(" [0-9a-f-]{36}$", "")).toList();
    }

    private String signup() {
        ResponseEntity<Map> response = rest.postForEntity("/api/auth/signup", Map.of(
                "fullName", "Filter Tester", "email", "it-" + UUID.randomUUID() + "@example.com",
                "password", "secret123"), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        users.add(UUID.fromString((String) ((Map<?, ?>) response.getBody().get("user")).get("id")));
        return (String) response.getBody().get("token");
    }

    private HttpHeaders auth(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return headers;
    }

    private ResponseEntity<Void> exchange(String token, String path, HttpMethod method) {
        return rest.exchange(path, method, new HttpEntity<>(auth(token)), Void.class);
    }

    private ResponseEntity<Map> post(String token, String path, Object body, String idempotencyKey) {
        HttpHeaders headers = auth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), Map.class);
    }

    private <T> List<T> runConcurrently(int threads, IndexedTask<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.run(index);
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface IndexedTask<T> {
        T run(int index) throws Exception;
    }
}

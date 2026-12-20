package com.stagepass.integration;

import com.stagepass.dto.BookingIntegrityReport;
import com.stagepass.model.Booking;
import com.stagepass.model.Event;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.model.SeatTier;
import com.stagepass.repository.BookingRepository;
import com.stagepass.repository.EventRepository;
import com.stagepass.repository.SeatRepository;
import com.stagepass.repository.UserRepository;
import com.stagepass.service.RedisKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * End-to-end concurrency tests against real PostgreSQL and Redis.
 * Run with: docker compose up -d postgres redis && mvn verify -Pit
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("it")
class ConcurrencyIT {

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private EventRepository eventRepository;
    @Autowired
    private SeatRepository seatRepository;
    @Autowired
    private BookingRepository bookingRepository;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private UserRepository userRepository;

    private Event event;
    private List<Seat> seats;
    private String token;
    private UUID userId;

    @BeforeEach
    void createEvent() {
        event = eventRepository.save(Event.builder()
                .title("IT Event " + UUID.randomUUID())
                .venue("Integration Arena")
                .city("Delhi")
                .category(com.stagepass.model.EventCategory.MUSIC)
                .eventDate(Instant.now().plusSeconds(86_400))
                .build());
        seats = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            seats.add(Seat.builder().eventId(event.getId()).rowLabel("A").seatNumber(i).tier(SeatTier.VIP)
                    .price(new BigDecimal("2500.00")).status(SeatStatus.AVAILABLE).build());
        }
        seats = seatRepository.saveAll(seats);

        ResponseEntity<Map> signup = rest.postForEntity("/api/auth/signup", Map.of(
                "fullName", "Load Tester", "email", "it-" + UUID.randomUUID() + "@example.com",
                "password", "secret123"), Map.class);
        assertThat(signup.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        token = (String) signup.getBody().get("token");
        userId = UUID.fromString((String) ((Map<?, ?>) signup.getBody().get("user")).get("id"));
    }

    @AfterEach
    void cleanUp() {
        List<Booking> bookings = bookingRepository.findAll().stream()
                .filter(b -> b.getEventId().equals(event.getId())).toList();
        bookings.forEach(b -> redis.delete(RedisKeys.idempotency(b.getIdempotencyKey())));
        bookingRepository.deleteAll(bookings);
        seats.forEach(s -> redis.delete(RedisKeys.seatLock(event.getId(), s.getId())));
        seatRepository.deleteAll(seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(event.getId()));
        eventRepository.deleteById(event.getId());
        userRepository.deleteById(userId);
    }

    @Test
    void onlyOneOf100ConcurrentSessionsCanHoldTheSameSeat() throws Exception {
        UUID seatId = seats.get(0).getId();
        List<Integer> statuses = runConcurrently(100, i -> hold(List.of(seatId), "session-" + i).getStatusCode().value());

        assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(99);
    }

    @Test
    void overlappingBatchHoldsAreAllOrNothing() throws Exception {
        // Every session wants seats 0..3; only one may win and no partial holds may remain.
        List<UUID> wanted = seats.subList(0, 4).stream().map(Seat::getId).toList();
        List<Integer> statuses = runConcurrently(50, i -> {
            List<UUID> shuffled = new ArrayList<>(wanted);
            java.util.Collections.shuffle(shuffled);
            return hold(shuffled, "batch-" + i).getStatusCode().value();
        });

        assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
        List<String> owners = redis.opsForValue().multiGet(
                wanted.stream().map(id -> RedisKeys.seatLock(event.getId(), id)).toList());
        assertThat(owners).doesNotContainNull();
        assertThat(owners.stream().distinct()).hasSize(1);
    }

    @Test
    void fiftySessionsRacingToHoldAndBookTheSameSeatProduceExactlyOneBooking() throws Exception {
        UUID seatId = seats.get(1).getId();
        List<Integer> confirmStatuses = runConcurrently(50, i -> {
            String session = "racer-" + i;
            if (hold(List.of(seatId), session).getStatusCode() != HttpStatus.OK) {
                return 409;
            }
            return confirm(List.of(seatId), session, UUID.randomUUID().toString()).getStatusCode().value();
        });

        assertThat(confirmStatuses).filteredOn(s -> s == 201).hasSize(1);
        BookingIntegrityReport report = rest.getForObject(
                "/api/events/" + event.getId() + "/integrity", BookingIntegrityReport.class);
        assertThat(report.consistent()).isTrue();
        assertThat(report.confirmedBookings()).isEqualTo(1);
        assertThat(report.doubleBookedSeatIds()).isEmpty();
        assertThat(redis.hasKey(RedisKeys.seatLock(event.getId(), seatId))).isFalse();
    }

    @Test
    void sameIdempotencyKeyNeverBooksTwice() throws Exception {
        List<UUID> seatIds = List.of(seats.get(2).getId(), seats.get(3).getId());
        assertThat(hold(seatIds, "idem-session").getStatusCode()).isEqualTo(HttpStatus.OK);
        String key = UUID.randomUUID().toString();

        List<ResponseEntity<Map>> responses = runConcurrently(10, i -> confirm(seatIds, "idem-session", key));

        assertThat(responses).filteredOn(r -> r.getStatusCode() == HttpStatus.CREATED).hasSize(1);
        assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode().value()).isIn(200, 201, 409));
        assertThat(bookingRepository.findByIdempotencyKey(key)).isPresent();

        // A later retry (e.g. after a network timeout) replays the same ticket with 200 OK.
        ResponseEntity<Map> replay = confirm(seatIds, "idem-session", key);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        String reference = (String) responses.stream().filter(r -> r.getStatusCode() == HttpStatus.CREATED)
                .findFirst().orElseThrow().getBody().get("bookingReference");
        assertThat(replay.getBody().get("bookingReference")).isEqualTo(reference);
        assertThat(bookingRepository.findByEventIdAndStatus(event.getId(),
                com.stagepass.model.BookingStatus.CONFIRMED)).hasSize(1);
    }

    @Test
    void confirmWithoutIdempotencyKeyIs400AndWithExpiredHoldIs409() {
        UUID seatId = seats.get(4).getId();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        ResponseEntity<Map> missing = rest.exchange("/api/bookings/confirm", HttpMethod.POST,
                new HttpEntity<>(confirmBody(List.of(seatId), "no-key"), headers), Map.class);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<Map> expired = confirm(List.of(seatId), "never-held", UUID.randomUUID().toString());
        assertThat(expired.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(expired.getBody().get("message")).isEqualTo("Seat hold expired. Please reselect seats.");
    }

    @Test
    void staleVersionUpdateIsRejectedByOptimisticLocking() {
        Seat original = seatRepository.findById(seats.get(5).getId()).orElseThrow();
        Seat stale = Seat.builder().id(original.getId()).eventId(original.getEventId())
                .rowLabel(original.getRowLabel()).seatNumber(original.getSeatNumber()).tier(original.getTier())
                .price(original.getPrice()).status(original.getStatus()).version(original.getVersion()).build();

        original.setStatus(SeatStatus.BOOKED);
        seatRepository.saveAndFlush(original);

        stale.setStatus(SeatStatus.BOOKED);
        assertThatThrownBy(() -> seatRepository.saveAndFlush(stale))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    void releaseOnlyDeletesOwnLocks() {
        UUID seatId = seats.get(6).getId();
        assertThat(hold(List.of(seatId), "owner").getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<Map> foreign = post("/api/events/" + event.getId() + "/seats/release",
                Map.of("seatIds", List.of(seatId), "sessionId", "intruder"), null);
        assertThat((List<?>) foreign.getBody().get("releasedSeatIds")).isEmpty();
        assertThat(redis.opsForValue().get(RedisKeys.seatLock(event.getId(), seatId))).isEqualTo("owner");

        ResponseEntity<Map> own = post("/api/events/" + event.getId() + "/seats/release",
                Map.of("seatIds", List.of(seatId), "sessionId", "owner"), null);
        assertThat((List<?>) own.getBody().get("releasedSeatIds")).hasSize(1);
        assertThat(redis.hasKey(RedisKeys.seatLock(event.getId(), seatId))).isFalse();
    }

    @Test
    void checkoutAndTicketsNeedASignedInUser() throws Exception {
        UUID seatId = seats.get(7).getId();
        assertThat(hold(List.of(seatId), "anon").getStatusCode()).isEqualTo(HttpStatus.OK);
        // java.net.http is used here because HttpURLConnection cannot read a 401 reply to a streamed POST.
        String body = String.format("{\"eventId\":\"%s\",\"seatIds\":[\"%s\"],\"sessionId\":\"anon\"}",
                event.getId(), seatId);
        java.net.http.HttpResponse<String> anonymous = java.net.http.HttpClient.newHttpClient().send(
                java.net.http.HttpRequest.newBuilder(java.net.URI.create(rest.getRootUri() + "/api/bookings/confirm"))
                        .header("Content-Type", "application/json")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(anonymous.statusCode()).isEqualTo(401);
        assertThat(anonymous.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        assertThat(rest.getForEntity("/api/bookings/me", Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void cancellingPutsSeatsBackOnSaleExactlyOnceAndTheyCanBeBookedAgain() throws Exception {
        UUID seatId = seats.get(8).getId();
        assertThat(hold(List.of(seatId), "first-buyer").getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<Map> booked = confirm(List.of(seatId), "first-buyer", UUID.randomUUID().toString());
        assertThat(booked.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String reference = (String) booked.getBody().get("bookingReference");

        ResponseEntity<List> mine = rest.exchange("/api/bookings/me", HttpMethod.GET,
                new HttpEntity<>(authHeaders()), List.class);
        assertThat(mine.getBody()).hasSize(1);

        // Ten cancel requests at once: one succeeds, the rest see it already cancelled.
        List<Integer> statuses = runConcurrently(10, i -> post("/api/bookings/" + reference + "/cancel", null, null)
                .getStatusCode().value());
        assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(9);
        assertThat(seatRepository.findById(seatId).orElseThrow().getStatus()).isEqualTo(SeatStatus.AVAILABLE);

        assertThat(hold(List.of(seatId), "second-buyer").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(confirm(List.of(seatId), "second-buyer", UUID.randomUUID().toString()).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        BookingIntegrityReport report = rest.getForObject(
                "/api/events/" + event.getId() + "/integrity", BookingIntegrityReport.class);
        assertThat(report.consistent()).isTrue();
        assertThat(report.doubleBookedSeatIds()).isEmpty();
    }

    @Test
    void anotherAccountCannotSeeOrCancelMyTicket() {
        UUID seatId = seats.get(9).getId();
        assertThat(hold(List.of(seatId), "owner-session").getStatusCode()).isEqualTo(HttpStatus.OK);
        String reference = (String) confirm(List.of(seatId), "owner-session", UUID.randomUUID().toString())
                .getBody().get("bookingReference");

        ResponseEntity<Map> other = rest.postForEntity("/api/auth/signup", Map.of(
                "fullName", "Someone Else", "email", "it-" + UUID.randomUUID() + "@example.com",
                "password", "secret123"), Map.class);
        HttpHeaders otherHeaders = new HttpHeaders();
        otherHeaders.setContentType(MediaType.APPLICATION_JSON);
        otherHeaders.setBearerAuth((String) other.getBody().get("token"));
        try {
            assertThat(rest.exchange("/api/bookings/" + reference, HttpMethod.GET, new HttpEntity<>(otherHeaders),
                    Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(rest.exchange("/api/bookings/" + reference + "/cancel", HttpMethod.POST,
                    new HttpEntity<>(otherHeaders), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        } finally {
            userRepository.deleteById(UUID.fromString((String) ((Map<?, ?>) other.getBody().get("user")).get("id")));
        }
    }

    private HttpHeaders authHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return headers;
    }

    private ResponseEntity<Map> hold(List<UUID> seatIds, String sessionId) {
        return post("/api/events/" + event.getId() + "/seats/hold",
                Map.of("seatIds", seatIds, "sessionId", sessionId), null);
    }

    private ResponseEntity<Map> confirm(List<UUID> seatIds, String sessionId, String key) {
        return post("/api/bookings/confirm", confirmBody(seatIds, sessionId), key);
    }

    private Map<String, Object> confirmBody(List<UUID> seatIds, String sessionId) {
        return Map.of("eventId", event.getId(), "seatIds", seatIds, "sessionId", sessionId,
                "userName", "Load Tester", "userEmail", "tester@example.com");
    }

    private ResponseEntity<Map> post(String path, Object body, String idempotencyKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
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
                Callable<T> callable = () -> {
                    start.await();
                    return task.run(index);
                };
                futures.add(pool.submit(callable));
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

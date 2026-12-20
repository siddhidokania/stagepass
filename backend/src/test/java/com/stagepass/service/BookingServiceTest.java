package com.stagepass.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stagepass.dto.BookingConfirmRequest;
import com.stagepass.dto.BookingOwner;
import com.stagepass.dto.BookingResponse;
import com.stagepass.dto.LiveSeatStatus;
import com.stagepass.exception.BadRequestException;
import com.stagepass.exception.HoldExpiredException;
import com.stagepass.exception.IdempotencyConflictException;
import com.stagepass.exception.SeatConflictException;
import com.stagepass.model.Booking;
import com.stagepass.model.BookingStatus;
import com.stagepass.model.Event;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.notification.EmailService;
import com.stagepass.repository.BookingRepository;
import com.stagepass.repository.EventRepository;
import com.stagepass.repository.SeatRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BookingServiceTest {

    private static final String KEY = "6f1c2b9e-1d2a-4c6e-9f3b-2a7d8e9c0b1a";

    private static final BookingOwner OWNER = new BookingOwner(UUID.randomUUID(), "Asha Rao", "asha@example.com");

    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> valueOps;
    @Mock
    private SeatLockService seatLockService;
    @Mock
    private SeatBroadcastService broadcastService;
    @Mock
    private BookingTransactionService transactionService;
    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private SeatRepository seatRepository;
    @Mock
    private EventRepository eventRepository;
    @Mock
    private EmailService emailService;

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private BookingService service;

    private final UUID eventId = UUID.randomUUID();
    private Event event;
    private Seat seat1;
    private Seat seat2;
    private BookingConfirmRequest request;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(valueOps);
        service = new BookingService(redis, objectMapper, seatLockService, broadcastService, transactionService,
                bookingRepository, seatRepository, eventRepository, TestFixtures.properties(), emailService);
        event = TestFixtures.event(eventId);
        seat1 = TestFixtures.seat(eventId, "A", 1, SeatStatus.AVAILABLE);
        seat2 = TestFixtures.seat(eventId, "A", 2, SeatStatus.AVAILABLE);
        request = new BookingConfirmRequest(eventId, List.of(seat1.getId(), seat2.getId()), "sess",
                "Asha Rao", "asha@example.com");
        when(valueOps.setIfAbsent(eq(RedisKeys.idempotencyLock(KEY)), anyString(), any(Duration.class))).thenReturn(true);
        when(bookingRepository.findByIdempotencyKey(KEY)).thenReturn(Optional.empty());
    }

    @Test
    void missingIdempotencyKeyIsBadRequest() {
        assertThatThrownBy(() -> service.confirm(null, request, OWNER)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.confirm("  ", request, OWNER)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(transactionService);
    }

    @Test
    void confirmsBookingReleasesLocksCachesResponseAndBroadcasts() throws Exception {
        when(seatLockService.owners(eventId, request.seatIds()))
                .thenReturn(Map.of(seat1.getId(), "sess", seat2.getId(), "sess"));
        Booking booking = booking();
        when(transactionService.bookSeats(eventId, request.seatIds(), OWNER, KEY, null))
                .thenReturn(new BookingTransactionService.BookingRecord(booking, event, List.of(seat1, seat2)));

        BookingService.ConfirmResult result = service.confirm(KEY, request, OWNER);

        assertThat(result.replayed()).isFalse();
        assertThat(result.booking().bookingReference()).isEqualTo("SP-8F3K9A");
        assertThat(result.booking().totalAmount()).isEqualByComparingTo("3000.00");
        verify(seatLockService).releaseAll(eventId, request.seatIds(), "sess");
        verify(valueOps).set(eq(RedisKeys.idempotency(KEY)), anyString(), eq(Duration.ofHours(24)));
        verify(broadcastService).broadcast(eventId, request.seatIds(), LiveSeatStatus.BOOKED, null);
        verify(emailService).sendBookingConfirmed(result.booking());
        verify(redis).delete(RedisKeys.idempotencyLock(KEY));
    }

    @Test
    void replaysCachedResponseWithoutRebooking() throws Exception {
        BookingResponse previous = BookingService.toResponse(booking(), event, List.of(seat1, seat2));
        when(valueOps.get(RedisKeys.idempotency(KEY))).thenReturn(objectMapper.writeValueAsString(previous));

        BookingService.ConfirmResult result = service.confirm(KEY, request, OWNER);

        assertThat(result.replayed()).isTrue();
        assertThat(result.booking().bookingReference()).isEqualTo("SP-8F3K9A");
        verifyNoInteractions(transactionService);
        verify(seatLockService, never()).owners(any(), anyList());
    }

    @Test
    void replaysFromDatabaseWhenCacheIsCold() {
        Booking booking = booking();
        when(bookingRepository.findByIdempotencyKey(KEY)).thenReturn(Optional.of(booking));
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));
        when(seatRepository.findAllById(booking.getSeatIds())).thenReturn(List.of(seat1, seat2));

        BookingService.ConfirmResult result = service.confirm(KEY, request, OWNER);

        assertThat(result.replayed()).isTrue();
        verifyNoInteractions(transactionService);
    }

    @Test
    void reusingKeyForDifferentSeatsIsUnprocessable() throws Exception {
        BookingResponse previous = BookingService.toResponse(booking(), event, List.of(seat1, seat2));
        when(valueOps.get(RedisKeys.idempotency(KEY))).thenReturn(objectMapper.writeValueAsString(previous));
        BookingConfirmRequest other = new BookingConfirmRequest(eventId, List.of(UUID.randomUUID()), "sess",
                "Asha Rao", "asha@example.com");

        assertThatThrownBy(() -> service.confirm(KEY, other, OWNER))
                .isInstanceOf(IdempotencyConflictException.class)
                .satisfies(ex -> assertThat(((IdempotencyConflictException) ex).getStatus())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
    }

    @Test
    void expiredOrForeignHoldIsConflict() {
        Map<UUID, String> owners = new HashMap<>();
        owners.put(seat1.getId(), "sess");
        owners.put(seat2.getId(), null);
        when(seatLockService.owners(eventId, request.seatIds())).thenReturn(owners);

        assertThatThrownBy(() -> service.confirm(KEY, request, OWNER))
                .isInstanceOf(HoldExpiredException.class)
                .hasMessage("Seat hold expired. Please reselect seats.");
        verifyNoInteractions(transactionService);
        verify(redis).delete(RedisKeys.idempotencyLock(KEY));
    }

    @Test
    void optimisticLockFailureBecomesSeatConflict() {
        when(seatLockService.owners(eventId, request.seatIds()))
                .thenReturn(Map.of(seat1.getId(), "sess", seat2.getId(), "sess"));
        when(transactionService.bookSeats(any(), anyList(), any(), any(), any()))
                .thenThrow(new ObjectOptimisticLockingFailureException(Seat.class, seat1.getId()));

        assertThatThrownBy(() -> service.confirm(KEY, request, OWNER)).isInstanceOf(SeatConflictException.class);
        verify(broadcastService, never()).broadcast(any(), anyList(), any(), any());
    }

    @Test
    void concurrentRequestWithSameKeyIsRejectedWhileInFlight() {
        when(valueOps.setIfAbsent(eq(RedisKeys.idempotencyLock(KEY)), anyString(), any(Duration.class))).thenReturn(false);

        assertThatThrownBy(() -> service.confirm(KEY, request, OWNER))
                .isInstanceOf(IdempotencyConflictException.class)
                .satisfies(ex -> assertThat(((IdempotencyConflictException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verifyNoInteractions(transactionService);
    }

    @Test
    void replayByADifferentAccountIsRejected() throws Exception {
        BookingResponse previous = BookingService.toResponse(booking(), event, List.of(seat1, seat2));
        when(valueOps.get(RedisKeys.idempotency(KEY))).thenReturn(objectMapper.writeValueAsString(previous));
        BookingOwner someoneElse = new BookingOwner(UUID.randomUUID(), "Ravi K", "ravi@example.com");

        assertThatThrownBy(() -> service.confirm(KEY, request, someoneElse))
                .isInstanceOf(IdempotencyConflictException.class);
        verifyNoInteractions(transactionService);
    }

    @Test
    void cancelDropsCachedResponseAndBroadcastsSeatsAvailable() {
        Booking cancelled = booking();
        cancelled.setStatus(BookingStatus.CANCELLED);
        cancelled.setCancelledAt(TestFixtures.NOW);
        when(transactionService.cancel("SP-8F3K9A", OWNER.userId(), BookingService.CANCELLATION_CUTOFF))
                .thenReturn(new BookingTransactionService.BookingRecord(cancelled, event, List.of(seat1, seat2)));

        BookingResponse response = service.cancel(" sp-8f3k9a ", OWNER.userId());

        assertThat(response.status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(response.cancellable()).isFalse();
        verify(redis).delete(RedisKeys.idempotency(KEY));
        verify(broadcastService).broadcast(eventId, List.of(seat1.getId(), seat2.getId()), LiveSeatStatus.AVAILABLE, null);
        verify(emailService).sendBookingCancelled(response);
    }

    @Test
    void ticketIsOnlyVisibleToItsOwner() {
        when(bookingRepository.findByBookingReference("SP-8F3K9A")).thenReturn(Optional.of(booking()));
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));
        when(seatRepository.findAllById(anyList())).thenReturn(List.of(seat1, seat2));

        assertThat(service.getForUser("SP-8F3K9A", OWNER.userId()).bookingReference()).isEqualTo("SP-8F3K9A");
        assertThatThrownBy(() -> service.getForUser("SP-8F3K9A", UUID.randomUUID()))
                .isInstanceOf(com.stagepass.exception.ResourceNotFoundException.class);
    }

    private Booking booking() {
        return Booking.builder()
                .id(UUID.randomUUID())
                .bookingReference("SP-8F3K9A")
                .eventId(eventId)
                .userId(OWNER.userId())
                .userName("Asha Rao")
                .userEmail("asha@example.com")
                .seatIds(List.of(seat1.getId(), seat2.getId()))
                .subtotalAmount(new BigDecimal("3000.00"))
                .totalAmount(new BigDecimal("3000.00"))
                .status(BookingStatus.CONFIRMED)
                .idempotencyKey(KEY)
                .createdAt(TestFixtures.NOW)
                .build();
    }
}

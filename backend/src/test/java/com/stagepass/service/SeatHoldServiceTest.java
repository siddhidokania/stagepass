package com.stagepass.service;

import com.stagepass.dto.LiveSeatStatus;
import com.stagepass.dto.SeatHoldRequest;
import com.stagepass.dto.SeatHoldResponse;
import com.stagepass.exception.BadRequestException;
import com.stagepass.exception.ResourceNotFoundException;
import com.stagepass.exception.SeatConflictException;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.repository.SeatRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SeatHoldServiceTest {

    @Mock
    private EventService eventService;
    @Mock
    private SeatRepository seatRepository;
    @Mock
    private SeatLockService seatLockService;
    @Mock
    private SeatBroadcastService broadcastService;

    private SeatHoldService service;
    private final UUID eventId = UUID.randomUUID();
    private Seat seatA;
    private Seat seatB;

    @BeforeEach
    void setUp() {
        service = new SeatHoldService(eventService, seatRepository, seatLockService, broadcastService,
                TestFixtures.properties(), TestFixtures.CLOCK);
        seatA = TestFixtures.seat(eventId, "B", 1, SeatStatus.AVAILABLE);
        seatB = TestFixtures.seat(eventId, "B", 2, SeatStatus.AVAILABLE);
    }

    @Test
    void holdsSeatsAndBroadcastsHeldWithExpiry() {
        List<UUID> ids = List.of(seatA.getId(), seatB.getId());
        when(seatRepository.findByEventIdAndIdIn(eventId, ids)).thenReturn(List.of(seatA, seatB));
        when(seatLockService.acquireAll(eq(eventId), eq(ids), eq("sess"), eq(Duration.ofSeconds(300))))
                .thenReturn(new SeatLockService.AcquireResult(true, ids, List.of(), null));

        SeatHoldResponse response = service.hold(eventId, new SeatHoldRequest(ids, "sess"));

        assertThat(response.heldSeatIds()).containsExactlyElementsOf(ids);
        assertThat(response.expiresInSeconds()).isEqualTo(300);
        assertThat(response.expiresAt()).isEqualTo(TestFixtures.NOW.plusSeconds(300));
        verify(broadcastService).broadcast(eventId, ids, LiveSeatStatus.HELD, TestFixtures.NOW.plusSeconds(300));
    }

    @Test
    void rejectsBookedSeatsWithConflictBeforeTouchingRedis() {
        seatB.setStatus(SeatStatus.BOOKED);
        List<UUID> ids = List.of(seatA.getId(), seatB.getId());
        when(seatRepository.findByEventIdAndIdIn(eventId, ids)).thenReturn(List.of(seatA, seatB));

        assertThatThrownBy(() -> service.hold(eventId, new SeatHoldRequest(ids, "sess")))
                .isInstanceOf(SeatConflictException.class)
                .satisfies(ex -> assertThat(((SeatConflictException) ex).getConflictingSeatIds()).containsExactly(seatB.getId()));
        verify(seatLockService, never()).acquireAll(any(), anyList(), any(), any());
    }

    @Test
    void returnsConflictWhenAnotherSessionHoldsASeat() {
        List<UUID> ids = List.of(seatA.getId(), seatB.getId());
        when(seatRepository.findByEventIdAndIdIn(eventId, ids)).thenReturn(List.of(seatA, seatB));
        when(seatLockService.acquireAll(eq(eventId), eq(ids), eq("sess"), any()))
                .thenReturn(new SeatLockService.AcquireResult(false, List.of(), List.of(), seatB.getId()));
        when(seatLockService.owners(eventId, ids)).thenReturn(Map.of(seatA.getId(), "sess", seatB.getId(), "other"));

        assertThatThrownBy(() -> service.hold(eventId, new SeatHoldRequest(ids, "sess")))
                .isInstanceOf(SeatConflictException.class)
                .hasMessageContaining("held by another user");
        verify(broadcastService, never()).broadcast(any(), anyList(), any(), any());
    }

    @Test
    void releasesLocksIfSeatWasBookedWhileAcquiring() {
        List<UUID> ids = List.of(seatA.getId());
        Seat bookedCopy = TestFixtures.seat(eventId, "B", 1, SeatStatus.BOOKED);
        bookedCopy.setId(seatA.getId());
        when(seatRepository.findByEventIdAndIdIn(eventId, ids)).thenReturn(List.of(seatA), List.of(bookedCopy));
        when(seatLockService.acquireAll(eq(eventId), eq(ids), eq("sess"), any()))
                .thenReturn(new SeatLockService.AcquireResult(true, ids, List.of(), null));

        assertThatThrownBy(() -> service.hold(eventId, new SeatHoldRequest(ids, "sess")))
                .isInstanceOf(SeatConflictException.class);
        verify(seatLockService).releaseAll(eventId, ids, "sess");
    }

    @Test
    void rejectsUnknownSeats() {
        UUID unknown = UUID.randomUUID();
        List<UUID> ids = List.of(seatA.getId(), unknown);
        when(seatRepository.findByEventIdAndIdIn(eventId, ids)).thenReturn(List.of(seatA));

        assertThatThrownBy(() -> service.hold(eventId, new SeatHoldRequest(ids, "sess")))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining(unknown.toString());
    }

    @Test
    void rejectsTooManySeatsInOneRequest() {
        List<UUID> ids = IntStream.range(0, 11).mapToObj(i -> UUID.randomUUID()).toList();

        assertThatThrownBy(() -> service.hold(eventId, new SeatHoldRequest(ids, "sess")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void releaseBroadcastsAvailableOnlyForSeatsActuallyReleased() {
        List<UUID> ids = List.of(seatA.getId(), seatB.getId());
        when(seatLockService.releaseAll(eventId, ids, "sess")).thenReturn(List.of(seatA.getId()));

        var response = service.release(eventId, new SeatHoldRequest(ids, "sess"));

        assertThat(response.releasedSeatIds()).containsExactly(seatA.getId());
        assertThat(response.notHeldBySessionSeatIds()).containsExactly(seatB.getId());
        verify(broadcastService).broadcast(eventId, List.of(seatA.getId()), LiveSeatStatus.AVAILABLE, null);
    }
}

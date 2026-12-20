package com.stagepass.service;

import com.stagepass.config.StagePassProperties;
import com.stagepass.dto.EventFilter;
import com.stagepass.dto.EventSeatMapResponse;
import com.stagepass.dto.EventSummaryResponse;
import com.stagepass.dto.FilterOptionsResponse;
import com.stagepass.dto.LiveSeatStatus;
import com.stagepass.dto.SeatView;
import com.stagepass.exception.ResourceNotFoundException;
import com.stagepass.model.Event;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.repository.EventRepository;
import com.stagepass.repository.EventSeatStats;
import com.stagepass.repository.EventSpecifications;
import com.stagepass.repository.SeatRepository;
import com.stagepass.repository.WishlistRepository;
import org.springframework.data.domain.Sort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EventService {

    private final EventRepository eventRepository;
    private final SeatRepository seatRepository;
    private final SeatLockService seatLockService;
    private final WishlistRepository wishlistRepository;
    private final StagePassProperties properties;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<EventSummaryResponse> listEvents() {
        return listEvents(EventFilter.none());
    }

    /**
     * The searchable event list. The database does the filtering (see {@link EventSpecifications}); live seat counts
     * and "interested" counts are then added with a couple of grouped queries rather than one query per event.
     */
    @Transactional(readOnly = true)
    public List<EventSummaryResponse> listEvents(EventFilter filter) {
        List<Event> events = eventRepository.findAll(EventSpecifications.matching(filter, Instant.now(clock)),
                Sort.by(Sort.Direction.ASC, "eventDate"));
        List<EventSummaryResponse> summaries = summarize(events);
        Comparator<EventSummaryResponse> order = switch (filter.sortOrDefault()) {
            case DATE -> Comparator.comparing(EventSummaryResponse::eventDate);
            case PRICE -> Comparator.comparing(EventSummaryResponse::startingPrice)
                    .thenComparing(EventSummaryResponse::eventDate);
            case POPULAR -> Comparator.comparingLong(EventSummaryResponse::bookedSeats).reversed()
                    .thenComparing(Comparator.comparingLong(EventSummaryResponse::interestedCount).reversed())
                    .thenComparing(EventSummaryResponse::eventDate);
        };
        return summaries.stream().sorted(order).toList();
    }

    /** Summaries for the given events, in the same order. Also used for the wishlist page. */
    @Transactional(readOnly = true)
    public List<EventSummaryResponse> summarize(List<Event> events) {
        if (events.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = events.stream().map(Event::getId).toList();
        Map<UUID, EventSeatStats> stats = seatRepository.aggregateStats(ids, SeatStatus.AVAILABLE)
                .stream()
                .collect(Collectors.toMap(EventSeatStats::getEventId, Function.identity()));
        Map<UUID, Long> interested = interestedCounts(ids);

        return events.stream().map(event -> {
            List<UUID> availableIds = seatRepository.findByEventIdAndStatus(event.getId(), SeatStatus.AVAILABLE)
                    .stream().map(Seat::getId).toList();
            long held = seatLockService.countLocked(event.getId(), availableIds);
            return toSummary(event, stats.get(event.getId()), held, interested.getOrDefault(event.getId(), 0L));
        }).toList();
    }

    /** Cities and categories that have upcoming events, with counts, for the filter bar. */
    @Transactional(readOnly = true)
    public FilterOptionsResponse filterOptions() {
        Instant now = Instant.now(clock);
        List<FilterOptionsResponse.Option> cities = eventRepository.countUpcomingByCity(now).stream()
                .map(c -> new FilterOptionsResponse.Option(c.getValue(), c.getValue(), c.getCount()))
                .toList();
        List<FilterOptionsResponse.Option> categories = eventRepository.countUpcomingByCategory(now).stream()
                .map(c -> new FilterOptionsResponse.Option(c.getCategory().name(), c.getCategory().label(), c.getCount()))
                .toList();
        return new FilterOptionsResponse(cities, categories);
    }

    @Transactional(readOnly = true)
    public EventSummaryResponse getEvent(UUID eventId) {
        Event event = requireEvent(eventId);
        List<Seat> seats = seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(eventId);
        List<UUID> availableIds = seats.stream().filter(s -> s.getStatus() == SeatStatus.AVAILABLE).map(Seat::getId).toList();
        long held = seatLockService.countLocked(eventId, availableIds);
        return toSummary(event, seats, held, interestedCount(eventId));
    }

    /**
     * Seat map merging PostgreSQL (AVAILABLE / BOOKED) with live Redis holds (HELD + expiry).
     *
     * @param sessionId optional; when given, holds owned by this session are flagged with {@code heldByYou}
     */
    @Transactional(readOnly = true)
    public EventSeatMapResponse getSeatMap(UUID eventId, String sessionId) {
        Event event = requireEvent(eventId);
        List<Seat> seats = seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(eventId);
        List<UUID> availableIds = seats.stream().filter(s -> s.getStatus() == SeatStatus.AVAILABLE).map(Seat::getId).toList();
        Map<UUID, SeatLockService.LockState> locks = seatLockService.snapshot(eventId, availableIds);
        Instant now = Instant.now(clock);

        List<SeatView> views = seats.stream().map(seat -> {
            if (seat.getStatus() == SeatStatus.BOOKED) {
                return view(seat, LiveSeatStatus.BOOKED, false, null);
            }
            SeatLockService.LockState lock = locks.get(seat.getId());
            if (lock == null) {
                return view(seat, LiveSeatStatus.AVAILABLE, false, null);
            }
            Instant expiresAt = lock.ttlMillis() > 0 ? now.plusMillis(lock.ttlMillis()) : null;
            boolean mine = sessionId != null && sessionId.equals(lock.ownerSessionId());
            return view(seat, LiveSeatStatus.HELD, mine, expiresAt);
        }).toList();

        EventSummaryResponse summary = toSummary(event, seats, locks.size(), interestedCount(eventId));
        return new EventSeatMapResponse(summary, views, properties.hold().ttlSeconds(), now);
    }

    public Event requireEvent(UUID eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
    }

    private Map<UUID, Long> interestedCounts(List<UUID> eventIds) {
        return wishlistRepository.countByEventIds(eventIds).stream()
                .collect(Collectors.toMap(WishlistRepository.EventCount::getEventId, WishlistRepository.EventCount::getCount));
    }

    private long interestedCount(UUID eventId) {
        return interestedCounts(List.of(eventId)).getOrDefault(eventId, 0L);
    }

    private static SeatView view(Seat seat, LiveSeatStatus status, boolean mine, Instant expiresAt) {
        return new SeatView(seat.getId(), seat.getRowLabel(), seat.getSeatNumber(), seat.getTier(), seat.getPrice(),
                status, mine, expiresAt);
    }

    private static EventSummaryResponse toSummary(Event event, List<Seat> seats, long held, long interested) {
        long total = seats.size();
        long available = seats.stream().filter(s -> s.getStatus() == SeatStatus.AVAILABLE).count();
        BigDecimal minPrice = seats.stream().map(Seat::getPrice).min(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        return summary(event, total, available, held, minPrice, interested);
    }

    private static EventSummaryResponse toSummary(Event event, EventSeatStats stats, long held, long interested) {
        long total = stats == null ? 0 : stats.getTotalSeats();
        long available = stats == null || stats.getAvailableSeats() == null ? 0 : stats.getAvailableSeats();
        BigDecimal minPrice = stats == null || stats.getMinPrice() == null ? BigDecimal.ZERO : stats.getMinPrice();
        return summary(event, total, available, held, minPrice, interested);
    }

    private static EventSummaryResponse summary(Event event, long total, long availableInDb, long held, BigDecimal minPrice,
                                                long interested) {
        long liveAvailable = Math.max(0, availableInDb - held);
        return new EventSummaryResponse(event.getId(), event.getTitle(), event.getVenue(), event.getCity(),
                event.getCategory(), event.getEventDate(), event.getDescription(), event.getBannerGradient(), total,
                liveAvailable, held, total - availableInDb, minPrice, interested);
    }
}

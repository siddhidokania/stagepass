package com.stagepass.controller;

import com.stagepass.dto.BookingIntegrityReport;
import com.stagepass.dto.EventFilter;
import com.stagepass.dto.EventSeatMapResponse;
import com.stagepass.dto.EventSort;
import com.stagepass.dto.FilterOptionsResponse;
import com.stagepass.exception.BadRequestException;
import com.stagepass.model.EventCategory;
import com.stagepass.dto.EventSummaryResponse;
import com.stagepass.service.BookingService;
import com.stagepass.service.EventService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/events")
@RequiredArgsConstructor
@Tag(name = "Events", description = "Event discovery and live seat maps")
public class EventController {

    private final EventService eventService;
    private final BookingService bookingService;

    @GetMapping
    @Operation(summary = "Search upcoming events with live availability. Every filter is optional.")
    public List<EventSummaryResponse> listEvents(
            @Parameter(description = "City, e.g. Mumbai") @RequestParam(required = false) String city,
            @Parameter(description = "MUSIC, COMEDY, THEATRE, SPORTS or WORKSHOP") @RequestParam(required = false) String category,
            @Parameter(description = "Search text matched against title, venue and city") @RequestParam(required = false) String q,
            @Parameter(description = "Earliest start (ISO-8601). Defaults to now.") @RequestParam(required = false) Instant from,
            @Parameter(description = "Latest start, exclusive (ISO-8601)") @RequestParam(required = false) Instant to,
            @Parameter(description = "Only events with a seat at or below this price") @RequestParam(required = false) BigDecimal maxPrice,
            @Parameter(description = "date (default), price or popular") @RequestParam(required = false) String sort) {
        if (q != null && q.length() > 100) {
            throw new BadRequestException("Search text must be at most 100 characters");
        }
        if (maxPrice != null && maxPrice.signum() < 0) {
            throw new BadRequestException("maxPrice cannot be negative");
        }
        if (from != null && to != null && !to.isAfter(from)) {
            throw new BadRequestException("'to' must be after 'from'");
        }
        EventFilter filter = new EventFilter(city, parseEnum(EventCategory.class, category, "category"), q, from, to,
                maxPrice, parseEnum(EventSort.class, sort, "sort"));
        return eventService.listEvents(filter);
    }

    @GetMapping("/filters")
    @Operation(summary = "Cities and categories that currently have upcoming events, with counts")
    public FilterOptionsResponse filters() {
        return eventService.filterOptions();
    }

    @GetMapping("/{eventId}")
    @Operation(summary = "Get a single event summary")
    public EventSummaryResponse getEvent(@PathVariable UUID eventId) {
        return eventService.getEvent(eventId);
    }

    @GetMapping("/{eventId}/seats")
    @Operation(summary = "Live seat map. Pass sessionId to flag your own holds with heldByYou=true")
    public EventSeatMapResponse getSeats(@PathVariable UUID eventId,
                                         @RequestParam(required = false) String sessionId) {
        return eventService.getSeatMap(eventId, sessionId);
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Unknown " + name + " '" + raw + "'. Use one of: "
                    + Arrays.stream(type.getEnumConstants()).map(c -> c.name().toLowerCase(Locale.ROOT)).toList());
        }
    }

    @GetMapping("/{eventId}/integrity")
    @Operation(summary = "Audit: verify no seat is referenced by more than one confirmed booking")
    public BookingIntegrityReport integrity(@PathVariable UUID eventId) {
        return bookingService.integrityReport(eventId);
    }
}

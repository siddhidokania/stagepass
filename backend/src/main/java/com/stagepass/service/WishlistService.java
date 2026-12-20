package com.stagepass.service;

import com.stagepass.dto.EventSummaryResponse;
import com.stagepass.model.Event;
import com.stagepass.repository.EventRepository;
import com.stagepass.repository.WishlistRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The "Interested" list. Adding and removing are idempotent: saving an event that is already saved, or removing one
 * that isn't, succeeds and changes nothing. That makes the heart button safe to tap twice or retry.
 */
@Service
@RequiredArgsConstructor
public class WishlistService {

    private final WishlistRepository wishlistRepository;
    private final EventRepository eventRepository;
    private final EventService eventService;
    private final Clock clock;

    /** IDs of the events this user saved, newest first. Cheap: used to colour the heart on every card. */
    @Transactional(readOnly = true)
    public List<UUID> savedEventIds(UUID userId) {
        return wishlistRepository.findEventIdsByUserId(userId);
    }

    /** Full event cards for the "Saved events" page, newest save first. */
    @Transactional(readOnly = true)
    public List<EventSummaryResponse> savedEvents(UUID userId) {
        List<UUID> ids = wishlistRepository.findEventIdsByUserId(userId);
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, Event> byId = eventRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Event::getId, Function.identity()));
        List<Event> ordered = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
        return eventService.summarize(ordered);
    }

    @Transactional
    public void save(UUID userId, UUID eventId) {
        eventService.requireEvent(eventId);
        wishlistRepository.addIfAbsent(userId, eventId, Instant.now(clock));
    }

    @Transactional
    public void remove(UUID userId, UUID eventId) {
        wishlistRepository.remove(userId, eventId);
    }
}

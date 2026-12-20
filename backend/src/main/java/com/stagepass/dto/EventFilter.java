package com.stagepass.dto;

import com.stagepass.model.EventCategory;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Everything the home page can filter on. Every field is optional: a null field simply means "don't filter on this".
 *
 * @param city     exact city name, e.g. "Mumbai" (case-insensitive)
 * @param category one category, e.g. COMEDY
 * @param query    free-text search over title, venue and city
 * @param from     only events starting at or after this instant (defaults to "now": past events are hidden)
 * @param to       only events starting before this instant
 * @param maxPrice only events whose cheapest seat costs at most this much
 * @param sort     result order
 */
public record EventFilter(
        String city,
        EventCategory category,
        String query,
        Instant from,
        Instant to,
        BigDecimal maxPrice,
        EventSort sort
) {

    public static EventFilter none() {
        return new EventFilter(null, null, null, null, null, null, EventSort.DATE);
    }

    public EventSort sortOrDefault() {
        return sort == null ? EventSort.DATE : sort;
    }
}

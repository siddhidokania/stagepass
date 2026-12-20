package com.stagepass.repository;

import com.stagepass.dto.EventFilter;
import com.stagepass.model.Event;
import com.stagepass.model.Seat;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Builds the WHERE clause for the event search from whichever filters the user switched on.
 * <p>
 * A {@link Specification} is a small piece of a query. We collect one predicate per active filter and AND them
 * together, so "Comedy in Mumbai under ₹1,000" becomes
 * {@code WHERE lower(city) = 'mumbai' AND category = 'COMEDY' AND id IN (SELECT event_id FROM seats WHERE price <= 1000)}.
 * Filters that are null add nothing, so there is no need to write a separate query for every combination.
 */
public final class EventSpecifications {

    private EventSpecifications() {
    }

    public static Specification<Event> matching(EventFilter filter, Instant now) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (hasText(filter.city())) {
                predicates.add(cb.equal(cb.lower(root.get("city")), filter.city().trim().toLowerCase(Locale.ROOT)));
            }
            if (filter.category() != null) {
                predicates.add(cb.equal(root.get("category"), filter.category()));
            }
            if (hasText(filter.query())) {
                String pattern = "%" + escapeLike(filter.query().trim().toLowerCase(Locale.ROOT)) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("title")), pattern, '\\'),
                        cb.like(cb.lower(root.get("venue")), pattern, '\\'),
                        cb.like(cb.lower(root.get("city")), pattern, '\\')));
            }

            // Past events are hidden unless the caller explicitly asks for an earlier start.
            Instant from = filter.from() != null ? filter.from() : now;
            predicates.add(cb.greaterThanOrEqualTo(root.get("eventDate"), from));
            if (filter.to() != null) {
                predicates.add(cb.lessThan(root.get("eventDate"), filter.to()));
            }

            if (filter.maxPrice() != null) {
                // "Starting price <= X" is the same as "at least one seat costs <= X".
                Subquery<UUID> cheapSeats = query.subquery(UUID.class);
                Root<Seat> seat = cheapSeats.from(Seat.class);
                cheapSeats.select(seat.get("eventId")).where(cb.lessThanOrEqualTo(seat.get("price"), filter.maxPrice()));
                predicates.add(root.get("id").in(cheapSeats));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** Stops a search for "50%" from treating % as a wildcard. */
    static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}

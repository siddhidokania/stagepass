package com.stagepass.repository;

import com.stagepass.model.WishlistItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface WishlistRepository extends JpaRepository<WishlistItem, WishlistItem.Key> {

    @Query("select w.id.eventId from WishlistItem w where w.id.userId = :userId order by w.createdAt desc")
    List<UUID> findEventIdsByUserId(@Param("userId") UUID userId);

    /**
     * Adds the row only if it isn't there yet. Doing it in one SQL statement (instead of "check, then insert")
     * means two quick taps on the heart can never collide on the primary key.
     */
    @Modifying
    @Query(value = "INSERT INTO wishlist_items (user_id, event_id, created_at) VALUES (:userId, :eventId, :now) "
            + "ON CONFLICT (user_id, event_id) DO NOTHING", nativeQuery = true)
    int addIfAbsent(@Param("userId") UUID userId, @Param("eventId") UUID eventId, @Param("now") Instant now);

    @Modifying
    @Query("delete from WishlistItem w where w.id.userId = :userId and w.id.eventId = :eventId")
    int remove(@Param("userId") UUID userId, @Param("eventId") UUID eventId);

    /** "How many people are interested?" for a page of events, in one grouped query. */
    @Query("select w.id.eventId as eventId, count(w) as count from WishlistItem w "
            + "where w.id.eventId in :eventIds group by w.id.eventId")
    List<EventCount> countByEventIds(@Param("eventIds") Collection<UUID> eventIds);

    interface EventCount {
        UUID getEventId();

        long getCount();
    }
}

package com.stagepass.repository;

import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface SeatRepository extends JpaRepository<Seat, UUID> {

    List<Seat> findByEventIdOrderByRowLabelAscSeatNumberAsc(UUID eventId);

    List<Seat> findByEventIdAndIdIn(UUID eventId, Collection<UUID> ids);

    List<Seat> findByEventIdAndStatus(UUID eventId, SeatStatus status);

    long countByEventIdAndStatus(UUID eventId, SeatStatus status);

    @Query("""
            select s.eventId as eventId,
                   count(s) as totalSeats,
                   sum(case when s.status = :available then 1 else 0 end) as availableSeats,
                   min(s.price) as minPrice
            from Seat s
            where s.eventId in :eventIds
            group by s.eventId
            """)
    List<EventSeatStats> aggregateStats(@Param("eventIds") Collection<UUID> eventIds,
                                       @Param("available") SeatStatus available);
}

package com.stagepass.repository;

import com.stagepass.model.Event;
import com.stagepass.model.EventCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface EventRepository extends JpaRepository<Event, UUID>, JpaSpecificationExecutor<Event> {

    List<Event> findAllByOrderByEventDateAsc();

    boolean existsByTitle(String title);

    @Query("select e.city as value, count(e) as count from Event e where e.eventDate >= :from "
            + "group by e.city order by count(e) desc, e.city")
    List<ValueCount> countUpcomingByCity(@Param("from") Instant from);

    @Query("select e.category as category, count(e) as count from Event e where e.eventDate >= :from "
            + "group by e.category order by count(e) desc")
    List<CategoryCount> countUpcomingByCategory(@Param("from") Instant from);

    interface ValueCount {
        String getValue();

        long getCount();
    }

    interface CategoryCount {
        EventCategory getCategory();

        long getCount();
    }
}

package com.stagepass.service;

import com.stagepass.config.StagePassProperties;
import com.stagepass.model.Event;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.model.SeatTier;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

final class TestFixtures {

    static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private TestFixtures() {
    }

    static StagePassProperties properties() {
        return new StagePassProperties(
                new StagePassProperties.Cors(List.of("http://localhost:3000")),
                new StagePassProperties.Hold(300, 10),
                new StagePassProperties.Idempotency(24, 30),
                new StagePassProperties.RateLimit(true, 20),
                new StagePassProperties.Redis(false),
                new StagePassProperties.Seed(false));
    }

    static Event event(UUID id) {
        return Event.builder().id(id).title("Test Event").venue("Test Venue")
                .city("Delhi").category(com.stagepass.model.EventCategory.MUSIC)
                .eventDate(NOW.plusSeconds(86_400)).bannerGradient("linear-gradient(#000,#fff)")
                .createdAt(NOW).build();
    }

    static Seat seat(UUID eventId, String row, int number, SeatStatus status) {
        return Seat.builder().id(UUID.randomUUID()).eventId(eventId).rowLabel(row).seatNumber(number)
                .tier(SeatTier.GOLD).price(new BigDecimal("1500.00")).status(status).version(0).build();
    }
}

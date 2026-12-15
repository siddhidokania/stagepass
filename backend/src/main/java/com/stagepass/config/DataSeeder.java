package com.stagepass.config;

import com.stagepass.model.Event;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.model.SeatTier;
import com.stagepass.repository.EventRepository;
import com.stagepass.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/** Seeds three live events with 60 seats each (rows A–E × 12) on first boot. */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {

    public static final List<String> ROWS = List.of("A", "B", "C", "D", "E");
    public static final int SEATS_PER_ROW = 12;
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final EventRepository eventRepository;
    private final SeatRepository seatRepository;
    private final StagePassProperties properties;
    private final Clock clock;

    @Override
    @Transactional
    public void run(String... args) {
        if (!properties.seed().enabled()) {
            return;
        }
        if (eventRepository.count() > 0) {
            log.info("Events already present; skipping seed data");
            return;
        }

        List<Event> events = List.of(
                event("Neon Skyline — Stadium World Tour",
                        "Jawaharlal Nehru Stadium, New Delhi",
                        21, LocalTime.of(19, 30),
                        "A two-hour, 360° stadium spectacle with a live orchestra, laser canopy and the year's "
                                + "biggest synth-pop anthems. Gates open 90 minutes before showtime.",
                        "linear-gradient(135deg, #10b981 0%, #0ea5e9 45%, #6366f1 100%)"),
                event("Midnight Mic — Stand-Up Comedy Special",
                        "NCPA Tata Theatre, Mumbai",
                        35, LocalTime.of(21, 0),
                        "Five headline comics, one unfiltered night. A late-night stand-up special recorded live "
                                + "for streaming. Strictly 18+.",
                        "linear-gradient(135deg, #f59e0b 0%, #ef4444 50%, #be185d 100%)"),
                event("Cyber Clash Esports Championship — Grand Finals",
                        "Bengaluru International Exhibition Centre",
                        49, LocalTime.of(17, 0),
                        "The top two teams battle best-of-five for the championship trophy, with live casting, "
                                + "a creator meet-and-greet and on-stage hardware showcases.",
                        "linear-gradient(135deg, #8b5cf6 0%, #d946ef 50%, #22d3ee 100%)")
        );
        eventRepository.saveAll(events);

        List<Seat> seats = new ArrayList<>();
        for (Event event : events) {
            for (String row : ROWS) {
                for (int number = 1; number <= SEATS_PER_ROW; number++) {
                    seats.add(Seat.builder()
                            .eventId(event.getId())
                            .rowLabel(row)
                            .seatNumber(number)
                            .tier(tierFor(row))
                            .price(priceFor(row))
                            .status(SeatStatus.AVAILABLE)
                            .build());
                }
            }
        }
        seatRepository.saveAll(seats);
        log.info("Seeded {} events and {} seats", events.size(), seats.size());
    }

    public static SeatTier tierFor(String row) {
        return switch (row) {
            case "A" -> SeatTier.VIP;
            case "B", "C" -> SeatTier.GOLD;
            default -> SeatTier.SILVER;
        };
    }

    public static BigDecimal priceFor(String row) {
        return switch (tierFor(row)) {
            case VIP -> new BigDecimal("2500.00");
            case GOLD -> new BigDecimal("1500.00");
            case SILVER -> new BigDecimal("800.00");
        };
    }

    private Event event(String title, String venue, int daysFromNow, LocalTime time, String description, String gradient) {
        ZonedDateTime date = ZonedDateTime.ofInstant(Instant.now(clock).plus(Duration.ofDays(daysFromNow)), IST)
                .with(time).withSecond(0).withNano(0);
        return Event.builder()
                .title(title)
                .venue(venue)
                .eventDate(date.toInstant())
                .description(description)
                .bannerGradient(gradient)
                .build();
    }
}

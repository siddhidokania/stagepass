package com.stagepass.config;

import com.stagepass.model.Event;
import com.stagepass.model.EventCategory;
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
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds a small catalogue of fictional events across several cities and categories, each with 60 seats
 * (rows A–E × 12).
 * <p>
 * It adds any catalogue event whose title isn't in the database yet, so an existing database (like the live one)
 * picks up new events on the next deploy without touching events or bookings that are already there.
 */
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

    /** One catalogue entry. {@code priceScale} scales the standard VIP/Gold/Silver prices (1.0 = ₹2,500/1,500/800). */
    record SeedEvent(String title, String venue, String city, EventCategory category, int daysFromNow, LocalTime time,
                     double priceScale, String description, String gradient) {
    }

    static final List<SeedEvent> CATALOGUE = List.of(
            new SeedEvent("Neon Skyline — Stadium World Tour",
                    "Jawaharlal Nehru Stadium, New Delhi", "Delhi", EventCategory.MUSIC,
                    21, LocalTime.of(19, 30), 1.0,
                    "A two-hour, 360° stadium spectacle with a live orchestra, laser canopy and the year's "
                            + "biggest synth-pop anthems. Gates open 90 minutes before showtime.",
                    "linear-gradient(135deg, #10b981 0%, #0ea5e9 45%, #6366f1 100%)"),
            new SeedEvent("Midnight Mic — Stand-Up Comedy Special",
                    "NCPA Tata Theatre, Mumbai", "Mumbai", EventCategory.COMEDY,
                    35, LocalTime.of(21, 0), 1.0,
                    "Five headline comics, one unfiltered night. A late-night stand-up special recorded live "
                            + "for streaming. Strictly 18+.",
                    "linear-gradient(135deg, #f59e0b 0%, #ef4444 50%, #be185d 100%)"),
            new SeedEvent("Cyber Clash Esports Championship — Grand Finals",
                    "Bengaluru International Exhibition Centre", "Bengaluru", EventCategory.SPORTS,
                    49, LocalTime.of(17, 0), 1.0,
                    "The top two teams battle best-of-five for the championship trophy, with live casting, "
                            + "a creator meet-and-greet and on-stage hardware showcases.",
                    "linear-gradient(135deg, #8b5cf6 0%, #d946ef 50%, #22d3ee 100%)"),
            new SeedEvent("The Glass Orchard — A Play in Two Acts",
                    "Prithvi Theatre, Mumbai", "Mumbai", EventCategory.THEATRE,
                    12, LocalTime.of(19, 0), 0.6,
                    "Three siblings return to their late grandmother's orchard and find the past was never "
                            + "quite buried. An intimate family drama, performed in English. Runtime 2h 10m.",
                    "linear-gradient(135deg, #0f766e 0%, #65a30d 55%, #facc15 100%)"),
            new SeedEvent("Laugh Riot — Open Mic Night",
                    "Good Shepherd Auditorium, Bengaluru", "Bengaluru", EventCategory.COMEDY,
                    9, LocalTime.of(20, 0), 0.3,
                    "Twelve up-and-coming comics, five minutes each, one very honest crowd. A cheap, cheerful "
                            + "way to catch tomorrow's headliners first.",
                    "linear-gradient(135deg, #fb7185 0%, #f97316 50%, #fde047 100%)"),
            new SeedEvent("Sufi Nights Under the Stars",
                    "Shilpakala Vedika, Hyderabad", "Hyderabad", EventCategory.MUSIC,
                    16, LocalTime.of(19, 30), 0.8,
                    "An open-air evening of qawwali and Sufi classics with a twelve-piece ensemble, lanterns "
                            + "and a late-night chai bar.",
                    "linear-gradient(135deg, #1e3a8a 0%, #7c3aed 55%, #f472b6 100%)"),
            new SeedEvent("Street Football 5s — City Cup Finals",
                    "Shree Shiv Chhatrapati Sports Complex, Pune", "Pune", EventCategory.SPORTS,
                    27, LocalTime.of(16, 0), 0.4,
                    "Sixteen amateur five-a-side teams, one trophy. Watch the knockout rounds and final from the "
                            + "stands, with food trucks and a DJ between matches.",
                    "linear-gradient(135deg, #16a34a 0%, #0d9488 50%, #0284c7 100%)"),
            new SeedEvent("Clay & Chai — Beginner Pottery Workshop",
                    "India Habitat Centre, New Delhi", "Delhi", EventCategory.WORKSHOP,
                    6, LocalTime.of(11, 0), 0.5,
                    "A relaxed three-hour session on the wheel for complete beginners. All materials, firing and "
                            + "unlimited chai included; take your piece home two weeks later.",
                    "linear-gradient(135deg, #b45309 0%, #d97706 50%, #fcd34d 100%)"),
            new SeedEvent("Rang Manch — Hindi Theatre Festival",
                    "Rabindra Sadan, Kolkata", "Kolkata", EventCategory.THEATRE,
                    40, LocalTime.of(18, 30), 0.7,
                    "The festival's closing night: two short Hindi plays back to back, followed by a Q&A with "
                            + "the directors.",
                    "linear-gradient(135deg, #9f1239 0%, #c2410c 50%, #eab308 100%)")
    );

    @Override
    @Transactional
    public void run(String... args) {
        if (!properties.seed().enabled()) {
            return;
        }
        List<Event> created = new ArrayList<>();
        List<Seat> seats = new ArrayList<>();
        for (SeedEvent seed : CATALOGUE) {
            if (eventRepository.existsByTitle(seed.title())) {
                continue;
            }
            Event event = eventRepository.save(toEvent(seed));
            created.add(event);
            for (String row : ROWS) {
                for (int number = 1; number <= SEATS_PER_ROW; number++) {
                    seats.add(Seat.builder()
                            .eventId(event.getId())
                            .rowLabel(row)
                            .seatNumber(number)
                            .tier(tierFor(row))
                            .price(priceFor(row, seed.priceScale()))
                            .status(SeatStatus.AVAILABLE)
                            .build());
                }
            }
        }
        if (created.isEmpty()) {
            log.info("All seed events already present; nothing to add");
            return;
        }
        seatRepository.saveAll(seats);
        log.info("Seeded {} events and {} seats", created.size(), seats.size());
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

    /** The standard price scaled and rounded to the nearest ₹10, e.g. scale 0.3 makes Silver ₹240. */
    public static BigDecimal priceFor(String row, double scale) {
        return priceFor(row).multiply(BigDecimal.valueOf(scale))
                .divide(BigDecimal.TEN, 0, RoundingMode.HALF_UP)
                .multiply(BigDecimal.TEN)
                .setScale(2, RoundingMode.UNNECESSARY);
    }

    private Event toEvent(SeedEvent seed) {
        ZonedDateTime date = ZonedDateTime.ofInstant(Instant.now(clock).plus(Duration.ofDays(seed.daysFromNow())), IST)
                .with(seed.time()).withSecond(0).withNano(0);
        return Event.builder()
                .title(seed.title())
                .venue(seed.venue())
                .city(seed.city())
                .category(seed.category())
                .eventDate(date.toInstant())
                .description(seed.description())
                .bannerGradient(seed.gradient())
                .build();
    }
}

package com.stagepass.notification;

import com.stagepass.dto.BookingResponse;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.stream.Collectors;

/** Builds a minimal iCalendar (.ics) file so the show can be added to any calendar app in one tap. */
final class CalendarInvite {

    private static final DateTimeFormatter ICS = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);
    private static final Duration SHOW_LENGTH = Duration.ofHours(3);

    private CalendarInvite() {
    }

    static byte[] forBooking(BookingResponse b, String ticketUrl, Instant now) {
        String seats = b.seats().stream().map(s -> s.rowLabel() + s.seatNumber()).collect(Collectors.joining(", "));
        String ics = String.join("\r\n",
                "BEGIN:VCALENDAR",
                "VERSION:2.0",
                "PRODID:-//StagePass//Tickets//EN",
                "METHOD:PUBLISH",
                "BEGIN:VEVENT",
                "UID:" + b.bookingReference() + "@stagepass",
                "DTSTAMP:" + ICS.format(now),
                "DTSTART:" + ICS.format(b.eventDate()),
                "DTEND:" + ICS.format(b.eventDate().plus(SHOW_LENGTH)),
                "SUMMARY:" + escape(b.eventTitle()),
                "LOCATION:" + escape(b.venue()),
                "DESCRIPTION:" + escape("Booking " + b.bookingReference() + ". Seats " + seats + ". Ticket: " + ticketUrl),
                "URL:" + ticketUrl,
                "BEGIN:VALARM",
                "TRIGGER:-PT2H",
                "ACTION:DISPLAY",
                "DESCRIPTION:" + escape(b.eventTitle() + " starts in 2 hours"),
                "END:VALARM",
                "END:VEVENT",
                "END:VCALENDAR",
                "");
        return ics.getBytes(StandardCharsets.UTF_8);
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n");
    }
}

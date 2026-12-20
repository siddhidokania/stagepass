package com.stagepass.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stagepass.config.AsyncConfig;
import com.stagepass.dto.BookedSeat;
import com.stagepass.dto.BookingResponse;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.io.UnsupportedEncodingException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Transactional emails: a welcome email when an account is created, an e-ticket (inline QR code and a calendar
 * invite) for every confirmed booking, and a notice when a booking is cancelled.
 * <p>
 * Every method runs on the mail executor and never throws: a booking is already committed by the time its email is
 * sent, so a mail outage is logged and retried, never turned into a failed checkout.
 */
@Slf4j
@Service
public class EmailService {

    static final int MAX_ATTEMPTS = 3;
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Locale EN_IN = Locale.forLanguageTag("en-IN");
    private static final DateTimeFormatter SHOW_TIME =
            DateTimeFormatter.ofPattern("EEE, d MMM yyyy, h:mm a 'IST'", Locale.ENGLISH).withZone(IST);

    private final JavaMailSender mailSender;
    private final TemplateEngine templates;
    private final QrCodeGenerator qrCodes;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final boolean enabled;
    private final String from;
    private final String appUrl;
    private final long retryBackoffMillis;

    public EmailService(JavaMailSender mailSender, TemplateEngine templates, QrCodeGenerator qrCodes,
                        ObjectMapper objectMapper, Clock clock,
                        @Value("${stagepass.mail.enabled:true}") boolean enabled,
                        @Value("${stagepass.mail.from}") String from,
                        @Value("${stagepass.mail.app-url}") String appUrl,
                        @Value("${stagepass.mail.retry-backoff-ms:2000}") long retryBackoffMillis) {
        this.mailSender = mailSender;
        this.templates = templates;
        this.qrCodes = qrCodes;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.enabled = enabled;
        this.from = from;
        this.appUrl = appUrl.replaceAll("/+$", "");
        this.retryBackoffMillis = retryBackoffMillis;
    }

    @Async(AsyncConfig.MAIL_EXECUTOR)
    public void sendWelcome(String fullName, String email) {
        Context ctx = baseContext(fullName);
        ctx.setVariable("eventsUrl", appUrl + "/");
        ctx.setVariable("bookingsUrl", appUrl + "/my-bookings");
        send(email, "Welcome to StagePass, " + firstName(fullName) + "!", "mail/welcome", ctx, null);
    }

    @Async(AsyncConfig.MAIL_EXECUTOR)
    public void sendBookingConfirmed(BookingResponse booking) {
        String ticketUrl = ticketUrl(booking);
        Context ctx = bookingContext(booking, ticketUrl);
        byte[] qr = qrCodes.png(qrPayload(booking, ticketUrl), 360);
        byte[] ics = CalendarInvite.forBooking(booking, ticketUrl, Instant.now(clock));
        String subject = "Your tickets for " + booking.eventTitle() + " | " + booking.bookingReference();
        send(booking.userEmail(), subject, "mail/booking-confirmed", ctx, helper -> {
            helper.addInline("ticket-qr", new ByteArrayResource(qr), "image/png");
            helper.addAttachment("StagePass-" + booking.bookingReference() + ".ics", new ByteArrayResource(ics),
                    "text/calendar; charset=UTF-8; method=PUBLISH");
        });
    }

    @Async(AsyncConfig.MAIL_EXECUTOR)
    public void sendBookingCancelled(BookingResponse booking) {
        Context ctx = bookingContext(booking, ticketUrl(booking));
        ctx.setVariable("eventUrl", appUrl + "/events/" + booking.eventId());
        String subject = "Booking cancelled: " + booking.eventTitle() + " | " + booking.bookingReference();
        send(booking.userEmail(), subject, "mail/booking-cancelled", ctx, null);
    }

    /** Same JSON the web e-ticket encodes, so either QR code scans to the same ticket. */
    String qrPayload(BookingResponse booking, String ticketUrl) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ref", booking.bookingReference());
        payload.put("event", booking.eventId().toString());
        payload.put("seats", booking.seats().stream().map(s -> s.rowLabel() + s.seatNumber()).toList());
        payload.put("verify", ticketUrl);
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            return ticketUrl;
        }
    }

    private void send(String to, String subject, String template, Context ctx, Attachments attachments) {
        if (!enabled) {
            log.debug("Mail disabled; skipping '{}' to {}", subject, to);
            return;
        }
        String html = templates.process(template, ctx);
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                MimeMessage message = mailSender.createMimeMessage();
                MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
                helper.setFrom(parseFrom());
                helper.setTo(to);
                helper.setSubject(subject);
                helper.setText(toPlainText(html), html);
                if (attachments != null) {
                    attachments.add(helper);
                }
                mailSender.send(message);
                log.info("Sent '{}' to {}", subject, mask(to));
                return;
            } catch (MailException | MessagingException e) {
                if (attempt == MAX_ATTEMPTS) {
                    log.error("Giving up on '{}' to {} after {} attempts: {}", subject, mask(to), attempt, e.getMessage());
                    return;
                }
                log.warn("Sending '{}' to {} failed (attempt {}/{}): {}", subject, mask(to), attempt, MAX_ATTEMPTS,
                        e.getMessage());
                sleep(retryBackoffMillis * attempt);
            } catch (RuntimeException e) {
                log.error("Could not build '{}' for {}", subject, mask(to), e);
                return;
            }
        }
    }

    private InternetAddress parseFrom() throws MessagingException {
        InternetAddress[] parsed = InternetAddress.parse(from, false);
        if (parsed.length != 1) {
            throw new MessagingException("stagepass.mail.from must be one address: " + from);
        }
        InternetAddress address = parsed[0];
        if (address.getPersonal() != null) {
            try {
                return new InternetAddress(address.getAddress(), address.getPersonal(), "UTF-8");
            } catch (UnsupportedEncodingException e) {
                return address;
            }
        }
        return address;
    }

    private Context baseContext(String fullName) {
        Context ctx = new Context(EN_IN);
        ctx.setVariable("firstName", firstName(fullName));
        ctx.setVariable("appUrl", appUrl);
        ctx.setVariable("year", Instant.now(clock).atZone(IST).getYear());
        return ctx;
    }

    private Context bookingContext(BookingResponse b, String ticketUrl) {
        Context ctx = baseContext(b.userName());
        ctx.setVariable("booking", b);
        ctx.setVariable("ticketUrl", ticketUrl);
        ctx.setVariable("bookingsUrl", appUrl + "/my-bookings");
        ctx.setVariable("showTime", SHOW_TIME.format(b.eventDate()));
        ctx.setVariable("total", rupees(b.totalAmount()));
        boolean discounted = b.discountAmount() != null && b.discountAmount().signum() > 0;
        ctx.setVariable("discount", discounted ? "−" + rupees(b.discountAmount()) : null);
        ctx.setVariable("couponCode", b.couponCode());
        ctx.setVariable("seats", b.seats().stream().map(s -> new SeatLine(s.rowLabel() + s.seatNumber(),
                tierLabel(s), rupees(s.price()))).toList());
        ctx.setVariable("cancelledAt", b.cancelledAt() == null ? null : SHOW_TIME.format(b.cancelledAt()));
        return ctx;
    }

    private String ticketUrl(BookingResponse b) {
        return appUrl + "/bookings/" + b.bookingReference();
    }

    private static String tierLabel(BookedSeat s) {
        return switch (s.tier()) {
            case VIP -> "VIP";
            case GOLD -> "Gold";
            case SILVER -> "Silver";
        };
    }

    static String rupees(BigDecimal amount) {
        NumberFormat format = NumberFormat.getCurrencyInstance(EN_IN);
        format.setCurrency(java.util.Currency.getInstance("INR"));
        format.setMaximumFractionDigits(0);
        return format.format(amount);
    }

    static String firstName(String fullName) {
        String trimmed = fullName == null ? "" : fullName.trim();
        int space = trimmed.indexOf(' ');
        return space > 0 ? trimmed.substring(0, space) : trimmed;
    }

    /** a****@example.com: enough to debug delivery without writing full addresses to the logs. */
    static String mask(String email) {
        int at = email.indexOf('@');
        return at <= 1 ? "***" + email.substring(Math.max(at, 0)) : email.charAt(0) + "****" + email.substring(at);
    }

    /** Plain-text alternative for clients that do not render HTML. */
    static String toPlainText(String html) {
        return html.replaceAll("(?is)<(style|head)[^>]*>.*?</\\1>", "")
                .replaceAll("(?i)<br\\s*/?>|</(p|div|tr|h[1-6]|li)>", "\n")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n\\s*\\n\\s*\\n+", "\n\n")
                .trim();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public record SeatLine(String label, String tier, String price) {
    }

    @FunctionalInterface
    private interface Attachments {
        void add(MimeMessageHelper helper) throws MessagingException;
    }
}

package com.stagepass.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stagepass.dto.BookedSeat;
import com.stagepass.dto.BookingResponse;
import com.stagepass.model.BookingStatus;
import com.stagepass.model.SeatTier;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    private JavaMailSender sender;
    private EmailService service;

    @BeforeEach
    void setUp() {
        sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(inv -> new JavaMailSenderImpl().createMimeMessage());
        service = newService(true);
    }

    @Test
    void welcomeEmailGreetsTheUserByFirstName() throws Exception {
        service.sendWelcome("Asha Rao", "asha@example.com");

        MimeMessage message = sent();
        assertThat(message.getSubject()).isEqualTo("Welcome to StagePass, Asha!");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("asha@example.com");
        assertThat(message.getFrom()[0].toString()).contains("tickets@stagepass.local");
        String html = textParts(message).stream().filter(t -> t.contains("<html")).findFirst().orElseThrow();
        assertThat(html).contains("Welcome, <span>Asha</span>!").contains("http://localhost:3000/my-bookings");
    }

    @Test
    void bookingEmailCarriesTheTicketQrCodeAndACalendarInvite() throws Exception {
        service.sendBookingConfirmed(booking(BookingStatus.CONFIRMED));

        MimeMessage message = sent();
        assertThat(message.getSubject()).isEqualTo("Your tickets for Neon Skyline | SP-ABC123");
        List<Part> parts = allParts(message);
        assertThat(parts).anySatisfy(p -> {
            assertThat(p.getContentType()).startsWith("image/png");
            assertThat(((BodyPart) p).getHeader("Content-ID")[0]).isEqualTo("<ticket-qr>");
        });
        assertThat(parts).anySatisfy(p -> {
            assertThat(p.getFileName()).isEqualTo("StagePass-SP-ABC123.ics");
            assertThat(read(p)).contains("DTSTART:20270104T140000Z").contains("SUMMARY:Neon Skyline");
        });
        String html = textParts(message).stream().filter(t -> t.contains("<html")).findFirst().orElseThrow();
        assertThat(html).contains("SP-ABC123").contains("A1").contains("B2").contains("Mon, 4 Jan 2027, 7:30").contains("IST")
                .contains("cid:ticket-qr").contains("http://localhost:3000/bookings/SP-ABC123");
    }

    @Test
    void cancellationEmailListsTheReleasedSeats() throws Exception {
        service.sendBookingCancelled(booking(BookingStatus.CANCELLED));

        MimeMessage message = sent();
        assertThat(message.getSubject()).isEqualTo("Booking cancelled: Neon Skyline | SP-ABC123");
        String text = textParts(message).stream().filter(t -> !t.contains("<html")).findFirst().orElseThrow();
        assertThat(text).contains("A1, B2").contains("no longer valid");
    }

    @Test
    void failedSendsAreRetriedThenGivenUpWithoutThrowing() {
        doThrow(new MailSendException("SMTP down")).when(sender).send(any(MimeMessage.class));

        service.sendWelcome("Asha Rao", "asha@example.com");

        verify(sender, times(EmailService.MAX_ATTEMPTS)).send(any(MimeMessage.class));
    }

    @Test
    void disabledMailSendsNothing() {
        newService(false).sendWelcome("Asha Rao", "asha@example.com");
        verify(sender, never()).send(any(MimeMessage.class));
    }

    @Test
    void qrPayloadMatchesTheWebTicket() {
        String payload = service.qrPayload(booking(BookingStatus.CONFIRMED), "http://localhost:3000/bookings/SP-ABC123");
        assertThat(payload).startsWith("{\"ref\":\"SP-ABC123\",\"event\":")
                .contains("\"seats\":[\"A1\",\"B2\"]").contains("\"verify\":\"http://localhost:3000/bookings/SP-ABC123\"");
    }

    @Test
    void helpers() {
        assertThat(EmailService.mask("asha@example.com")).isEqualTo("a****@example.com");
        assertThat(EmailService.rupees(new BigDecimal("4000.00"))).contains("4,000").doesNotContain(".00");
        assertThat(EmailService.firstName("  Asha  Rao ")).isEqualTo("Asha");
    }

    private EmailService newService(boolean enabled) {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return new EmailService(sender, engine, new QrCodeGenerator(), new ObjectMapper(),
                Clock.fixed(NOW, ZoneOffset.UTC), enabled, "StagePass Tickets <tickets@stagepass.local>",
                "http://localhost:3000/", 1);
    }

    private MimeMessage sent() throws Exception {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(captor.capture());
        MimeMessage message = captor.getValue();
        message.saveChanges(); // JavaMail fills in part content types only when a message is saved/sent
        return message;
    }

    private static BookingResponse booking(BookingStatus status) {
        return new BookingResponse(UUID.randomUUID(), "SP-ABC123", status, UUID.randomUUID(), "Neon Skyline",
                "JLN Stadium, New Delhi", Instant.parse("2027-01-04T14:00:00Z"), "linear-gradient(#000,#fff)",
                List.of(new BookedSeat(UUID.randomUUID(), "A", 1, SeatTier.VIP, new BigDecimal("2500.00")),
                        new BookedSeat(UUID.randomUUID(), "B", 2, SeatTier.GOLD, new BigDecimal("1500.00"))),
                new BigDecimal("4000.00"), BigDecimal.ZERO, null, new BigDecimal("4000.00"), "INR", "Asha Rao", "asha@example.com", NOW,
                status == BookingStatus.CANCELLED ? NOW : null, status == BookingStatus.CONFIRMED);
    }

    private static List<Part> allParts(Part part) throws Exception {
        List<Part> parts = new ArrayList<>();
        parts.add(part);
        if (part.getContent() instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                parts.addAll(allParts(multipart.getBodyPart(i)));
            }
        }
        return parts;
    }

    private static List<String> textParts(MimeMessage message) throws Exception {
        List<String> texts = new ArrayList<>();
        for (Part p : allParts(message)) {
            if ((p.isMimeType("text/plain") || p.isMimeType("text/html")) && p.getContent() instanceof String) {
                texts.add((String) p.getContent());
            }
        }
        return texts;
    }

    private static String read(Part part) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        part.getDataHandler().writeTo(out);
        return out.toString(StandardCharsets.UTF_8);
    }
}

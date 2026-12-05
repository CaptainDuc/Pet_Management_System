package com.petcare.notification;

import com.petcare.notification.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"spring.rabbitmq.listener.simple.auto-startup=false", "management.health.rabbit.enabled=false"})
class NotificationFlowTest {
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    static { DB.start(); }
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DB::getJdbcUrl);
        properties.add("spring.datasource.username", DB::getUsername);
        properties.add("spring.datasource.password", DB::getPassword);
    }
    @Autowired NotificationService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @MockBean BookingReminderClient reminders;
    @MockBean JavaMailSender mail;
    @MockBean ReminderEmailDispatcher scheduledDispatcher;

    private Map<String, Object> data(UUID user, UUID booking, UUID revision, int minutes) {
        return Map.of("customerId", user, "bookingId", booking, "customerEmail", "test@petcare.invalid",
                "startTime", Instant.now().plusSeconds(7200).toString(), "reminderRevision", revision,
                "reminderMinutes", minutes, "serviceNames", java.util.List.of("Tắm vệ sinh"));
    }
    private Map<String, Object> event(String type, Map<String, Object> data) {
        return Map.of("eventId", UUID.randomUUID(), "eventType", type, "data", data);
    }

    @Test void inboxOwnershipReadStateAndStoredMetadataUseRealPostgres() {
        UUID user = UUID.randomUUID(), booking = UUID.randomUUID(), revision = UUID.randomUUID();
        when(reminders.isCurrent(any(), any(), any())).thenReturn(true);
        var event = event("booking.reminder-1h", data(user, booking, revision, 60));
        service.handleBookingEvent(event); service.handleBookingEvent(event);
        var page = service.list(user, 0, 20);
        assertThat(page.content()).hasSize(1);
        var notification = page.content().getFirst();
        assertThat(notification.appointmentId()).isEqualTo(booking);
        assertThat(service.unreadCount(user)).isEqualTo(1);
        assertThatThrownBy(() -> service.markRead(UUID.randomUUID(), notification.id()))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(service.markRead(user, notification.id()).isRead()).isTrue();
        service.markRead(user, notification.id());
        assertThat(service.unreadCount(user)).isZero();
        assertThat(jdbc.queryForObject("select data->>'reminderRevision' from notifications where id=?", String.class, notification.id()))
                .isEqualTo(revision.toString());
        service.handleBookingEvent(event("booking.confirmed", data(user, booking, revision, 60)));
        assertThat(service.markAllRead(user)).isEqualTo(1);
        assertThat(service.unreadCount(user)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification_deliveries where notification_id=?", Integer.class, notification.id())).isZero();
    }

    @Test void changingScheduleHidesOldReminderStopsEmailAndPreservesNewReminderWhenEventsArriveLate() {
        UUID user = UUID.randomUUID(), booking = UUID.randomUUID(), old = UUID.randomUUID(), next = UUID.randomUUID();
        when(reminders.isCurrent(any(), any(), any())).thenReturn(true);
        var oldData = data(user, booking, old, 1440);
        service.handleBookingEvent(event("booking.reminder-24h", oldData));
        UUID oldNotification = service.list(user, 0, 20).content().getFirst().id();
        when(reminders.state(booking)).thenReturn(new BookingReminderClient.State(user, "CONFIRMED",
                Instant.parse(oldData.get("startTime").toString()), next, false));
        var nextData = data(user, booking, next, 60);
        service.handleBookingEvent(event("booking.reminder-1h", nextData));
        service.handleBookingEvent(event("booking.rescheduled", nextData));
        assertThat(jdbc.queryForObject("select status from notifications where id=?", String.class, oldNotification)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("select status from notification_deliveries where notification_id=?", String.class, oldNotification)).isEqualTo("DEAD_LETTERED");
        assertThat(service.list(user, 0, 20).content()).anyMatch(item -> item.type().equals("booking.reminder-1h"));
        when(reminders.isCurrent(eq(booking), eq(user), any())).thenReturn(false);
        service.handleBookingEvent(event("booking.reminder-24h", oldData));
        assertThat(service.list(user, 0, 20).content()).noneMatch(item -> item.type().equals("booking.reminder-24h"));
        service.handleBookingEvent(event("booking.cancelled", nextData));
        assertThat(service.list(user, 0, 20).content()).noneMatch(item -> item.type().startsWith("booking.reminder-"));
        verifyNoInteractions(mail);
    }

    @Test void emailRechecksCurrentScheduleAndNeverSendsStaleReminder() {
        UUID user = UUID.randomUUID(), booking = UUID.randomUUID(), revision = UUID.randomUUID();
        when(reminders.isCurrent(any(), any(), any())).thenReturn(true);
        service.handleBookingEvent(event("booking.reminder-24h", data(user, booking, revision, 1440)));
        UUID notification = service.list(user, 0, 20).content().getFirst().id();
        when(reminders.isCurrent(any(), any(), any())).thenReturn(false);
        var dispatcher = new ReminderEmailDispatcher(jdbc, mail, reminders);
        new TransactionTemplate(transactions).executeWithoutResult(status -> dispatcher.sendNext());
        verifyNoInteractions(mail);
        assertThat(jdbc.queryForObject("select status from notifications where id=?", String.class, notification)).isEqualTo("CANCELLED");
        when(reminders.isCurrent(any(), any(), any())).thenReturn(true);
        service.handleBookingEvent(event("booking.reminder-24h", data(user, booking, UUID.randomUUID(), 1440)));
        org.springframework.test.util.ReflectionTestUtils.setField(dispatcher, "from", "test@petcare.invalid");
        new TransactionTemplate(transactions).executeWithoutResult(status -> dispatcher.sendNext());
        verify(mail).send(any(SimpleMailMessage.class));
    }

    @Test void unavailableCoreRollsBackInboxSoSameReminderCanBeRetried() {
        UUID user = UUID.randomUUID(), booking = UUID.randomUUID(), revision = UUID.randomUUID();
        var event = event("booking.reminder-1h", data(user, booking, revision, 60));
        when(reminders.isCurrent(any(), any(), any())).thenThrow(new org.springframework.web.client.RestClientException("Unavailable"));
        assertThatThrownBy(() -> service.handleBookingEvent(event)).isInstanceOf(org.springframework.web.client.RestClientException.class);
        assertThat(service.list(user, 0, 20).content()).isEmpty();
        doReturn(true).when(reminders).isCurrent(any(), any(), any());
        service.handleBookingEvent(event);
        assertThat(service.list(user, 0, 20).content()).hasSize(1);
    }

    @Test void emailWaitsForCoreRecoveryInsteadOfSendingWithoutValidation() {
        UUID user = UUID.randomUUID(), booking = UUID.randomUUID(), revision = UUID.randomUUID();
        when(reminders.isCurrent(any(), any(), any())).thenReturn(true);
        service.handleBookingEvent(event("booking.reminder-24h", data(user, booking, revision, 1440)));
        UUID notification = service.list(user, 0, 20).content().getFirst().id();
        when(reminders.isCurrent(any(), any(), any())).thenThrow(new org.springframework.web.client.RestClientException("Unavailable"));
        var dispatcher = new ReminderEmailDispatcher(jdbc, mail, reminders);
        new TransactionTemplate(transactions).executeWithoutResult(status -> dispatcher.sendNext());
        verifyNoInteractions(mail);
        assertThat(jdbc.queryForObject("select status from notification_deliveries where notification_id=?", String.class, notification)).isEqualTo("FAILED");
        doReturn(true).when(reminders).isCurrent(any(), any(), any());
        jdbc.update("update notification_deliveries set next_attempt_at=now() where notification_id=?", notification);
        org.springframework.test.util.ReflectionTestUtils.setField(dispatcher, "from", "test@petcare.invalid");
        new TransactionTemplate(transactions).executeWithoutResult(status -> dispatcher.sendNext());
        verify(mail).send(any(SimpleMailMessage.class));
    }
}

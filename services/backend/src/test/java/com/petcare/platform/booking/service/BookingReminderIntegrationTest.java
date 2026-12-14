package com.petcare.platform.booking.service;

import com.petcare.platform.integration.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BookingReminderIntegrationTest extends IntegrationTestBase {
    @Autowired BookingReminderScheduler scheduler;
    @Value("${app.internal.api-key:petcare_internal_dev_key}") String internalKey;

    @Test
    void remindersAreDeduplicatedAndMovingBackToOriginalTimeCreatesANewRevision() {
        Scenario s = newScenario("STAFF");
        UUID booking = idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), s.slotIds().getFirst())));
        assignReserved(booking, s.admin());
        Instant start = jdbc.queryForObject("select start_time from time_slots where id=?", java.sql.Timestamp.class,
                s.slotIds().getFirst()).toInstant();
        UUID revision = jdbc.queryForObject("select reminder_revision from bookings where id=?", UUID.class, booking);
        scheduler.dispatchDueReminders(start.minusSeconds(7200));
        scheduler.dispatchDueReminders(start.minusSeconds(7200));
        assertThat(count(booking, 1440, revision)).isEqualTo(1);
        scheduler.dispatchDueReminders(start.minusSeconds(3600));
        scheduler.dispatchDueReminders(start.minusSeconds(1));
        assertThat(count(booking, 60, revision)).isEqualTo(1);

        String item = json(send(HttpMethod.GET, "/api/v1/bookings/" + booking, s.customer().token(), null))
                .at("/data/items/0/id").asText();
        String path = "/api/v1/bookings/" + booking + "/items/" + item + "/reschedule";
        for (int move = 0; move < 2; move++) {
            assertThat(send(HttpMethod.POST, path, s.admin().token(), Map.of(
                    "expectedSlotId", s.slotIds().get(move), "timeSlotId", s.slotIds().get(1 - move))).getStatusCode())
                    .isEqualTo(HttpStatus.OK);
        }
        UUID next = jdbc.queryForObject("select reminder_revision from bookings where id=?", UUID.class, booking);
        assertThat(next).isNotEqualTo(revision);
        scheduler.dispatchDueReminders(start.minusSeconds(7200));
        assertThat(count(booking, 1440, next)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from outbox_events where aggregate_id=? and event_type like 'booking.reminder-%'",
                Integer.class, booking)).isEqualTo(3);
        assertThat(send(HttpMethod.POST, "/api/v1/bookings/" + booking + "/cancel", s.admin().token(), Map.of("reason", "Test"))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        scheduler.dispatchDueReminders(start.minusSeconds(1800));
        assertThat(count(booking, 60, next)).isZero();
    }

    @Test
    void internalSnapshotIsProtectedAndCheckedInBookingsAreNotReminded() {
        Scenario s = newScenario("STAFF");
        UUID booking = idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), s.slotIds().getFirst())));
        assignReserved(booking, s.admin());
        String path = "/api/v1/internal/bookings/" + booking + "/reminder-state";
        assertThat(send(HttpMethod.GET, path, s.customer().token(), null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        var headers = new HttpHeaders(); headers.set("X-Internal-Key", internalKey);
        var snapshot = rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(snapshot.getStatusCode()).isEqualTo(HttpStatus.OK);
        try {
            var state = new com.fasterxml.jackson.databind.ObjectMapper().readTree(snapshot.getBody());
            assertThat(state.path("customerId").asText()).isEqualTo(s.customer().id().toString());
            assertThat(state.path("reminderRevision").asText()).isNotBlank();
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new AssertionError(e); }
        jdbc.update("update booking_items set checked_in_at=now() where booking_id=?", booking);
        Instant start = jdbc.queryForObject("select start_time from time_slots where id=?", java.sql.Timestamp.class,
                s.slotIds().getFirst()).toInstant();
        scheduler.dispatchDueReminders(start.minusSeconds(1800));
        assertThat(jdbc.queryForObject("select count(*) from booking_reminder_dispatches where booking_id=?", Integer.class, booking)).isZero();
    }

    private int count(UUID booking, int minutes, UUID revision) {
        return jdbc.queryForObject("select count(*) from booking_reminder_dispatches where booking_id=? and reminder_minutes=? and reminder_revision=?",
                Integer.class, booking, minutes, revision);
    }
}

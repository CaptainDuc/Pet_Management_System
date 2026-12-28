package com.petcare.platform.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AppointmentLifecycleTest extends IntegrationTestBase {
    @org.springframework.beans.factory.annotation.Value("${app.internal.api-key:petcare_internal_dev_key}")
    private String internalKey;
    @org.springframework.boot.test.mock.mockito.SpyBean
    private java.time.Clock clinicClock;

    private void atHour(Scenario s, int hour) {
        var zone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        var now = java.time.LocalDate.now(zone).atTime(hour, 30).atZone(zone).toInstant();
        org.mockito.Mockito.doReturn(now).when(clinicClock).instant();
        jdbc.update("update time_slots set start_time=?,end_time=? where id=?",
                java.sql.Timestamp.from(now.plusSeconds(3600)), java.sql.Timestamp.from(now.plusSeconds(5400)),
                s.slotIds().getFirst());
    }

    private UUID reserve(Scenario s) {
        UUID booking = idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), s.slotIds().getFirst())));
        assignReserved(booking, s.admin());
        return booking;
    }

    private String itemPath(Scenario s, UUID booking) {
        var response = send(HttpMethod.GET, "/api/v1/bookings/" + booking, s.customer().token(), null);
        return "/api/v1/bookings/queue/" + booking + "/" + json(response).at("/data/items/0/id").asText();
    }

    @Test
    void assignedCareStaffChecksInStartsAndCompletesWithoutUsingMedicalTools() {
        Scenario s = newScenario("STAFF");
        UUID booking = reserve(s);
        String item = itemPath(s, booking);
        String path = "/api/v1/bookings/" + booking;
        jdbc.update("update time_slots set start_time=now()-interval '1 minute',end_time=now()+interval '29 minutes' where id=?",
                s.slotIds().getFirst());
        assertThat(send(HttpMethod.POST, path + "/start", s.staffUser().token(), null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(send(HttpMethod.POST, item + "/complete", s.staffUser().token(), null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(send(HttpMethod.POST, item + "/start", s.customer().token(), null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        var stranger = newUser("STAFF");
        assertThat(send(HttpMethod.POST, item + "/start", stranger.token(), null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(send(HttpMethod.POST, path + "/start", stranger.token(), null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(send(HttpMethod.POST, item + "/check-in", s.admin().token(), Map.of("slotId", s.slotIds().getFirst()))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(send(HttpMethod.POST, path + "/start", s.staffUser().token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(json(send(HttpMethod.GET, path, s.customer().token(), null)).at("/data/status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(send(HttpMethod.POST, item + "/complete", s.staffUser().token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(send(HttpMethod.POST, item + "/complete", s.staffUser().token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        var result = json(send(HttpMethod.GET, path, s.customer().token(), null)).path("data");
        assertThat(result.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(result.at("/items/0/status").asText()).isEqualTo("COMPLETED");
        assertThat(result.path("paymentStatus").asText()).isEqualTo("UNPAID");
        assertThat(send(HttpMethod.POST, path + "/cancel", s.customer().token(), Map.of("reason", "Too late"))
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void noShowReleasesEveryReservedSlotWithoutChangingPayment(boolean paid) {
        Scenario s = newScenario("STAFF");
        jdbc.update("update services set duration_minutes=90 where id=?", s.serviceId());
        UUID booking = reserve(s);
        String path = "/api/v1/bookings/" + booking;
        if (paid) assertThat(send(HttpMethod.POST, path + "/mark-paid", s.admin().token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        jdbc.update("update time_slots set start_time=now()-interval '1 minute',end_time=now()+interval '29 minutes' where id=?",
                s.slotIds().getFirst());
        String noShow = "/api/v1/bookings/queue/" + booking + "/no-show";
        assertThat(send(HttpMethod.POST, noShow, s.customer().token(), null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        var marked = send(HttpMethod.POST, noShow, s.admin().token(), null);
        assertThat(marked.getStatusCode()).as(marked.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(marked).at("/data/status").asText()).isEqualTo("NO_SHOW");
        assertThat(json(marked).at("/data/paymentStatus").asText()).isEqualTo(paid ? "PAID" : "UNPAID");
        assertThat(jdbc.queryForObject("select count(*) from time_slots where schedule_id=(select schedule_id from time_slots where id=?) and is_booked",
                Integer.class, s.slotIds().getFirst())).isZero();
        assertThat(send(HttpMethod.POST, noShow, s.admin().token(), null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        if (!paid) assertThat(send(HttpMethod.POST, path + "/mark-paid", s.admin().token(), null).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        var headers = new org.springframework.http.HttpHeaders();
        headers.set("X-Internal-Key", internalKey);
        assertThat(rest.exchange("/api/v1/internal/bookings/" + booking + "/payable", HttpMethod.GET,
                new org.springframework.http.HttpEntity<>(headers), String.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void checkedInCustomerMustContactReceptionForCancellationEvenBeforeCutoff() {
        Scenario s = newScenario("STAFF");
        UUID booking = reserve(s);
        String item = itemPath(s, booking);
        atHour(s, 9);
        assertThat(send(HttpMethod.POST, item + "/check-in", s.admin().token(), Map.of("slotId", s.slotIds().getFirst()))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(send(HttpMethod.POST, "/api/v1/bookings/" + booking + "/cancel", s.customer().token(), Map.of("reason", "Already arrived"))
                .getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(jdbc.queryForObject("select is_booked from time_slots where id=?", Boolean.class, s.slotIds().getFirst())).isTrue();
    }

    @Test
    void receptionRejectsNextDaySlotAcrossMidnight() {
        Scenario s = newScenario("STAFF");
        UUID booking = reserve(s);
        String item = itemPath(s, booking);
        atHour(s, 23);
        assertThat(send(HttpMethod.POST, item + "/check-in", s.admin().token(), Map.of("slotId", s.slotIds().getFirst()))
                .getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(jdbc.queryForObject("select checked_in_at is null from booking_items where booking_id=?",
                Boolean.class, booking)).isTrue();
    }
}

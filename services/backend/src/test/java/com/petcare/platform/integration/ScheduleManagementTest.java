package com.petcare.platform.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduleManagementTest extends IntegrationTestBase {
    private UUID shift(Scenario s) {
        return jdbc.queryForObject("select schedule_id from time_slots where id=?", UUID.class, s.slotIds().getFirst());
    }

    @Test
    void managerCanEditEmptyShiftWithoutReopeningDayOffAndInvalidHoursLeaveSlotsIntact() {
        Scenario s = newScenario("STAFF");
        UUID id = shift(s);
        String path = "/api/v1/schedules/" + id;
        var hours = Map.of("startTime", "09:00", "endTime", "11:30", "slotDurationMinutes", 15);
        assertThat(send(HttpMethod.PUT, path, s.customer().token(), hours).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(send(HttpMethod.PUT, path, s.staffUser().token(), hours).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(send(HttpMethod.PATCH, path + "/availability", s.admin().token(), Map.of("available", false))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        var edited = send(HttpMethod.PUT, path, s.admin().token(), hours);
        assertThat(edited.getStatusCode()).as(edited.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(edited).at("/data/isAvailable").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from time_slots where schedule_id=?", Integer.class, id)).isEqualTo(10);
        assertThat(jdbc.queryForObject("select min(start_time) at time zone 'Asia/Ho_Chi_Minh' from time_slots where schedule_id=?",
                java.sql.Timestamp.class, id).toLocalDateTime().toLocalTime()).isEqualTo(java.time.LocalTime.of(9, 0));
        var before = jdbc.queryForList("select id from time_slots where schedule_id=? order by id", UUID.class, id);
        for (var invalid : java.util.List.of(
                Map.of("startTime", "11:30", "endTime", "09:00", "slotDurationMinutes", 15),
                Map.of("startTime", "09:00", "endTime", "09:45", "slotDurationMinutes", 30))) {
            assertThat(send(HttpMethod.PUT, path, s.admin().token(), invalid).getStatusCode())
                    .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        }
        assertThat(send(HttpMethod.PUT, path, s.admin().token(),
                Map.of("startTime", "09:00", "endTime", "11:30", "slotDurationMinutes", 0)).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(jdbc.queryForList("select id from time_slots where schedule_id=? order by id", UUID.class, id)).isEqualTo(before);
        assertThat(send(HttpMethod.PATCH, path + "/availability", s.admin().token(), Map.of("available", true))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(availableSlotIds(s)).hasSize(9);
        assertThat(send(HttpMethod.DELETE, path, s.admin().token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(availableSlotIds(s)).isEmpty();
    }

    @Test
    void bookedAndCancelledHistoryCannotBeDeletedOrRebuilt() {
        Scenario s = newScenario("STAFF");
        UUID id = shift(s);
        UUID booking = idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), s.slotIds().getFirst())));
        String path = "/api/v1/schedules/" + id;
        assertThat(send(HttpMethod.PATCH, path + "/availability", s.admin().token(), Map.of("available", false))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(availableSlotIds(s)).isEmpty();
        assertThat(json(send(HttpMethod.GET, "/api/v1/bookings/by-shift/" + id, s.admin().token(), null)).path("data")).hasSize(1);
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThat(send(HttpMethod.PUT, path, s.admin().token(),
                    Map.of("startTime", "09:00", "endTime", "11:30", "slotDurationMinutes", 15)).getStatusCode())
                    .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(send(HttpMethod.DELETE, path, s.admin().token(), null).getStatusCode())
                    .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(jdbc.queryForList("select id from time_slots where schedule_id=? order by start_time", UUID.class, id))
                    .isEqualTo(s.slotIds());
            if (attempt == 0) assertThat(send(HttpMethod.POST, "/api/v1/bookings/" + booking + "/cancel",
                    s.customer().token(), Map.of("reason", "Schedule management test" )).getStatusCode()).isEqualTo(HttpStatus.OK);
        }
    }

    @Test
    void pastAndClockedInShiftsCannotBeRewrittenAndDateRangeLoadsCorrectly() {
        Scenario s = newScenario("STAFF");
        UUID id = shift(s);
        String path = "/api/v1/schedules/" + id;
        var hours = Map.of("startTime", "09:00", "endTime", "11:30", "slotDurationMinutes", 15);
        var listed = send(HttpMethod.GET, "/api/v1/schedules?dateFrom=" + s.date() + "&dateTo=" + s.date(), s.admin().token(), null);
        assertThat(listed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(json(listed).path("data").findValuesAsText("id")).contains(id.toString());
        jdbc.update("update schedules set clocked_in_at=now() where id=?", id);
        assertThat(send(HttpMethod.PUT, path, s.admin().token(), hours).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(send(HttpMethod.DELETE, path, s.admin().token(), null).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        jdbc.update("update schedules set clocked_out_at=now() where id=?", id);
        assertThat(send(HttpMethod.PUT, path, s.admin().token(), hours).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(send(HttpMethod.DELETE, path, s.admin().token(), null).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        jdbc.update("update schedules set clocked_in_at=null, clocked_out_at=null, work_date=current_date-1 where id=?", id);
        assertThat(send(HttpMethod.PUT, path, s.admin().token(), hours).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(send(HttpMethod.DELETE, path, s.admin().token(), null).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }
}

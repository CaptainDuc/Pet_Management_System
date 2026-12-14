package com.petcare.platform.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class StaffAssignmentTest extends IntegrationTestBase {
    @Test
    void careStaffRequiresAssignedSkillAndActiveProfileToAcceptBookings() {
        Scenario s = newScenario("STAFF");
        var skillId = jdbc.queryForObject("select id from staff_skills where staff_id=? and service_id=?",
                java.util.UUID.class, s.staffId(), s.serviceId());
        String skills = "/api/v1/staff/" + s.staffId() + "/skills";
        assertThat(send(HttpMethod.DELETE, skills + "/" + skillId, s.customer().token(), null)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(send(HttpMethod.DELETE, skills + "/" + skillId, s.admin().token(), null)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(availableSlotIds(s)).isEmpty();
        assertThat(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), s.slotIds().getFirst())).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(send(HttpMethod.POST, skills, s.admin().token(), Map.of("serviceIds", List.of(s.serviceId())))
                .getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(availableSlotIds(s)).containsExactlyElementsOf(s.slotIds());
        jdbc.update("update staff set is_active=false where id=?", s.staffId());
        assertThat(availableSlotIds(s)).isEmpty();
        assertThat(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), s.slotIds().getFirst())).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void automaticRequestsReserveExactlyTheAvailableCapacityAtTheSameHour() throws Exception {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        jdbc.update("update services set duration_minutes=60 where id=?", a.serviceId());
        var start = new CountDownLatch(1);
        var pets = List.of(a.petId(), createPet(a.customer().token()), createPet(a.customer().token()));
        try (var pool = Executors.newFixedThreadPool(3)) {
            List<Future<Integer>> requests = new ArrayList<>();
            for (var pet : pets) {
                requests.add(pool.submit(() -> {
                    start.await();
                    return send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(),
                            bookingBody(pet, a.serviceId(), a.slotIds().getFirst())).getStatusCode().value();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (var request : requests) statuses.add(request.get());
            assertThat(statuses).containsExactlyInAnyOrder(201, 201, 409);
        }
        assertThat(jdbc.queryForObject("select count(distinct i.time_slot_id) from booking_items i where "
                + "i.service_id=? and i.staff_id is null", Integer.class, a.serviceId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from booking_item_slots r join booking_items i "
                + "on i.id=r.booking_item_id where i.service_id=?", Integer.class, a.serviceId())).isEqualTo(4);
    }

    @Test
    void receptionHonoursPreferenceAndTransfersPaidReservationAfterCustomerConsent() {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        TestUser front = newUser("STAFF");
        var old = a.slotIds().getFirst();
        var target = b.slotIds().getFirst();
        var booking = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), Map.of("petId", a.petId(),
                "items", List.of(Map.of("serviceId", a.serviceId(), "timeSlotId", old, "preferredStaffId", a.staffId()))));
        var id = idOf(booking);
        var item = json(booking).at("/data/items/0");
        assertThat(item.path("staffId").asText("")).isEmpty();
        assertThat(item.path("preferredStaffName").asText()).isEqualTo(a.staffUser().fullName());
        var prefix = "/api/v1/bookings/queue/" + id + "/" + item.path("id").asText();
        assertThat(json(send(HttpMethod.GET, prefix + "/candidates", front.token(), null)).path("data").findValuesAsText("staffId"))
                .containsExactlyInAnyOrder(a.staffId().toString(), b.staffId().toString());
        assertThat(send(HttpMethod.POST, "/api/v1/bookings/" + id + "/mark-paid", front.token(), null)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(json(send(HttpMethod.GET, "/api/v1/bookings/queue/pending", front.token(), null))
                .path("data").findValuesAsText("itemId")).contains(item.path("id").asText());
        assertThat(send(HttpMethod.GET, prefix + "/candidates", a.customer().token(), null)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        var request = Map.of("expectedSlotId", old, "targetSlotId", target);
        assertThat(send(HttpMethod.POST, prefix + "/assign", front.token(), request).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        var accepted = Map.of("expectedSlotId", old, "targetSlotId", target, "customerAgreed", true);
        assertThat(send(HttpMethod.POST, prefix + "/assign", b.staffUser().token(), accepted).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        jdbc.update("update schedules set is_available=false where staff_id=?", a.staffId());
        assertThat(json(send(HttpMethod.GET, prefix + "/candidates", front.token(), null)).path("data").findValuesAsText("staffId"))
                .containsExactly(b.staffId().toString());
        var assigned = send(HttpMethod.POST, prefix + "/assign", front.token(), request);
        assertThat(assigned.getStatusCode()).as(assigned.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(assigned).at("/data/paymentStatus").asText()).isEqualTo("PAID");
        assertThat(json(assigned).at("/data/items/0/staffName").asText()).isEqualTo(b.staffUser().fullName());
        assertThat(json(assigned).at("/data/items/0/startTime")).isEqualTo(item.path("startTime"));
        assertThat(send(HttpMethod.POST, prefix + "/assign", front.token(), accepted).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(jdbc.queryForObject("select is_booked from time_slots where id=?", Boolean.class, old)).isFalse();
        assertThat(jdbc.queryForObject("select is_booked from time_slots where id=?", Boolean.class, target)).isTrue();
        assertThat(json(send(HttpMethod.GET, "/api/v1/bookings/queue/mine?date=" + a.date(), b.staffUser().token(), null))
                .path("data").findValuesAsText("itemId")).contains(item.path("id").asText());
    }
}

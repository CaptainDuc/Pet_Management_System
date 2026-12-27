package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class MultiServiceBookingTest extends IntegrationTestBase {
    @Autowired PlatformTransactionManager transactions;
    @Autowired com.petcare.platform.booking.service.BookingService payments;

    private UUID service(int number) {
        return UUID.fromString("ca4e1000-0000-4000-8000-" + String.format("%012d", number));
    }

    private List<UUID> fifteenMinuteSlots(Scenario s) {
        UUID shift = jdbc.queryForObject("select schedule_id from time_slots where id=?", UUID.class, s.slotIds().getFirst());
        var updated = send(HttpMethod.PUT, "/api/v1/schedules/" + shift, s.admin().token(),
                Map.of("startTime", "08:00:00", "endTime", "10:00:00", "slotDurationMinutes", 15));
        assertThat(updated.getStatusCode()).as(updated.getBody()).isEqualTo(HttpStatus.OK);
        return jdbc.queryForList("select id from time_slots where schedule_id=? order by start_time", UUID.class, shift);
    }

    private Map<String, Object> sequential(Scenario s, UUID anchor, List<UUID> ids) {
        return Map.of("petId", s.petId(), "schedulingMode", "SEQUENTIAL", "items",
                ids.stream().map(id -> Map.of("serviceId", id, "timeSlotId", anchor)).toList());
    }

    private int held(UUID booking) {
        return jdbc.queryForObject("select count(*) from booking_item_slots r join booking_items i on i.id=r.booking_item_id where i.booking_id=?", Integer.class, booking);
    }

    @Test void assigningAnyStepTransfersTheWholeVisitAndNotifiesOnce() throws Exception {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        var front = newUser("STAFF");
        var old = fifteenMinuteSlots(a);
        var target = fifteenMinuteSlots(b);
        var services = List.of(service(9), service(14), service(10));
        var created = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), Map.of(
                "petId", a.petId(), "schedulingMode", "SEQUENTIAL", "items", services.stream().map(id ->
                        Map.of("serviceId", id, "timeSlotId", old.getFirst(), "preferredStaffId", a.staffId())).toList()));
        UUID booking = idOf(created);
        var items = json(created).at("/data/items");
        String path = "/api/v1/bookings/queue/" + booking + "/" + items.get(1).path("id").asText();
        var choices = json(send(HttpMethod.GET, path + "/candidates", front.token(), null)).path("data");
        assertThat(choices.findValuesAsText("slotId")).containsExactlyInAnyOrder(old.get(1).toString(), target.get(1).toString());
        var request = new java.util.HashMap<String, Object>();
        request.put("expectedSlotId", old.get(1));
        request.put("expectedSlotIds", List.of(old.get(0), old.get(1), old.get(3)));
        request.put("targetSlotId", target.get(1));
        assertThat(send(HttpMethod.POST, path + "/assign", front.token(), request).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        request.put("customerAgreed", true);
        var assigned = send(HttpMethod.POST, path + "/assign", front.token(), request);
        assertThat(assigned.getStatusCode()).as(assigned.getBody()).isEqualTo(HttpStatus.OK);
        var result = json(assigned).path("data");
        assertThat(result.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(result.path("items")).hasSize(3).allMatch(i -> i.path("staffId").asText().equals(b.staffId().toString()));
        assertThat(result.path("items").findValuesAsText("startTime")).isEqualTo(items.findValuesAsText("startTime"));
        assertThat(result.path("items").findValuesAsText("endTime")).isEqualTo(items.findValuesAsText("endTime"));
        assertThat(result.path("items").findValuesAsText("timeSlotId"))
                .containsExactly(target.get(0).toString(), target.get(1).toString(), target.get(3).toString());
        assertThat(held(booking)).isEqualTo(4);
        assertThat(jdbc.queryForList("select id from time_slots where is_booked order by start_time", UUID.class))
                .isEqualTo(target.subList(0, 4));
        assertThat(send(HttpMethod.POST, path + "/assign", front.token(), request).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        String payload = jdbc.queryForObject("select payload from outbox_events where aggregate_id=? and event_type='booking.assigned'",
                String.class, booking);
        var event = MAPPER.readTree(payload).path("data");
        assertThat(event.path("serviceNames")).extracting(JsonNode::asText)
                .containsExactlyElementsOf(items.findValuesAsText("serviceName"));
        assertThat(event.path("startTime")).isEqualTo(items.get(0).path("startTime"));
    }

    @Test void rescheduledServiceInvalidatesTheOpenAssignmentAndKeepsItsSeparateTime() {
        Scenario s = newScenario("VETERINARIAN");
        var slots = fifteenMinuteSlots(s);
        var created = send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                sequential(s, slots.getFirst(), List.of(service(9), service(10), service(14))));
        UUID booking = idOf(created);
        var items = json(created).at("/data/items");
        String move = "/api/v1/bookings/" + booking + "/items/" + items.get(2).path("id").asText() + "/reschedule";
        assertThat(send(HttpMethod.POST, move, s.admin().token(),
                Map.of("expectedSlotId", slots.get(2), "timeSlotId", slots.get(5))).getStatusCode()).isEqualTo(HttpStatus.OK);
        String path = "/api/v1/bookings/queue/" + booking + "/" + items.get(0).path("id").asText() + "/assign";
        var stale = Map.of("expectedSlotId", slots.getFirst(), "expectedSlotIds", slots.subList(0, 3), "targetSlotId", slots.getFirst());
        assertThat(send(HttpMethod.POST, path, s.admin().token(), stale).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(jdbc.queryForObject("select count(staff_id) from booking_items where booking_id=?", Integer.class, booking)).isZero();
        var fresh = Map.of("expectedSlotId", slots.getFirst(), "expectedSlotIds", slots.subList(0, 2), "targetSlotId", slots.getFirst());
        var result = send(HttpMethod.POST, path, s.admin().token(), fresh);
        assertThat(result.getStatusCode()).as(result.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(result).at("/data/status").asText()).isEqualTo("PENDING");
        assertThat(json(result).at("/data/items/0/staffId").asText()).isEqualTo(s.staffId().toString());
        assertThat(json(result).at("/data/items/1/staffId").asText()).isEqualTo(s.staffId().toString());
        assertThat(json(result).at("/data/items/2/staffId").asText("")).isEmpty();
        assertThat(json(result).at("/data/items/2/timeSlotId").asText()).isEqualTo(slots.get(5).toString());
    }

    @Test void partiallyAssignedVisitKeepsItsOriginalWorker() {
        Scenario a = newScenario("VETERINARIAN");
        var original = fifteenMinuteSlots(a);
        var created = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(),
                sequential(a, original.getFirst(), List.of(service(9), service(10), service(14))));
        UUID booking = idOf(created);
        var items = json(created).at("/data/items");
        fifteenMinuteSlots(newScenario("VETERINARIAN"));
        var worker = a.staffId();
        jdbc.update("update booking_items set staff_id=? where booking_id=? and time_slot_id=?", worker, booking, original.getFirst());
        String path = "/api/v1/bookings/queue/" + booking + "/" + items.get(1).path("id").asText();
        assertThat(json(send(HttpMethod.GET, path + "/candidates", a.admin().token(), null)).path("data").findValuesAsText("staffId"))
                .containsExactly(worker.toString());
        var request = Map.of("expectedSlotId", original.get(1), "targetSlotId", original.get(1), "expectedSlotIds", original.subList(1, 3));
        var assigned = send(HttpMethod.POST, path + "/assign", a.admin().token(), request);
        assertThat(assigned.getStatusCode()).as(assigned.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(assigned).at("/data/items")).hasSize(3).allMatch(i -> i.path("staffId").asText().equals(worker.toString()));
    }

    @Test void assignmentRequiresSkillsAndFreeTimeForEveryServiceEvenWhenAvailabilityChanges() {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("STAFF");
        var front = newUser("STAFF");
        var old = fifteenMinuteSlots(a);
        var target = fifteenMinuteSlots(b);
        var created = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(),
                sequential(a, old.getFirst(), List.of(b.serviceId(), service(9), service(10))));
        UUID booking = idOf(created);
        String path = "/api/v1/bookings/queue/" + booking + "/" + json(created).at("/data/items/0/id").asText();
        assertThat(json(send(HttpMethod.GET, path + "/candidates", front.token(), null)).path("data").findValuesAsText("staffId"))
                .containsExactly(a.staffId().toString());
        jdbc.update("insert into staff_skills(staff_id,service_id) values (?,?),(?,?)",
                b.staffId(), service(9), b.staffId(), service(10));
        assertThat(json(send(HttpMethod.GET, path + "/candidates", front.token(), null)).path("data").findValuesAsText("staffId"))
                .containsExactlyInAnyOrder(a.staffId().toString(), b.staffId().toString());
        jdbc.update("update time_slots set is_booked=true where id=?", target.get(3));
        jdbc.update("update schedules set is_available=false where staff_id=?", a.staffId());
        assertThat(json(send(HttpMethod.GET, path + "/candidates", front.token(), null)).path("data")).isEmpty();
        var request = Map.of("expectedSlotId", old.getFirst(), "targetSlotId", target.getFirst());
        assertThat(send(HttpMethod.POST, path + "/assign", front.token(), request).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(jdbc.queryForObject("select count(staff_id) from booking_items where booking_id=?", Integer.class, booking)).isZero();
        assertThat(jdbc.queryForList("select id from time_slots where is_booked", UUID.class))
                .containsExactlyInAnyOrder(old.get(0), old.get(1), old.get(2), old.get(3), target.get(3));
    }

    @Test void legacySlotsAcrossLunchAreFilteredAndCannotBeBookedDirectly() {
        Scenario s = newScenario("VETERINARIAN");
        UUID schedule = jdbc.queryForObject("select schedule_id from time_slots where id=?", UUID.class, s.slotIds().getFirst());
        jdbc.update("update schedules set end_time='17:00' where id=?", schedule);
        jdbc.update("delete from time_slots where schedule_id=?", schedule);
        jdbc.update("""
                insert into time_slots(schedule_id, start_time, end_time)
                select ?, start_at, start_at + interval '15 minutes' from generate_series(
                    (?::date + time '08:00') at time zone 'Asia/Ho_Chi_Minh',
                    (?::date + time '16:45') at time zone 'Asia/Ho_Chi_Minh', interval '15 minutes') start_at
                """, schedule, s.date(), s.date());
        String url = "/api/v1/schedules/slots/available?date=" + s.date() + "&staffId=" + s.staffId();
        var slots = json(send(HttpMethod.GET, url + "&serviceIds=" + service(15), s.customer().token(), null))
                .at("/data/staff/0/slots");
        var zone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        var starts = slots.findValuesAsText("startTime").stream()
                .map(t -> OffsetDateTime.parse(t).atZoneSameInstant(zone).toLocalTime().toString()).toList();
        assertThat(starts).hasSize(24).contains("08:00", "10:45", "13:00", "15:45")
                .doesNotContain("11:00", "11:30", "12:45", "16:00", "16:30");
        assertThat(json(send(HttpMethod.GET, url, s.customer().token(), null)).at("/data/staff/0/slots")).hasSize(28);
        var anchors = jdbc.queryForList("select id from time_slots where schedule_id=? order by start_time", UUID.class, schedule);
        var items = List.of(service(9), service(14));
        for (int index : List.of(12, 16, 32)) {
            var rejected = send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(), sequential(s, anchors.get(index), items));
            assertThat(rejected.getStatusCode()).as(rejected.getBody()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        }
        for (int index : List.of(11, 31)) {
            assertThat(held(idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                    sequential(s, anchors.get(index), items))))).isEqualTo(3);
        }
    }

    @Test void ownerCanChangeComboCoverageAndTheNewCoverageAppliesToBookings() {
        Scenario s = newScenario("VETERINARIAN");
        var owner = newUser("OWNER");
        UUID first = service(9), second = service(13);
        var form = new java.util.HashMap<String, Object>(Map.of("categoryId", "ca4e0000-0000-4000-8000-000000000002",
                "name", "Combo test", "durationMinutes", 45, "basePrice", 150000, "includedServiceIds", List.of(first)));
        String endpoint = "/api/v1/services";
        UUID combo = idOf(send(HttpMethod.POST, endpoint, owner.token(), form));
        endpoint += "/" + combo;
        form.put("includedServiceIds", List.of(second));
        var updated = send(HttpMethod.PUT, endpoint, owner.token(), form);
        assertThat(updated.getStatusCode()).as(updated.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(send(HttpMethod.GET, endpoint, s.customer().token(), null))
                .at("/data/includedServiceIds/0").asText()).isEqualTo(second.toString());
        var anchors = fifteenMinuteSlots(s);
        var duplicate = send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                sequential(s, anchors.getFirst(), List.of(combo, second)));
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        for (var invalid : List.of(List.of(combo), List.of(service(15)), List.of(first, first))) {
            form.put("includedServiceIds", invalid);
            assertThat(send(HttpMethod.PUT, endpoint, owner.token(), form).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        }
        form.put("includedServiceIds", List.of(second));
        form.put("durationMinutes", 20);
        assertThat(send(HttpMethod.PUT, endpoint, owner.token(), form).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(held(idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                sequential(s, anchors.getFirst(), List.of(combo, first)))))).isEqualTo(4);
    }

    @Test void consecutiveAddonsArePricedOnceAndCancellationReleasesAllSlots() {
        Scenario s = newScenario("VETERINARIAN");
        var slots = fifteenMinuteSlots(s);
        var created = send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(), sequential(s, slots.getFirst(), List.of(service(9), service(10))));
        UUID booking = idOf(created);
        JsonNode items = json(created).at("/data/items");
        assertThat(items).hasSize(2);
        assertThat(json(created).at("/data/totalAmount").decimalValue()).isEqualByComparingTo("90000");
        var ordered = java.util.stream.StreamSupport.stream(items.spliterator(), false)
                .sorted(java.util.Comparator.comparing(i -> i.path("startTime").asText())).toList();
        assertThat(ordered.get(0).path("endTime").asText()).isEqualTo(ordered.get(1).path("startTime").asText());
        assertThat(held(booking)).isEqualTo(2);
        assertThat(send(HttpMethod.POST, "/api/v1/bookings/" + booking + "/cancel", s.customer().token(), Map.of("reason", "Test"))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jdbc.queryForObject("select count(*) from time_slots where id in (?,?) and is_booked", Integer.class, slots.get(0),slots.get(1))).isZero();
    }

    @Test void comboPlusUnrelatedAddonUsesFullHourAndSlotsApiMatchesTheBooking() {
        Scenario s = newScenario("VETERINARIAN");
        var slots = fifteenMinuteSlots(s);
        var response = send(HttpMethod.GET, "/api/v1/schedules/slots/available?date=" + s.date() + "&staffId=" + s.staffId()
                + "&serviceIds=" + service(15) + "," + service(13), s.customer().token(), null);
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode available = json(response).at("/data/staff/0/slots");
        assertThat(available).hasSize(5);
        assertThat(Duration.between(OffsetDateTime.parse(available.get(0).path("startTime").asText()),
                OffsetDateTime.parse(available.get(0).path("endTime").asText())).toMinutes()).isEqualTo(60);
        var doctors = send(HttpMethod.GET, "/api/v1/schedules/doctors/available?date=" + s.date()
                + "&slotStart=" + OffsetDateTime.parse(available.get(0).path("startTime").asText()).toInstant()
                + "&slotEnd=" + OffsetDateTime.parse(available.get(0).path("endTime").asText()).toInstant()
                + "&serviceIds=" + service(15) + "," + service(13), s.customer().token(), null);
        assertThat(json(doctors).path("data").findValuesAsText("staffId")).containsExactly(s.staffId().toString());
        var booking = send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(), sequential(s, slots.getFirst(), List.of(service(15),service(13))));
        assertThat(held(idOf(booking))).isEqualTo(4);
        assertThat(json(booking).at("/data/totalAmount").decimalValue()).isEqualByComparingTo("210000");
    }

    @Test void overlappingCombosAndIncludedLegacyOrNewItemsAreRejectedWithoutHoldingSlots() {
        Scenario s = newScenario("VETERINARIAN");
        var slots = fifteenMinuteSlots(s);
        for (int combo : List.of(15, 16)) {
            var data = json(send(HttpMethod.GET, "/api/v1/services/" + service(combo), s.customer().token(), null)).path("data");
            var steps = new java.util.HashSet<>(List.of(service(9), service(10), service(11), service(12)));
            if (combo == 16) steps.add(service(1));
            assertThat(data.path("includedServiceIds")).extracting(JsonNode::asText)
                    .containsExactlyInAnyOrderElementsOf(steps.stream().map(UUID::toString).toList());
            steps.addAll(List.of(service(4), service(5)));
            assertThat(data.path("coveredServiceIds")).extracting(JsonNode::asText)
                    .containsExactlyInAnyOrderElementsOf(steps.stream().map(UUID::toString).toList());
        }
        for (var ids : List.of(List.of(service(15),service(9)), List.of(service(15),service(4)),
                List.of(service(5),service(16)), List.of(service(15),service(16)), List.of(service(8),service(10)))) {
            var response = send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(), sequential(s, slots.getFirst(), ids));
            assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        }
        assertThat(jdbc.queryForObject("select count(*) from time_slots where is_booked", Integer.class)).isZero();
    }

    @Test void closedRepresentativeShiftFallsBackForSingleAndSequentialBookingsButNotAnExplicitPreference() {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        var first = fifteenMinuteSlots(a);
        fifteenMinuteSlots(b);
        jdbc.update("update schedules set is_available=false where staff_id=?", a.staffId());
        var explicit = Map.of("petId", a.petId(), "items", List.of(Map.of("serviceId", service(9), "timeSlotId", first.getFirst(), "preferredStaffId", a.staffId())));
        assertThat(send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), explicit).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        var single = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), bookingBody(a.petId(), service(9), first.getFirst()));
        idOf(single);
        assertThat(json(single).at("/data/items/0/timeSlotId").asText()).isNotEqualTo(first.getFirst().toString());
        var multi = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), sequential(a,first.get(2),List.of(service(9),service(10))));
        assertThat(held(idOf(multi))).isEqualTo(2);
    }

    @Test void rebuildingAnAdvertisedShiftKeepsTheAutoBookingAtTheExactStart() {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        var first = fifteenMinuteSlots(a);
        var second = fifteenMinuteSlots(b);
        UUID shift = jdbc.queryForObject("select schedule_id from time_slots where id=?", UUID.class, first.getFirst());
        String url = "/api/v1/schedules/slots/available?date=" + a.date() + "&staffId=" + a.staffId()
                + "&serviceIds=" + service(9) + "," + service(10);
        var offer = json(send(HttpMethod.GET, url, a.customer().token(), null)).at("/data/staff/0/slots/0");
        String slot = offer.path("slotId").asText(), time = offer.path("startTime").asText();
        assertThat(slot).isEqualTo(first.getFirst().toString());
        var edit = send(HttpMethod.PUT, "/api/v1/schedules/" + shift, a.admin().token(),
                Map.of("startTime", "09:00", "endTime", "10:00", "slotDurationMinutes", 15));
        assertThat(edit.getStatusCode()).as(edit.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(jdbc.queryForObject("select count(*) from time_slots where id=?", Integer.class, first.getFirst())).isZero();

        var item = new java.util.HashMap<String,Object>(Map.of("timeSlotId", slot, "slotStart", time, "serviceId", service(9)));
        var single = Map.of("petId", a.petId(), "items", List.of(item));
        item.put("preferredStaffId", a.staffId());
        var explicit = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), single);
        assertThat(explicit.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(explicit.getBody()).contains("SLOT_CHANGED");
        item.remove("preferredStaffId");
        var walkIn = send(HttpMethod.POST, "/api/v1/bookings/queue/walk-in/" + a.customer().id(), a.admin().token(), single);
        assertThat(walkIn.getStatusCode()).as(walkIn.getBody()).isEqualTo(HttpStatus.CONFLICT);
        item.put("resourceId", UUID.randomUUID());
        assertThat(send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), single).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        item.remove("resourceId");
        var next = new java.util.HashMap<>(item);
        next.put("serviceId", service(10));
        var multi = Map.of("petId", a.petId(), "schedulingMode", "SEQUENTIAL", "items", List.of(item, next));
        jdbc.update("update time_slots set is_booked=true where id=?", second.get(1));
        assertThat(send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), multi).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(jdbc.queryForObject("select count(*) from bookings where pet_id=?", Integer.class, a.petId())).isZero();
        jdbc.update("update time_slots set is_booked=false where id=?", second.get(1));
        var created = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), multi);
        assertThat(held(idOf(created))).isEqualTo(2);
        assertThat(json(created).at("/data/items").findValuesAsText("timeSlotId"))
                .containsExactly(second.get(0).toString(), second.get(1).toString());
        assertThat(OffsetDateTime.parse(json(created).at("/data/items/0/startTime").asText()).toInstant())
                .isEqualTo(OffsetDateTime.parse(time).toInstant());
    }

    @Test void legacyMultiItemRequestsAlsoFallBackWhenTheRepresentativeIsOccupied() {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        var first = fifteenMinuteSlots(a);
        var second = fifteenMinuteSlots(b);
        jdbc.update("update time_slots set is_booked=true where id in (?,?)",first.get(0),first.get(1));
        var response = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), Map.of("petId",a.petId(),"items",List.of(
                Map.of("serviceId",service(9),"timeSlotId",first.get(0)),Map.of("serviceId",service(10),"timeSlotId",first.get(1)))));
        UUID booking = idOf(response);
        assertThat(jdbc.queryForList("select time_slot_id from booking_items where booking_id=?",UUID.class,booking))
                .containsExactlyInAnyOrder(second.get(0),second.get(1));
    }

    @Test void concurrentSequentialBookingsReserveOneWorkerPerPet() throws Exception {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        var first = fifteenMinuteSlots(a);
        fifteenMinuteSlots(b);
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(3)) {
            java.util.concurrent.Callable<Integer> book = () -> {
                start.await();
                return send(HttpMethod.POST,"/api/v1/bookings",a.customer().token(),sequential(a,first.getFirst(),List.of(service(9),service(10)))).getStatusCode().value();
            };
            var one=pool.submit(book); var two=pool.submit(book);
            var otherPet = pool.submit(() -> {
                start.await();
                return send(HttpMethod.POST,"/api/v1/bookings",b.customer().token(),
                        sequential(b,first.getFirst(),List.of(service(9),service(10)))).getStatusCode().value();
            });
            start.countDown();
            assertThat(List.of(one.get(),two.get())).containsExactlyInAnyOrder(201,409);
            assertThat(otherPet.get()).isEqualTo(201);
        }
        assertThat(jdbc.queryForObject("select count(*) from time_slots where is_booked",Integer.class)).isEqualTo(4);
    }

    @Test void petBusyTimeFiltersOtherWorkersAcrossBookingsAndCancellationReopensIt() {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        var first = fifteenMinuteSlots(a);
        var second = fifteenMinuteSlots(b);
        var reserved = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), Map.of("petId", a.petId(),
                "items", List.of(Map.of("serviceId", service(15), "timeSlotId", first.get(1), "preferredStaffId", a.staffId()))));
        UUID booking = idOf(reserved); // 08:15–09:00 on worker A
        String path = "/api/v1/schedules/slots/available?date=" + a.date() + "&serviceId=" + service(14)
                + "&staffId=" + b.staffId();
        var anotherOwner = send(HttpMethod.GET, path + "&petId=" + a.petId(), b.customer().token(), null);
        assertThat(anotherOwner.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var free = json(send(HttpMethod.GET, path + "&petId=" + a.petId(), a.customer().token(), null));
        assertThat(free.findValuesAsText("slotId")).contains(second.get(4).toString())
                .doesNotContain(second.get(0).toString(), second.get(3).toString());
        assertThat(json(send(HttpMethod.GET, path, a.customer().token(), null)).findValuesAsText("slotId"))
                .contains(second.get(0).toString());
        var conflict = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(),
                sequential(a, second.get(0), List.of(service(14))));
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflict.getBody()).contains("PET_ALREADY_BOOKED");
        var adjacent = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), sequential(a, second.get(4), List.of(service(14))));
        String item = "/api/v1/bookings/" + idOf(adjacent) + "/items/" + json(adjacent).at("/data/items/0/id").asText();
        var options = json(send(HttpMethod.GET, item + "/slots?date=" + a.date(), a.customer().token(), null));
        assertThat(options.findValuesAsText("slotId")).doesNotContain(second.get(0).toString(), second.get(3).toString());
        var move = Map.of("expectedSlotId", json(adjacent).at("/data/items/0/timeSlotId").asText(), "timeSlotId", second.get(0));
        assertThat(send(HttpMethod.POST, item + "/reschedule", a.customer().token(), move).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(send(HttpMethod.POST, "/api/v1/bookings/" + booking + "/cancel", a.customer().token(), Map.of("reason", "Test"))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(send(HttpMethod.POST, item + "/reschedule", a.customer().token(), move).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test void simultaneousCreateAndMoveCannotReserveTheSamePetOnDifferentWorkers() throws Exception {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        var first = fifteenMinuteSlots(a);
        var second = fifteenMinuteSlots(b);
        var current = send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(),
                sequential(a, first.get(4), List.of(service(14))));
        String item = "/api/v1/bookings/" + idOf(current) + "/items/" + json(current).at("/data/items/0/id").asText();
        var move = Map.of("expectedSlotId", json(current).at("/data/items/0/timeSlotId").asText(), "timeSlotId", first.getFirst());
        var book = Map.of("petId", a.petId(), "items", List.of(Map.of(
                "serviceId", service(14), "timeSlotId", second.get(1), "preferredStaffId", b.staffId())));
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var moving = pool.submit(() -> {
                start.await();
                return send(HttpMethod.POST, item + "/reschedule", a.customer().token(), move).getStatusCode().value();
            });
            var creating = pool.submit(() -> {
                start.await();
                return send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(), book).getStatusCode().value();
            });
            start.countDown();
            assertThat(List.of(moving.get(), creating.get())).isIn(List.of(200, 409), List.of(409, 201));
        }
    }

    @Test void medicalServicesCannotBeAssignedToCareStaffEvenWithAManuallyAddedSkill() {
        Scenario care = newScenario("STAFF"), doctor = newScenario("VETERINARIAN");
        jdbc.update("update services set requires_veterinarian=true where id=?",care.serviceId());
        assertThat(availableSlotIds(care)).isEmpty();
        var explicit = Map.of("petId",care.petId(),"items",List.of(Map.of("serviceId",care.serviceId(),"timeSlotId",care.slotIds().getFirst(),"preferredStaffId",care.staffId())));
        assertThat(send(HttpMethod.POST,"/api/v1/bookings",care.customer().token(),explicit).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        var mixed=send(HttpMethod.POST,"/api/v1/bookings",care.customer().token(),sequential(care,care.slotIds().getFirst(),List.of(care.serviceId(),service(14))));
        UUID id=idOf(mixed);
        assertThat(jdbc.queryForObject("select count(distinct t.schedule_id) from booking_item_slots r join booking_items i on i.id=r.booking_item_id join time_slots t on t.id=r.time_slot_id where i.booking_id=?",Integer.class,id)).isEqualTo(1);
        assertThat(json(mixed).at("/data/items").findValuesAsText("timeSlotId")).contains(doctor.slotIds().getFirst().toString());
    }

    @Test void bookingEndpointsAdvanceOnlyTheActorsReadyItemsAndCompleteAfterTheLastItem() {
        Scenario s=newScenario("VETERINARIAN");
        var slots=fifteenMinuteSlots(s);
        String code="MULTI-"+UUID.randomUUID();
        UUID promotion=idOf(send(HttpMethod.POST,"/api/v1/promotions",s.admin().token(),Map.of("code",code,"name","Multi service test",
                "discountType","FIXED_AMOUNT","discountValue",20000,"maxUses",1)));
        var body=new java.util.HashMap<>(sequential(s,slots.getFirst(),List.of(service(9),service(10))));
        body.put("promotionCode",code);
        var created=send(HttpMethod.POST,"/api/v1/bookings",s.customer().token(),body);
        UUID booking=idOf(created);
        assertThat(json(created).at("/data/totalAmount").decimalValue()).isEqualByComparingTo("70000");
        assignReserved(booking,s.admin());
        String transfer="DH"+UUID.randomUUID();
        payments.receiveOnlinePayment(booking,transfer,java.math.BigDecimal.valueOf(70000),java.math.BigDecimal.valueOf(70000),java.time.Instant.now());
        payments.receiveOnlinePayment(booking,transfer,java.math.BigDecimal.valueOf(70000),java.math.BigDecimal.valueOf(70000),java.time.Instant.now());
        assertThat(jdbc.queryForObject("select used_count from promotions where id=?",Integer.class,promotion)).isEqualTo(1);
        String endpoint="/api/v1/bookings/"+booking;
        assertThat(send(HttpMethod.POST,endpoint+"/start",s.staffUser().token(),null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(send(HttpMethod.POST,endpoint+"/start",s.admin().token(),null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        jdbc.update("update booking_items set checked_in_at=now() where booking_id=?",booking);
        jdbc.update("update time_slots set start_time=now()-interval '10 minutes',end_time=now()+interval '5 minutes' where id=?",slots.get(0));
        var started=send(HttpMethod.POST,endpoint+"/start",s.staffUser().token(),null);
        assertThat(started.getStatusCode()).as(started.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(started).at("/data/status").asText()).isEqualTo("IN_PROGRESS");
        var partial=send(HttpMethod.POST,endpoint+"/complete",s.staffUser().token(),null);
        assertThat(partial.getStatusCode()).as(partial.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(partial).at("/data/status").asText()).isEqualTo("IN_PROGRESS");
        jdbc.update("update time_slots set start_time=now()-interval '5 minutes',end_time=now()+interval '10 minutes' where id=?",slots.get(1));
        assertThat(send(HttpMethod.POST,endpoint+"/start",s.staffUser().token(),null).getStatusCode()).isEqualTo(HttpStatus.OK);
        var completed=send(HttpMethod.POST,endpoint+"/complete",s.staffUser().token(),null);
        assertThat(completed.getStatusCode()).as(completed.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(completed).at("/data/status").asText()).isEqualTo("COMPLETED");
        assertThat(json(completed).at("/data/paymentStatus").asText()).isEqualTo("PAID");
        var invoice=send(HttpMethod.POST,"/api/v1/invoices",s.admin().token(),Map.of("bookingId",booking));
        idOf(invoice);
        assertThat(json(invoice).at("/data/totalAmount").decimalValue()).isEqualByComparingTo("70000");
        assertThat(json(invoice).at("/data/items")).hasSize(3);
    }

    @Test void slotMigrationPreservesBookedAndLegacyReservationsAndCanBeRepeated() throws Exception {
        Scenario s=newScenario("STAFF");
        var created=send(HttpMethod.POST,"/api/v1/bookings",s.customer().token(),bookingBody(s.petId(),s.serviceId(),s.slotIds().getFirst()));
        UUID booking=idOf(created);
        String end=json(created).at("/data/items/0/endTime").asText();
        jdbc.update("delete from booking_item_slots where booking_item_id in (select id from booking_items where booking_id=?)",booking);
        String migration=Files.readString(Path.of("src/main/resources/db/migration/V36__fifteen_minute_slots.sql"));
        new TransactionTemplate(transactions).executeWithoutResult(status -> jdbc.execute(migration));
        new TransactionTemplate(transactions).executeWithoutResult(status -> jdbc.execute(migration));
        assertThat(held(booking)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from time_slots where is_booked",Integer.class)).isEqualTo(2);
        var saved=send(HttpMethod.GET,"/api/v1/bookings/"+booking,s.customer().token(),null);
        assertThat(json(saved).at("/data/items/0/endTime").asText()).isEqualTo(end);
        assertThat(json(saved).at("/data/items/0/timeSlotId").asText()).isEqualTo(s.slotIds().getFirst().toString());
        assertThat(send(HttpMethod.POST,"/api/v1/bookings/"+booking+"/cancel",s.customer().token(),Map.of("reason","Test")).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jdbc.queryForObject("select count(*) from time_slots where is_booked",Integer.class)).isZero();
    }
}

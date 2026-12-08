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
        for (var ids : List.of(List.of(service(15),service(9)), List.of(service(15),service(4)),
                List.of(service(15),service(16)), List.of(service(8),service(10)))) {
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

    @Test void concurrentSequentialBookingsUseEveryQualifiedWorkerWithoutDoubleBooking() throws Exception {
        Scenario a = newScenario("VETERINARIAN"), b = newScenario("VETERINARIAN");
        var first = fifteenMinuteSlots(a);
        fifteenMinuteSlots(b);
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(3)) {
            java.util.concurrent.Callable<Integer> book = () -> {
                start.await();
                return send(HttpMethod.POST,"/api/v1/bookings",a.customer().token(),sequential(a,first.getFirst(),List.of(service(9),service(10)))).getStatusCode().value();
            };
            var one=pool.submit(book); var two=pool.submit(book); var three=pool.submit(book);
            start.countDown();
            assertThat(List.of(one.get(),two.get(),three.get())).containsExactlyInAnyOrder(201,201,409);
        }
        assertThat(jdbc.queryForObject("select count(*) from time_slots where is_booked",Integer.class)).isEqualTo(4);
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

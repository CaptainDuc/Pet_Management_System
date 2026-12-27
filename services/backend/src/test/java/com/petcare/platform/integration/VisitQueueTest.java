package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class VisitQueueTest extends IntegrationTestBase {
    @org.springframework.boot.test.mock.mockito.MockBean java.time.Clock clock;

    @org.junit.jupiter.api.BeforeEach
    void useCurrentTime() {
        org.mockito.Mockito.when(clock.instant()).thenAnswer(call -> java.time.Instant.now());
    }
    private static final String QUEUE = "/api/v1/bookings/queue";
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Test
    void earlyStartNeedsCheckInAndEnoughFreeTimeAndKeepsTheOriginalAppointment() {
        Scenario s = newScenario("VETERINARIAN");
        var front = newUser("STAFF");
        var slot = s.slotIds().get(2);
        var booking = call(HttpMethod.POST, "/api/v1/bookings", s.customer(),
                bookingBody(s.petId(), s.serviceId(), slot), HttpStatus.CREATED);
        UUID id = UUID.fromString(booking.path("id").asText());
        assignReserved(id, front);
        String path = QUEUE + "/" + id + "/" + booking.at("/items/0/id").asText();
        var now = s.date().atTime(8, 10).atZone(ZONE).toInstant();
        org.mockito.Mockito.when(clock.instant()).thenReturn(now);
        call(HttpMethod.POST, path + "/start", s.staffUser(), null, HttpStatus.CONFLICT);
        call(HttpMethod.POST, path + "/check-in", front, Map.of("slotId", slot), HttpStatus.OK);
        jdbc.update("update time_slots set is_booked=true where id=?", s.slotIds().get(1));
        call(HttpMethod.POST, path + "/start", s.staffUser(), null, HttpStatus.CONFLICT);
        assertThat(jdbc.queryForObject("select is_booked from time_slots where id=?", Boolean.class, s.slotIds().getFirst())).isFalse();
        jdbc.update("update time_slots set is_booked=false where id=?", s.slotIds().get(1));
        call(HttpMethod.POST, path + "/start", s.staffUser(), null, HttpStatus.OK);
        assertThat(jdbc.queryForObject("select started_at from booking_items where booking_id=?", java.sql.Timestamp.class, id)
                .toInstant()).isEqualTo(now);
        assertThat(jdbc.queryForList("select id from time_slots where is_booked order by start_time", UUID.class))
                .isEqualTo(s.slotIds().subList(0, 3));
        var saved = call(HttpMethod.GET, "/api/v1/bookings/" + id, s.customer(), null, HttpStatus.OK);
        assertThat(saved.at("/items/0/startTime")).isEqualTo(booking.at("/items/0/startTime"));
        assertThat(saved.path("status").asText()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void concurrentLateStartsAllowOnlyOneVisitPerWorkerUntilCompletion() {
        var s = newScenario("VETERINARIAN");
        var front = newUser("STAFF");
        var other = newUser("CUSTOMER");
        var secondPet = createPet(other.token());
        var paths = new java.util.ArrayList<String>();
        for (int n = 0; n < 2; n++) {
            var slot = s.slotIds().get(n);
            var created = call(HttpMethod.POST, "/api/v1/bookings", n == 0 ? s.customer() : other,
                    bookingBody(n == 0 ? s.petId() : secondPet, s.serviceId(), slot), HttpStatus.CREATED);
            var id = UUID.fromString(created.path("id").asText());
            assignReserved(id, front);
            paths.add(QUEUE + "/" + id + "/" + created.at("/items/0/id").asText());
        }
        org.mockito.Mockito.when(clock.instant()).thenReturn(s.date().atTime(8, 30).atZone(ZONE).toInstant());
        for (int n = 0; n < 2; n++) {
            call(HttpMethod.POST, paths.get(n) + "/check-in", front, Map.of("slotId", s.slotIds().get(n)), HttpStatus.OK);
        }
        var start = new CompletableFuture<Void>();
        var requests = paths.stream().map(path -> start.thenApplyAsync(ignored ->
                send(HttpMethod.POST, path + "/start", s.staffUser().token(), null))).toList();
        start.complete(null);
        var responses = requests.stream().map(CompletableFuture::join).toList();
        var statuses = responses.stream().map(response -> response.getStatusCode()).toList();
        assertThat(statuses).containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        int winner = statuses.indexOf(HttpStatus.OK);
        String busy = "Nhân viên đang thực hiện dịch vụ khác. Hãy hoàn tất dịch vụ đó trước.";
        assertThat(json(responses.get(1 - winner)).path("message").asText()).isEqualTo(busy);
        var retry = send(HttpMethod.POST, paths.get(1 - winner) + "/start", s.staffUser().token(), null);
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(json(retry).path("message").asText()).isEqualTo(busy);
        call(HttpMethod.POST, paths.get(winner) + "/complete", s.staffUser(), Map.of("careResult", "Riêng tư"), HttpStatus.OK);
        call(HttpMethod.POST, paths.get(1 - winner) + "/start", s.staffUser(), null, HttpStatus.OK);
        assertThat(call(HttpMethod.GET, QUEUE + "?date=" + s.date(), front, null, HttpStatus.OK).toString())
                .doesNotContain("Riêng tư");
        assertThat(call(HttpMethod.GET, QUEUE + "/mine?date=" + s.date(), s.staffUser(), null, HttpStatus.OK).toString())
                .contains("Riêng tư");
    }

    private JsonNode call(HttpMethod method, String path, TestUser user, Object body, HttpStatus expected) {
        var result = send(method, path, user.token(), body);
        assertThat(result.getStatusCode()).as(result.getBody()).isEqualTo(expected);
        return json(result).path("data");
    }

    @Test
    void receptionReadsOnlyMessagesDisplayedForOneBooking() {
        Scenario a = newScenario("VETERINARIAN");
        Scenario b = newScenario("VETERINARIAN");
        TestUser front = newUser("STAFF");
        String root = "/api/v1/bookings/";
        UUID first = idOf(send(HttpMethod.POST, "/api/v1/bookings", a.customer().token(),
                bookingBody(a.petId(), a.serviceId(), a.slotIds().getFirst())));
        UUID other = idOf(send(HttpMethod.POST, "/api/v1/bookings", b.customer().token(),
                bookingBody(b.petId(), b.serviceId(), b.slotIds().getFirst())));
        jdbc.update("update bookings set staff_note='Ghi chú studio' where id=?", first);
        String thread = QUEUE + "/" + first + "/messages";
        call(HttpMethod.POST, root + first + "/report", b.customer(), Map.of("message", "Sai lịch"), HttpStatus.FORBIDDEN);
        call(HttpMethod.GET, QUEUE + "/messages", a.customer(), null, HttpStatus.FORBIDDEN);
        call(HttpMethod.GET, thread, a.staffUser(), null, HttpStatus.FORBIDDEN);
        CompletableFuture.allOf(
                CompletableFuture.runAsync(() -> call(HttpMethod.POST, root + first + "/report", a.customer(),
                        Map.of("message", "Tin đầu"), HttpStatus.OK)),
                CompletableFuture.runAsync(() -> call(HttpMethod.POST, root + other + "/report", b.customer(),
                        Map.of("message", "Tôi đã đến"), HttpStatus.OK))).join();
        assertThat(call(HttpMethod.POST, root + first + "/report", a.customer(), Map.of("message", "Tin thứ hai"),
                HttpStatus.OK).path("staffNote").asText()).isEqualTo("Ghi chú studio");
        var inbox = call(HttpMethod.GET, QUEUE + "/messages", front, null, HttpStatus.OK);
        assertThat(inbox).hasSize(2);
        assertThat(inbox.at("/0/bookingId").asText()).isEqualTo(first.toString());
        assertThat(inbox.at("/0/unreadCount").asInt()).isEqualTo(2);
        assertThat(inbox.at("/0/latestMessage").asText()).isEqualTo("Tin thứ hai");
        var messages = call(HttpMethod.GET, thread, front, null, HttpStatus.OK);
        assertThat(messages.at("/0/message").asText()).isEqualTo("Tin đầu");
        assertThat(messages.at("/1/message").asText()).isEqualTo("Tin thứ hai");
        String ack = thread + "/" + messages.at("/1/id").asLong() + "/read";
        call(HttpMethod.POST, root + first + "/report", a.customer(), Map.of("message", "Tin mới đến"), HttpStatus.OK);
        call(HttpMethod.POST, ack, a.customer(), null, HttpStatus.FORBIDDEN);
        call(HttpMethod.POST, ack, front, null, HttpStatus.OK);
        call(HttpMethod.POST, ack, front, null, HttpStatus.OK);
        inbox = call(HttpMethod.GET, QUEUE + "/messages", front, null, HttpStatus.OK);
        assertThat(inbox.at("/0/unreadCount").asInt()).isOne();
        assertThat(inbox.at("/1/unreadCount").asInt()).isOne();
        call(HttpMethod.POST, thread + "/" + inbox.at("/0/latestId").asLong() + "/read", front, null, HttpStatus.OK);
        assertThat(call(HttpMethod.GET, QUEUE + "/messages", front, null, HttpStatus.OK)).hasSize(1);
        assertThat(call(HttpMethod.GET, QUEUE + "/messages?unreadOnly=false", front, null, HttpStatus.OK)).hasSize(2);
        assertThat(call(HttpMethod.GET, thread, front, null, HttpStatus.OK)).hasSize(3);
    }

    @Test
    void frontDeskAndAssignedCliniciansShareEachServiceAndFinishTheBookingOnce() {
        Scenario s = newScenario("VETERINARIAN");
        Scenario other = newScenario("STAFF");
        TestUser front = newUser("STAFF");
        var slots = List.of(s.slotIds().getFirst(), other.slotIds().get(1));
        var booking = call(HttpMethod.POST, "/api/v1/bookings", s.customer(), Map.of("petId", s.petId(),
                "items", List.of(Map.of("serviceId", s.serviceId(), "timeSlotId", slots.getFirst(), "preferredStaffId", s.staffId()),
                                 Map.of("serviceId", other.serviceId(), "timeSlotId", slots.getLast(), "preferredStaffId", other.staffId()))), HttpStatus.CREATED);
        String id = booking.path("id").asText();
        String date = "?date=" + LocalDate.now(ZONE);
        call(HttpMethod.GET, QUEUE + date, s.customer(), null, HttpStatus.FORBIDDEN);
        call(HttpMethod.GET, QUEUE + date, s.staffUser(), null, HttpStatus.FORBIDDEN);
        assertThat(call(HttpMethod.GET, QUEUE + "/mine?date=" + s.date(), s.staffUser(), null, HttpStatus.OK)).isEmpty();
        assignReserved(UUID.fromString(id), front);
        String firstItem = call(HttpMethod.GET, QUEUE + "/mine?date=" + s.date(), s.staffUser(), null, HttpStatus.OK)
                .get(0).path("itemId").asText();
        String first = QUEUE + "/" + id + "/" + firstItem;
        call(HttpMethod.POST, first + "/check-in", front, Map.of("slotId", slots.getFirst()), HttpStatus.UNPROCESSABLE_ENTITY);
        for (UUID slot : slots) {
            jdbc.update("update time_slots set start_time=date_trunc('day',now() at time zone 'Asia/Ho_Chi_Minh') "
                    + "at time zone 'Asia/Ho_Chi_Minh', end_time=now()+interval '30 minutes' where id=?", slot);
        }
        JsonNode secondRow = call(HttpMethod.GET, QUEUE + "/mine" + date, other.staffUser(), null, HttpStatus.OK).get(0);
        String second = QUEUE + "/" + id + "/" + secondRow.path("itemId").asText();
        assertThat(call(HttpMethod.GET, QUEUE + "/mine" + date, s.staffUser(), null, HttpStatus.OK)).hasSize(1);
        call(HttpMethod.POST, first + "/start", s.staffUser(), null, HttpStatus.CONFLICT);
        call(HttpMethod.POST, first + "/check-in", front, Map.of("slotId", slots.getLast()), HttpStatus.CONFLICT);
        call(HttpMethod.POST, first + "/check-in", front, Map.of("slotId", slots.getFirst()), HttpStatus.OK);
        call(HttpMethod.POST, first + "/check-in", front, Map.of("slotId", slots.getFirst()), HttpStatus.OK);
        assertThat(call(HttpMethod.GET, QUEUE + "/mine" + date, s.staffUser(), null, HttpStatus.OK)
                .at("/0/checkedInAt").asText()).isNotBlank();
        call(HttpMethod.POST, first + "/start", other.staffUser(), null, HttpStatus.FORBIDDEN);
        call(HttpMethod.POST, first + "/start", s.staffUser(), null, HttpStatus.OK);
        String history = "/api/v1/pets/" + s.petId() + "/care-history";
        var note = Map.of("careResult", "Đã gỡ rối vùng đuôi.");
        call(HttpMethod.POST, first + "/complete", other.staffUser(), note, HttpStatus.FORBIDDEN);
        call(HttpMethod.POST, first + "/complete", s.staffUser(), Map.of("careResult", "a".repeat(2001)), HttpStatus.BAD_REQUEST);
        assertThat(call(HttpMethod.GET, history, s.customer(), null, HttpStatus.OK)).isEmpty();
        call(HttpMethod.POST, first + "/complete", s.staffUser(), note, HttpStatus.OK);
        call(HttpMethod.POST, first + "/complete", s.staffUser(), note, HttpStatus.OK);
        call(HttpMethod.POST, first + "/complete", s.staffUser(), Map.of("careResult", "Khác"), HttpStatus.CONFLICT);
        call(HttpMethod.GET, history, other.customer(), null, HttpStatus.NOT_FOUND);
        var entries = call(HttpMethod.GET, history, s.customer(), null, HttpStatus.OK);
        assertThat(entries).hasSize(1);
        assertThat(entries.at("/0/itemId").asText()).isEqualTo(firstItem);
        assertThat(entries.at("/0/careResult").asText()).isEqualTo(note.get("careResult"));
        assertThat(call(HttpMethod.GET, "/api/v1/bookings/" + id, s.customer(), null, HttpStatus.OK)
                .path("status").asText()).isEqualTo("IN_PROGRESS");
        call(HttpMethod.POST, second + "/check-in", front, Map.of("slotId", slots.getLast()), HttpStatus.OK);
        call(HttpMethod.POST, second + "/start", other.staffUser(), null, HttpStatus.OK);
        call(HttpMethod.POST, second + "/complete", other.staffUser(), null, HttpStatus.OK);
        call(HttpMethod.POST, second + "/complete", other.staffUser(), null, HttpStatus.OK);
        assertThat(call(HttpMethod.GET, "/api/v1/bookings/" + id, s.customer(), null, HttpStatus.OK)
                .path("status").asText()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("select count(*) from booking_status_history where booking_id=? "
                + "and to_status='COMPLETED'", Long.class, UUID.fromString(id))).isOne();
        assertThat(call(HttpMethod.GET, history, s.customer(), null, HttpStatus.OK)).hasSize(2)
                .anyMatch(row -> row.path("careResult").asText("").isEmpty());
    }

    @Test
    void assignedWorkerSeesOnlyThePreviousCompletedVisitOfThisPet() {
        Scenario s = newScenario("VETERINARIAN");
        Scenario other = newScenario("STAFF");
        UUID current = idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                Map.of("petId", s.petId(), "items", List.of(Map.of("serviceId", s.serviceId(),
                        "timeSlotId", s.slotIds().getFirst(), "preferredStaffId", s.staffId())))));
        assignReserved(current, s.admin());
        UUID item = jdbc.queryForObject("select id from booking_items where booking_id=?", UUID.class, current);
        String path = QUEUE + "/" + current + "/" + item + "/previous-care";
        assertThat(call(HttpMethod.GET, path, s.staffUser(), null, HttpStatus.OK)).isEmpty();
        call(HttpMethod.GET, path, s.customer(), null, HttpStatus.FORBIDDEN);
        call(HttpMethod.GET, path, other.staffUser(), null, HttpStatus.NOT_FOUND);

        pastCare(s, 7, "Lần cũ hơn");
        UUID previous = pastCare(s, 2, "Sấy nhẹ cho bé");
        jdbc.update("update booking_items set staff_id=? where booking_id=?", s.staffId(), previous);
        jdbc.update("""
                insert into booking_items(booking_id, service_id, staff_id, unit_price, status, completed_at, care_result)
                values (?, ?, ?, 10000, 'COMPLETED', now()-interval '2 days'+interval '30 minutes', 'Ghi chú riêng')
                """, previous, other.serviceId(), other.staffId());
        pastCare(other, 1, "Ghi chú của bé khác");
        pastCare(s, -5, "Sau lịch đang xem");
        var entries = call(HttpMethod.GET, path, s.staffUser(), null, HttpStatus.OK);
        assertThat(entries).hasSize(2);
        assertThat(entries.at("/0/careResult").asText()).isEqualTo("Sấy nhẹ cho bé");
        assertThat(entries.at("/0/visitAt").asText()).isNotBlank();
        assertThat(entries.at("/1/serviceName").asText()).isNotBlank();
        assertThat(entries.at("/1/careResult").asText("")).isEmpty();

        jdbc.update("update booking_items set staff_id=? where id=?", other.staffId(), item);
        call(HttpMethod.GET, path, s.staffUser(), null, HttpStatus.NOT_FOUND);
        var reassigned = call(HttpMethod.GET, path, other.staffUser(), null, HttpStatus.OK);
        assertThat(reassigned).hasSize(2);
        assertThat(reassigned.at("/0/careResult").asText("")).isEmpty();
        assertThat(reassigned.at("/1/careResult").asText()).isEqualTo("Ghi chú riêng");
    }

    @Test
    void historyOnlyIncludesTheSignedInWorkersCompletedVisitsAndOwnResults() {
        Scenario a = newScenario("VETERINARIAN");
        Scenario b = newScenario("VETERINARIAN");
        UUID old = pastCare(a, 12, "Chải lông");
        UUID recent = pastCare(a, 2, "Tắm");
        UUID cancelled = pastCare(a, 1, "Đã hủy");
        jdbc.update("update bookings set status='CANCELLED' where id=?", cancelled);
        jdbc.update("update booking_items set staff_id=? where booking_id in (?,?,?)", a.staffId(), old, recent, cancelled);
        jdbc.update("""
                insert into booking_items(booking_id, service_id, staff_id, unit_price, status, completed_at, care_result)
                values (?, ?, ?, 10000, 'COMPLETED', now()-interval '2 days'+interval '15 minutes', 'Cắt móng'),
                       (?, ?, ?, 10000, 'COMPLETED', now()-interval '2 days'+interval '30 minutes', 'Dịch vụ khác')
                """, recent, b.serviceId(), a.staffId(), recent, a.serviceId(), b.staffId());
        String path = QUEUE + "/mine/history";
        var mine = call(HttpMethod.GET, path + "?staffId=" + b.staffId(), a.staffUser(), null, HttpStatus.OK);
        assertThat(mine.findValuesAsText("careResult")).containsExactly("Cắt móng", "Tắm", "Chải lông");
        assertThat(mine.findValuesAsText("bookingId")).containsExactly(recent.toString(), recent.toString(), old.toString());
        assertThat(mine.at("/0/customerName").asText()).isEqualTo(a.customer().fullName());
        assertThat(mine.at("/0/petName").asText()).isNotBlank();
        assertThat(call(HttpMethod.GET, path, b.staffUser(), null, HttpStatus.OK).findValuesAsText("careResult"))
                .containsExactly("Dịch vụ khác");
        call(HttpMethod.GET, path, a.customer(), null, HttpStatus.FORBIDDEN);
        jdbc.update("update staff set is_active=false where id=?", a.staffId());
        assertThat(call(HttpMethod.GET, path, a.staffUser(), null, HttpStatus.OK)).isEmpty();
    }

    private UUID pastCare(Scenario s, int daysAgo, String result) {
        UUID booking = UUID.randomUUID();
        jdbc.update("insert into bookings(id, pet_id, customer_id, status) values (?,?,?,'COMPLETED')",
                booking, s.petId(), s.customer().id());
        jdbc.update("""
                insert into booking_items(booking_id, service_id, unit_price, status, completed_at, care_result)
                values (?, ?, 10000, 'COMPLETED', now()-?*interval '1 day', ?)
                """, booking, s.serviceId(), daysAgo, result);
        return booking;
    }

    @Test
    void noShowEligibilityOnEachRowUsesTheWholeBooking() {
        Scenario s = newScenario("VETERINARIAN");
        TestUser front = newUser("STAFF");
        UUID slot = s.slotIds().getFirst();
        var created = call(HttpMethod.POST, "/api/v1/bookings", s.customer(), Map.of("petId", s.petId(),
                "schedulingMode", "SEQUENTIAL", "items", List.of(
                        Map.of("serviceId", s.serviceId(), "timeSlotId", slot),
                        Map.of("serviceId", "ca4e1000-0000-4000-8000-000000000014", "timeSlotId", slot))), HttpStatus.CREATED);
        UUID id = UUID.fromString(created.path("id").asText());
        assignReserved(id, front);
        String queue = QUEUE + "?date=" + s.date();
        var start = s.date().atTime(8, 0).atZone(ZONE).toInstant();
        org.mockito.Mockito.when(clock.instant()).thenReturn(start.minusSeconds(1));
        assertThat(call(HttpMethod.GET, queue, front, null, HttpStatus.OK)).hasSize(2)
                .allMatch(row -> row.required("canMarkNoShow").isBoolean() && !row.get("canMarkNoShow").booleanValue());
        org.mockito.Mockito.when(clock.instant()).thenReturn(start);
        var rows = call(HttpMethod.GET, queue, front, null, HttpStatus.OK);
        assertThat(rows).hasSize(2).allMatch(row -> row.required("canMarkNoShow").asBoolean());
        assertThat(java.time.Instant.parse(rows.get(1).required("startTime").asText())).isAfter(start);
        call(HttpMethod.POST, QUEUE + "/" + id + "/" + rows.get(0).get("itemId").asText() + "/check-in",
                front, Map.of("slotId", slot), HttpStatus.OK);
        var checkedIn = call(HttpMethod.GET, queue, front, null, HttpStatus.OK);
        assertThat(checkedIn).hasSize(2).allMatch(row -> !row.required("canMarkNoShow").asBoolean());
        assertThat(checkedIn.get(1).path("checkedInAt").asText("")).isEmpty();
        var stale = send(HttpMethod.POST, QUEUE + "/" + id + "/no-show", front.token(), null);
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(stale.getBody()).contains("BOOKING_CUSTOMER_ALREADY_CHECKED_IN");
    }

    @Test
    void receptionCanMarkConfirmedPastAppointmentNoShowWithoutChangingPayment() {
        Scenario s = newScenario("VETERINARIAN");
        TestUser front = newUser("STAFF");
        UUID slot = s.slotIds().getFirst();
        JsonNode created = call(HttpMethod.POST, "/api/v1/bookings", s.customer(),
                bookingBody(s.petId(), s.serviceId(), slot), HttpStatus.CREATED);
        String id = created.path("id").asText();
        call(HttpMethod.POST, "/api/v1/bookings/" + id + "/confirm", s.staffUser(), null, HttpStatus.FORBIDDEN);
        call(HttpMethod.POST, "/api/v1/bookings/" + id + "/confirm", front, null, HttpStatus.OK);
        assignReserved(UUID.fromString(id), front);
        jdbc.update("update time_slots set start_time=now()-interval '1 minute',end_time=now()+interval '29 minutes' where id=?", slot);

        call(HttpMethod.POST, QUEUE + "/" + id + "/no-show", s.customer(), null, HttpStatus.FORBIDDEN);
        JsonNode marked = call(HttpMethod.POST, QUEUE + "/" + id + "/no-show", front, null, HttpStatus.OK);

        assertThat(marked.path("status").asText()).isEqualTo("NO_SHOW");
        assertThat(jdbc.queryForObject("select is_booked from time_slots where id=?", Boolean.class, slot)).isFalse();
        // A past slot cannot be booked over HTTP. Exercise both partial indexes directly.
        var replacement = UUID.randomUUID();
        jdbc.update("insert into bookings(id,pet_id,customer_id) values (?,?,?)", replacement, s.petId(), s.customer().id());
        jdbc.update("insert into booking_items(booking_id,service_id,staff_id,time_slot_id,unit_price) values (?,?,?,?,?)",
                replacement, s.serviceId(), s.staffId(), slot, 150000);
        assertThat(jdbc.queryForObject("select count(*) from booking_items where time_slot_id=?", Integer.class, slot)).isEqualTo(2);
        assertThat(marked.path("paymentStatus").asText()).isEqualTo("UNPAID");
        assertThat(call(HttpMethod.GET, "/api/v1/bookings/" + id, s.customer(), null, HttpStatus.OK)
                .path("status").asText()).isEqualTo("NO_SHOW");
        assertThat(call(HttpMethod.GET, QUEUE + "?date=" + LocalDate.now(ZONE), front, null, HttpStatus.OK))
                .noneMatch(row -> row.path("bookingId").asText().equals(id));
    }

    @Test
    void walkInReservesARealSlotAndRollsBackIfItIsNotToday() {
        Scenario s = newScenario("VETERINARIAN");
        TestUser front = newUser("STAFF");
        String path = QUEUE + "/walk-in/" + s.customer().id();
        UUID slot = s.slotIds().getFirst();
        Map<String, Object> body = bookingBody(s.petId(), s.serviceId(), slot);
        assertThat(call(HttpMethod.POST, QUEUE + "/client-pets", front, Map.of("contact", s.customer().email()),
                HttpStatus.OK).at("/0/id").asText()).isEqualTo(s.petId().toString());
        call(HttpMethod.POST, path, front, body, HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(availableSlotIds(s)).contains(slot);
        org.mockito.Mockito.when(clock.instant()).thenReturn(s.date().atTime(7, 55).atZone(ZONE).toInstant());
        body = Map.of("petId", s.petId(), "schedulingMode", "SEQUENTIAL", "items", List.of(
                Map.of("serviceId", s.serviceId(), "timeSlotId", slot),
                Map.of("serviceId", "ca4e1000-0000-4000-8000-000000000014", "timeSlotId", slot)));
        var booking = call(HttpMethod.POST, path, front, body, HttpStatus.OK);
        assertThat(booking.path("items")).hasSize(2);
        assertThat(jdbc.queryForObject("select count(*) from booking_items where booking_id=? and checked_in_at is not null", Integer.class, UUID.fromString(booking.path("id").asText()))).isEqualTo(2);
        assertThat(booking.path("customerId").asText()).isEqualTo(s.customer().id().toString());
        assertThat(booking.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(call(HttpMethod.GET, QUEUE + "/mine?date=" + s.date(), s.staffUser(), null,
                HttpStatus.OK).at("/0/bookingId").asText()).isEqualTo(booking.path("id").asText());

        org.mockito.Mockito.when(clock.instant()).thenReturn(s.date().atTime(9, 45).atZone(ZONE).toInstant());
        String endpoint = "/api/v1/bookings/" + booking.path("id").asText();
        for (int attempt = 0; attempt < 2; attempt++) {
            var started = call(HttpMethod.POST, endpoint + "/start", s.staffUser(), null, HttpStatus.OK);
            assertThat(started.path("items").findValuesAsText("status"))
                    .containsExactlyInAnyOrder("IN_PROGRESS", "CONFIRMED");
        }
        call(HttpMethod.POST, endpoint + "/complete", s.staffUser(), null, HttpStatus.OK);
        var next = call(HttpMethod.POST, endpoint + "/start", s.staffUser(), null, HttpStatus.OK);
        assertThat(next.path("items").findValuesAsText("status"))
                .containsExactlyInAnyOrder("COMPLETED", "IN_PROGRESS");
    }
}

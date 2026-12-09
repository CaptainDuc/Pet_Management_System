package com.petcare.platform.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class VetAccessTest extends IntegrationTestBase {

    private ResponseEntity<String> readRecords(String token, UUID petId) {
        return send(HttpMethod.GET, "/api/v1/medical/records/pet/" + petId, token, null);
    }

    private ResponseEntity<String> writeRecord(String token, UUID petId) {
        return send(HttpMethod.POST, "/api/v1/medical/records", token,
                Map.of("petId", petId.toString(), "visitDate", LocalDate.now().toString(),
                        "diagnosis", "Viem duong ruot cap", "treatment", "Khang sinh 7 ngay"));
    }

    private void insertRecord(UUID petId) {
        jdbc.update("insert into medical_records (pet_id, diagnosis, treatment, visit_date) "
                + "values (?, 'Viem da', 'Thuoc boi', current_date)", petId);
    }

    @Test
    void ownerSeesRecordsButStrangerAndReceptionistDoNot() {
        TestUser owner = newUser("CUSTOMER");
        TestUser stranger = newUser("CUSTOMER");
        TestUser receptionist = newUser("STAFF");
        TestUser admin = newUser("ADMIN");
        UUID petId = createPet(owner.token());
        insertRecord(petId);

        ResponseEntity<String> byOwner = readRecords(owner.token(), petId);
        assertThat(byOwner.getStatusCode()).as(byOwner.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(byOwner.getBody()).contains("Viem da");

        // Người khác: 404 (trước khi sửa đây là 200, lộ hồ sơ bệnh án)
        assertThat(readRecords(stranger.token(), petId).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        // Lễ tân không có quyền xem nội dung y tế
        assertThat(readRecords(receptionist.token(), petId).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        // Admin xem được
        assertThat(readRecords(admin.token(), petId).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void customerCannotWriteMedicalRecords() {
        TestUser owner = newUser("CUSTOMER");
        UUID petId = createPet(owner.token());

        assertThat(writeRecord(owner.token(), petId).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void assignedCareWorkerCanReadCareNotesButCannotAccessMedicalRecordsOrReception() {
        Scenario s = newScenario("VETERINARIAN");
        String token = s.staffUser().token();
        insertRecord(s.petId());
        UUID bookingId = idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), s.slotIds().getFirst())));
        assignReserved(bookingId, s.admin());
        jdbc.update("update pets set notes = 'Sensitive paws' where id = ?", s.petId());
        jdbc.update("update bookings set notes = 'Call after grooming' where id = ?", bookingId);
        jdbc.update("update booking_items set notes = 'Short trim' where booking_id = ?", bookingId);
        var queue = send(HttpMethod.GET, "/api/v1/bookings/queue/mine?date=" + s.date(), token, null);
        assertThat(queue.getStatusCode()).as(queue.getBody()).isEqualTo(HttpStatus.OK);
        var item = json(queue).at("/data/0");
        assertThat(item.path("petNotes").asText()).isEqualTo("Sensitive paws");
        assertThat(item.path("bookingNotes").asText()).isEqualTo("Call after grooming");
        assertThat(item.path("itemNotes").asText()).isEqualTo("Short trim");
        assertThat(readRecords(token, s.petId()).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(writeRecord(token, s.petId()).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(send(HttpMethod.POST, "/api/v1/medical/vaccinations", token,
                Map.of("petId", s.petId(), "vaccineName", "Rabies", "administeredDate", LocalDate.now().toString()))
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        for (String path : java.util.List.of("/pets", "/invoices", "/bookings", "/bookings/queue?date=" + s.date())) {
            assertThat(send(HttpMethod.GET, "/api/v1" + path, token, null).getStatusCode())
                    .as(path).isEqualTo(HttpStatus.FORBIDDEN);
        }
        assertThat(send(HttpMethod.POST, "/api/v1/bookings/" + bookingId + "/mark-paid", token, null)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where name='CUSTOMER'", s.staffUser().id());
        assertThat(readRecords(token, s.petId()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(send(HttpMethod.GET, "/api/v1/pets/" + s.petId(), token, null).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(readRecords(s.customer().token(), s.petId()).getBody()).contains("Viem da");
    }
}

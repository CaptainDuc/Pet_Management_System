package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClinicFaqTest {
    private final ClinicFaq faq = new ClinicFaq();

    @Test void assistantKeepsVeterinaryWarningWithoutInternalLabels() {
        var response = faq.answer("Chatbot có thay bác sĩ chẩn đoán được không?", List.of()).orElseThrow();
        for (String text : List.of(response.get("answer").toString(), AiChatOrchestrator.DISCLAIMER)) {
            assertThat(text).contains("không thay thế", "bác sĩ thú y")
                    .doesNotContainIgnoringCase("demo").doesNotContain(" AI");
        }
    }

    @Test void distinguishStudioDetailsFromCustomerContactEdits() {
        for (String question : List.of("Đổi địa chỉ giao hàng", "Sửa số điện thoại của tôi", "Thay đổi SĐT"))
            assertThat(ClinicFaq.studioInfo(question)).as(question).isEmpty();
        var info = ClinicFaq.studioInfo("Cho mình xin địa chỉ và giờ mở cửa").orElseThrow();
        assertThat(info.get("sources").toString()).contains("/#dat-lich", "/#gio-cham-soc");
    }

    @Test void priceUsesCurrentActiveCatalogueEntry() {
        CareService service = new CareService();
        service.setName("Tắm sấy");
        service.setBasePrice(new BigDecimal("250000"));
        service.setActive(true);
        var answer = faq.answer("Giá tắm sấy bao nhiêu?", List.of(service)).orElseThrow();
        assertThat(answer.get("answer").toString()).contains("250.000");
        assertThat(answer.get("sources").toString()).contains("sourceUrl=/#dich-vu");
    }

    @Test void hoursAreNotConfusedWithBookableSlots() {
        var answer = faq.answer("Giờ mở cửa của phòng khám?", List.of()).orElseThrow();
        assertThat(answer.get("answer").toString()).contains("08:00–11:30 và 13:00–16:30");
        assertThat(answer.get("sources").toString()).contains("sourceUrl=/#gio-cham-soc");
    }

    @Test void unaccentedNailFilingDoesNotSetAnAppointmentDate() {
        var today = java.time.LocalDate.of(2026, 12, 10);
        assertThat(BookingChatLanguage.parse("mai mong bao nhieu?", today).date()).isNull();
        assertThat(BookingChatLanguage.parse("mai mong sang mai", today).date()).isEqualTo(today.plusDays(1));
    }

    @Test void vaccinationScheduleWaitsForApprovedClinicSource() {
        var answer = faq.answer("Lịch tiêm phòng cho chó con?", List.of()).orElseThrow();
        assertThat(answer.get("answer").toString()).contains("chưa có lịch tiêm");
        assertThat(answer.get("sources")).isEqualTo(List.of());
        assertThat(faq.answer("Lịch chích ngừa cho mèo?", List.of()).orElseThrow().get("answer").toString())
                .contains("chưa có lịch tiêm");
        assertThat(faq.answer("Chó tiêm phòng bao nhiêu mũi?", List.of()).orElseThrow().get("answer").toString())
                .contains("chưa có lịch tiêm");
    }

    @Test void operationalQuestionsLinkToContactOrBooking() {
        var phone = faq.answer("Hotline PetCare là gì?", List.of()).orElseThrow();
        assertThat(phone.get("answer").toString()).contains("0898 520 760");
        assertThat(phone.get("sources").toString()).contains("sourceUrl=/#dat-lich");

        var booking = faq.answer("Chưa có hồ sơ thú cưng thì đặt lịch được không?", List.of()).orElseThrow();
        assertThat(booking.get("answer").toString()).contains("hồ sơ");
        assertThat(booking.get("sources").toString()).contains("sourceUrl=/dashboard?tab=bookings&book=1");

        var slots = faq.answer("Hôm nay hết slot thì sao?", List.of()).orElseThrow();
        assertThat(slots.get("answer").toString()).contains("sáng hôm sau");
    }
}

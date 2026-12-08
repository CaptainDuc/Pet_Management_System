package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClinicFaqTest {
    private final ClinicFaq faq = new ClinicFaq();

    @Test void priceUsesCurrentActiveCatalogueEntry() {
        CareService service = new CareService();
        service.setName("Khám tổng quát");
        service.setBasePrice(new BigDecimal("250000"));
        service.setActive(true);
        var answer = faq.answer("Giá khám tổng quát bao nhiêu?", List.of(service)).orElseThrow();
        assertThat(answer.get("answer").toString()).contains("250.000");
        assertThat(answer.get("sources").toString()).contains("Danh mục dịch vụ");
    }

    @Test void hoursAreNotConfusedWithBookableSlots() {
        var answer = faq.answer("Giờ mở cửa của phòng khám?", List.of()).orElseThrow();
        assertThat(answer.get("answer").toString()).contains("08:00–11:30 và 13:00–16:30");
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

    @Test void extendedClinicQuestionsKeepDocumentedDemoSource() {
        var phone = faq.answer("Hotline PetCare là gì?", List.of()).orElseThrow();
        assertThat(phone.get("answer").toString()).contains("0898 520 760");
        assertThat(phone.get("sources").toString()).contains("clinic-operations-demo-v1.md");

        var booking = faq.answer("Chưa có hồ sơ thú cưng thì đặt lịch được không?", List.of()).orElseThrow();
        assertThat(booking.get("answer").toString()).contains("hồ sơ");
        assertThat(booking.get("sources").toString()).contains("clinic-operations-demo-v1.md");

        var slots = faq.answer("Hôm nay hết slot thì sao?", List.of()).orElseThrow();
        assertThat(slots.get("answer").toString()).contains("sáng hôm sau");
    }
}

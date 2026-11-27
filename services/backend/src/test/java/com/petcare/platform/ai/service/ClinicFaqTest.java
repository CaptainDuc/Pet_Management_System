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
        assertThat(answer.get("answer").toString()).contains("08:00–20:00");
    }

    @Test void vaccinationScheduleWaitsForApprovedClinicSource() {
        var answer = faq.answer("Lịch tiêm phòng cho chó con?", List.of()).orElseThrow();
        assertThat(answer.get("answer").toString()).contains("chưa có lịch tiêm");
        assertThat(answer.get("sources")).isEqualTo(List.of());
        assertThat(faq.answer("Lịch chích ngừa cho mèo?", List.of()).orElseThrow().get("answer").toString())
                .contains("chưa có lịch tiêm");
    }
}

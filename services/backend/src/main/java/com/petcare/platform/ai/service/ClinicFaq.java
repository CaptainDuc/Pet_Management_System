package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;

import java.text.NumberFormat;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Clinic-specific answers must come from approved copy or live catalogue data. */
public final class ClinicFaq {
    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");

    public Optional<Map<String, Object>> answer(String question, List<CareService> services) {
        String q = TriageClassifier.normalize(question);
        if (q.matches(".*(gio mo cua|gio lam viec|may gio|dong cua).*")) {
            return Optional.of(result("PetCare mở cửa 08:00–20:00 hằng ngày. Giờ còn lịch đặt phụ thuộc ca làm việc thực tế.",
                    "Giờ mở cửa PetCare — xác nhận trong yêu cầu tính năng"));
        }
        if (q.matches(".*(gia|bao nhieu|chi phi|bang gia).*")) {
            List<CareService> active = services.stream().filter(CareService::isActive)
                    .filter(item -> item.getName() != null && item.getBasePrice() != null)
                    .sorted(Comparator.comparing(CareService::getName)).toList();
            List<CareService> matched = active.stream()
                    .filter(item -> q.contains(TriageClassifier.normalize(item.getName())))
                    .toList();
            List<CareService> shown = matched.isEmpty() ? active : matched;
            if (shown.isEmpty()) {
                return Optional.of(result("Chưa có giá dịch vụ đang hoạt động để tra cứu. Vui lòng liên hệ PetCare.",
                        "Danh mục dịch vụ hiện hành"));
            }
            NumberFormat numbers = NumberFormat.getIntegerInstance(VIETNAMESE);
            StringBuilder answer = new StringBuilder("Giá niêm yết hiện tại: ");
            for (int i = 0; i < Math.min(shown.size(), 10); i++) {
                if (i > 0) answer.append("; ");
                CareService item = shown.get(i);
                answer.append(item.getName()).append(": ")
                        .append(numbers.format(item.getBasePrice())).append(" đ");
            }
            if (shown.size() > 10) answer.append(". Xem danh mục để biết các dịch vụ còn lại");
            return Optional.of(result(answer.append(". Giá cuối cùng được xác nhận khi đặt lịch.").toString(),
                    "Danh mục dịch vụ hiện hành"));
        }
        if (q.matches(".*(lich tiem|tiem phong|tiem chung|chich ngua|vac xin|vaccine).*")) {
            return Optional.of(result("PetCare chưa có lịch tiêm được bác sĩ duyệt trong kho FAQ. "
                    + "Vui lòng hỏi bác sĩ thú y để lập lịch phù hợp cho thú cưng của bạn.", null));
        }
        return Optional.empty();
    }

    private Map<String, Object> result(String answer, String source) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", "faq");
        result.put("answer", answer);
        result.put("sources", source == null ? List.of() : List.of(Map.of("sourceFile", source)));
        return result;
    }
}

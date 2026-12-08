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
    private static final String DEMO_OPERATIONS = "clinic-operations-demo-v1.md";

    public Optional<Map<String, Object>> answer(String question, List<CareService> services) {
        String q = TriageClassifier.normalize(question);
        if (q.matches(".*(het slot|het lich|kin lich|khong con (gio|khung gio|lich)|khong co gio kham).*")) {
            return Optional.of(result("Nếu hôm nay hết giờ trống, bạn có thể xem lịch sáng hôm sau hoặc liên hệ PetCare. "
                    + "Nếu tình trạng nặng hơn, hãy đến cơ sở thú y đang tiếp nhận ngay.", DEMO_OPERATIONS));
        }
        if (q.matches(".*(khan cap|cap cuu|nguy kich|kham gap).*")
                && q.matches(".*(ngoai gio|dong cua|sau 20|ban dem|buoi toi).*")) {
            return Optional.of(result("Nếu thú cưng cần cấp cứu ngoài giờ, hãy đến cơ sở thú y đang tiếp nhận gần nhất. "
                    + "Không chờ lịch hẹn của PetCare.", DEMO_OPERATIONS));
        }
        if (q.matches(".*(hotline|so dien thoai|so lien he|goi (cho )?petcare|goi (cho )?phong kham).*")) {
            return Optional.of(result("Số điện thoại PetCare trong demo là 0898 520 760.", DEMO_OPERATIONS));
        }
        if (q.matches(".*(tiem|chich ngua|vac xin|vaccine).*")
                && q.matches(".*(mang|cam theo|chuan bi|giay to|lich su|so tiem).*")) {
            return Optional.of(result("Nên mang sổ tiêm hoặc thông tin các mũi trước đó để bác sĩ thú y xem lịch sử tiêm.",
                    DEMO_OPERATIONS, "clinic-vaccination-demo-v1.md"));
        }
        if (q.matches(".*(gio mo cua|gio lam viec|may gio|dong cua|mo cua|lam viec).*")) {
            return Optional.of(result("PetCare mở cửa 08:00–11:30 và 13:00–16:30 hằng ngày. Giờ còn lịch đặt phụ thuộc ca làm việc thực tế.",
                    "Giờ mở cửa PetCare — xác nhận trong yêu cầu tính năng"));
        }
        if (q.matches(".*(lich|hen|gio|phieu|chon ngay|chon gio|dat xong).*")) {
            if (q.matches(".*(\\b(bot|ai)\\b|goi y|da dat|dat xong|giu cho|xac nhan|xem gio trong).*")) {
                return Optional.of(result("Gợi ý của bot chưa phải lịch hẹn đã xác nhận. Bạn cần chọn giờ và xác nhận "
                        + "trong màn hình đặt lịch.", DEMO_OPERATIONS));
            }
            if (q.matches(".*(ho so|tai khoan|chua co|cac buoc|can thong tin|chon ngay|chon gio|khung gio).*")) {
                return Optional.of(result("Bạn cần đăng nhập và có hồ sơ thú cưng; sau đó chọn dịch vụ, ngày và giờ còn trống "
                        + "trong màn hình đặt lịch.", DEMO_OPERATIONS));
            }
        }
        if (q.matches(".*(chi phi|bang gia|\\bphi\\b|niem yet|may tien).*")
                || (q.contains("bao nhieu") && q.matches(".*(gia|tien|dich vu|kham|spa|tam|cat tia).*")
                    && !q.matches(".*(lieu|mg|ml|vien|mui|ngay|gio).*"))
                || (q.matches(".*\\bgia\\b.*")
                    && (question.toLowerCase(Locale.ROOT).contains("giá")
                        || q.matches(".*(dich vu|kham|tiem|spa|tam|cat tia|petcare|phong kham).*")))) {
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
        if (q.matches(".*(chatbot|bot|ai).*(thay bac si|chan doan).*")) {
            return Optional.of(result("Chatbot chỉ tư vấn sơ bộ cho demo môn học và không thay thế thăm khám, "
                    + "chẩn đoán của bác sĩ thú y.", DEMO_OPERATIONS));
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

    private Map<String, Object> result(String answer, String source, String secondSource) {
        Map<String, Object> result = result(answer, source);
        result.put("sources", List.of(Map.of("sourceFile", source), Map.of("sourceFile", secondSource)));
        return result;
    }
}

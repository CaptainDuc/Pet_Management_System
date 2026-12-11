package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.schedule.service.ServiceHours;

import java.text.NumberFormat;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Clinic-specific answers must come from approved copy or live catalogue data. */
public final class ClinicFaq {
    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");
    static final Map<String, String> CATALOG = source("Danh mục dịch vụ hiện hành", "/#dich-vu");
    static final Map<String, String> VACCINATION = source("AAHA – Thông tin về tiêm phòng", "https://www.aaha.org/resources/pet-vaccination/");
    private static final Map<String, String> BOOKING = source("Đặt lịch chăm sóc", "/dashboard?tab=bookings&book=1");
    private static final Map<String, String> CONTACT = source("Liên hệ PetCare Studio", "/#dat-lich");
    private static final Map<String, String> HOURS = source("Giờ chăm sóc tại studio", "/#gio-cham-soc");

    static Map<String, String> source(String label, String url) {
        return Map.of("header", label, "sourceFile", url, "sourceUrl", url);
    }
    static final String VET_REFERRAL = "PetCare Studio chỉ nhận chăm sóc và vệ sinh thú cưng. Để khám hoặc tiêm phòng cho bé, bạn hãy liên hệ trực tiếp phòng khám hoặc bệnh viện thú y.";
    static final String EMERGENCY = "Hãy đưa bé ngay đến cơ sở thú y đang tiếp nhận cấp cứu gần nhất. Nếu có thể, hãy gọi cho cơ sở đó trên đường đi.";
    static final String EMERGENCY_INFO = "PetCare Studio chỉ nhận chăm sóc và vệ sinh. Nếu bé cần cấp cứu, hãy đưa bé ngay đến cơ sở thú y đang tiếp nhận gần nhất.";
    static final String SAME_DAY = "Bạn nên đưa bé đến phòng khám hoặc bệnh viện thú y trong ngày. Nếu tình trạng nặng lên, hãy đến cơ sở thú y đang tiếp nhận cấp cứu ngay.";

    static boolean asksEmergency(String text) {
        String q = BookingChatLanguage.fold(text).replaceAll("\\b(khong|chua) (phai (la )?)?(tinh huong |truong hop )?(khan cap|nguy kich)\\b", "");
        return q.matches(".*\\b(cap cuu|khan cap|nguy kich|kham gap)\\b.*");
    }

    static boolean isClinicalService(String text) {
        String q = BookingChatLanguage.fold(text).replace("kham pha", "");
        return q.matches(".*\\b(kham|kiem tra suc khoe|tiem|chich ngua|vac xin|vacxin|vaccine|vac-xin|xet nghiem|phau thuat|triet san|sieu am|dieu tri|chua benh|cap cuu)\\b.*");
    }

    static boolean requestsVetService(String text) {
        return requestsVetService(text, false);
    }

    static boolean requestsVetService(String text, boolean inBookingChat) {
        String normalized = BookingChatLanguage.fold(text);
        if (normalized.matches(".*\\b(phong kham thu y|benh vien (thu y|thu cung))\\b.*")) return true;
        if (normalized.contains("phong kham") && normalized.matches(".*\\b(hotline|goi|so dien thoai|so lien he)\\b.*")) return true;
        String q = normalized.replace("phong kham", "co so")
                .replaceAll("\\b(da|sau khi) (tiem( phong| chung)?|chich ngua)( vac[- ]?xin| vaccine)?\\b", "");
        if (inBookingChat && isClinicalService(q)) return true;
        boolean appointment = q.matches(".*\\b(dat|book|hen|chot|dang ky|nhan|gia|phi|bao nhieu tien|petcare|studio|o day|ben minh|ben ban|o day co)\\b.*");
        if (q.matches(".*\\b(dat lich|dat hen|hen|gap|book|dang ky)\\b.*\\b(bac si|thu y|benh vien)\\b.*")
                && !q.matches(".*\\b(tam|cat tia|cat mong|go roi|goi combo)\\b.*")) return true;
        if (isClinicalService(q) && (appointment || q.matches("(muon |cho be )?(tiem( phong| chung)?|chich ngua|vac xin|vaccine)( cho .*)?[.!?]*"))) return true;
        return q.matches(".*\\b(kham(?! pha)|cap cuu|triet san|xet nghiem|sieu am|gap bac si|hen bac si|dat lich bac si)\\b.*")
                && !q.matches(".*\\b(so tiem|lich tiem)\\b.*");
    }

    public Optional<Map<String, Object>> answer(String question, List<CareService> services) {
        String q = TriageClassifier.normalize(question);
        if (asksEmergency(question)) return Optional.of(result(EMERGENCY_INFO, null));
        if (requestsVetService(question)) return Optional.of(result(VET_REFERRAL, null));
        if (q.matches(".*(het slot|het lich|kin lich|khong con (gio|khung gio|lich)|khong co gio kham).*")) {
            return Optional.of(result("Nếu hôm nay hết giờ chăm sóc, bạn có thể xem lịch sáng hôm sau hoặc liên hệ studio để hỏi giờ trống.", BOOKING));
        }
        if (q.matches(".*(hotline|so dien thoai|so lien he|goi (cho )?petcare|goi (cho )?phong kham).*")) {
            return Optional.of(result("Bạn có thể gọi studio theo số 0898 520 760 để hỏi về dịch vụ chăm sóc và vệ sinh.", CONTACT));
        }
        if (q.matches(".*(tiem|chich ngua|vac xin|vaccine).*")
                && q.matches(".*(mang|cam theo|chuan bi|giay to|lich su|so tiem).*")) {
            return Optional.of(result("Khi đến cơ sở thú y, bạn nên mang sổ tiêm hoặc thông tin các mũi trước đó để bác sĩ thú y xem lịch sử tiêm.",
                    VACCINATION));
        }
        if (q.matches(".*(gio mo cua|gio lam viec|may gio|dong cua|mo cua|lam viec).*")) {
            return Optional.of(result("PetCare Studio nhận dịch vụ chăm sóc từ " + ServiceHours.displayHours()
                    + " hằng ngày. Giờ còn trống phụ thuộc ca làm việc thực tế.", HOURS));
        }
        if (q.matches(".*(lich|hen|gio|phieu|chon ngay|chon gio|dat xong).*")) {
            if (q.matches(".*(\\b(bot|ai)\\b|goi y|da dat|dat xong|giu cho|xac nhan|xem gio trong).*")) {
                return Optional.of(result("Gợi ý của bot chưa phải lịch hẹn đã xác nhận. Bạn cần chọn giờ và xác nhận "
                        + "trong màn hình đặt lịch.", BOOKING));
            }
            if (q.matches(".*(ho so|tai khoan|chua co|cac buoc|can thong tin|chon ngay|chon gio|khung gio).*")) {
                return Optional.of(result("Bạn cần đăng nhập và có hồ sơ thú cưng; sau đó chọn dịch vụ, ngày và giờ còn trống "
                        + "trong màn hình đặt lịch.", BOOKING));
            }
        }
        var quote = priceQuote(question, services);
        if (quote.isPresent()) {
            var price = quote.get();
            var reply = result(price.answer(), CATALOG);
            if (!price.options().isEmpty()) {
                reply.put("serviceOptions", price.options().stream().map(s -> Map.of("id", s.getId(), "name", s.getName())).toList());
            } else if (!price.selected().isEmpty()) {
                reply.put("serviceIds", price.selected().stream().map(CareService::getId).toList());
            }
            return Optional.of(reply);
        }
        if (q.matches(".*(lich tiem|tiem phong|tiem chung|chich ngua|vac xin|vaccine).*")) {
            return Optional.of(result("PetCare chưa có lịch tiêm được bác sĩ duyệt trong kho FAQ. "
                    + "Vui lòng hỏi bác sĩ thú y để lập lịch phù hợp cho thú cưng của bạn.", null));
        }
        if (q.matches(".*(chatbot|bot|ai).*(thay bac si|chan doan).*")) {
            return Optional.of(result("Chatbot chỉ tư vấn sơ bộ cho demo môn học và không thay thế thăm khám, "
                    + "chẩn đoán của bác sĩ thú y.", null));
        }
        return Optional.empty();
    }

    record PriceQuote(String answer, List<CareService> selected, List<CareService> options) {}

    static Optional<PriceQuote> priceQuote(String question, List<CareService> services) {
        String q = TriageClassifier.normalize(question);
        boolean comboInquiry = q.matches(".*\\b(combo nao|nhung combo|cac combo|co combo( gi| khong)?)\\b.*");
        boolean asksAmount = q.contains("bao nhieu") && !q.matches(".*\\b(lieu|mg|ml|vien|mui|bao nhieu (lan|ngay|tuan|thang|tuoi))\\b.*");
        boolean asksPrice = q.matches(".*\\b(chi phi|bang gia|phi|niem yet|may tien|bao nhieu tien)\\b.*")
                || question.toLowerCase(Locale.ROOT).matches("(?U).*\\b(giá|gia)\\b.*");
        if (!comboInquiry && !asksAmount && !asksPrice) return Optional.empty();
        List<CareService> active = services.stream().filter(CareService::isActive)
                .filter(item -> !isClinicalService(item.getName()))
                .filter(item -> item.getName() != null && item.getBasePrice() != null)
                .sorted(Comparator.comparing(CareService::getName)).toList();
        var mentions = BookingChatSelection.mentions(question, active);
        var candidates = new LinkedHashSet<>(mentions.services());
        candidates.addAll(mentions.alternatives());
        boolean generalPrice = q.matches(".*\\b(dich vu|spa|petcare|phong kham)\\b.*");
        if (!asksPrice && !comboInquiry && candidates.isEmpty() && !generalPrice) return Optional.empty();
        List<CareService> shown = candidates.isEmpty() ? active : List.copyOf(candidates);
        if (comboInquiry && candidates.isEmpty()) {
            return Optional.of(new PriceQuote("Hiện chưa có combo đang nhận đặt.", List.of(), List.of()));
        }
        if (shown.isEmpty()) {
            return Optional.of(new PriceQuote("Chưa có giá dịch vụ đang hoạt động để tra cứu. Vui lòng liên hệ PetCare.", List.of(), List.of()));
        }
        NumberFormat numbers = NumberFormat.getIntegerInstance(VIETNAMESE);
        StringBuilder answer = new StringBuilder("Giá niêm yết hiện tại:");
        int limit = candidates.isEmpty() ? Math.min(shown.size(), 10) : shown.size();
        for (int i = 0; i < limit; i++) {
            CareService item = shown.get(i);
            answer.append("\n").append(item.getName()).append(": ")
                    .append(numbers.format(item.getBasePrice())).append(" đ · ").append(item.getDurationMinutes()).append(" phút");
        }
        if (shown.size() > limit) answer.append("\nXem danh mục để biết các dịch vụ còn lại.");
        if (!mentions.alternatives().isEmpty()) answer.append("\nBạn muốn chọn dịch vụ nào?");
        return Optional.of(new PriceQuote(answer.append("\nGiá cuối cùng được xác nhận khi đặt lịch.").toString(),
                mentions.clarify() ? List.of() : mentions.services(), mentions.alternatives().isEmpty() ? List.of() : shown));
    }

    private Map<String, Object> result(String answer, Map<String, String> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", "faq");
        result.put("answer", answer);
        result.put("sources", source == null ? List.of() : List.of(source));
        return result;
    }

}

package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.BookingChat.Advice;
import com.petcare.platform.ai.dto.BookingChat.PlanWindow;
import java.time.LocalDate;
import java.util.regex.Pattern;

import static com.petcare.platform.ai.service.BookingChatLanguage.*;

/** Time requested for a recommendation, separate from a selected appointment. */
final class PlanTiming {
    private PlanTiming() {}

    private static final Pattern AVAILABILITY = Pattern.compile(
            "\\b(?:con (?:gio|cho|lich)|gio trong|lich trong|gio ranh|nhan vien (?:nao )?(?:con )?(?:ranh|trong)|ai ranh|xem lich|tim gio|co cho)\\b");

    static Details parseTime(String text, LocalDate today) {
        // Do not interpret a duration limit as the start of an appointment.
        String cleaned = text.replaceAll("(?iU)\\b(?:tối đa|toi da|trong vong|trong vòng|không quá|khong qua|dưới|duoi|thời lượng|thoi luong)\\s+\\d+\\s*(?:giờ|gio|h|tiếng|tieng)\\b", " ")
                .replaceAll("(?iU)\\b(?:bé|be|cho)\\s+Mai\\b", " ")
                .replaceAll("(?iU)\\b(?:đổi|chuyển|doi|chuyen) sang\\b", " ")
                .replaceAll("(?iU)\\bcho (?:tôi|toi)\\b", " ");
        return BookingChatLanguage.parse(cleaned, today);
    }

    static boolean requested(String message, Advice previous, LocalDate today) {
        String q = fold(message);
        if (q.matches(".*\\b(mua|san pham|don hang|lich su|huy|doi lich|lich cua toi|sua tam|khan tam|dat lai|xac nhan)\\b.*"))
            return false;
        if (q.matches(".*\\b(chi xem gio|chua dat lich|tim gio|dat lich)\\b.*")
                && !q.matches(".*\\b(goi y|ngan sach|phuong an|de xuat)\\b.*")) return false;
        var time = parseTime(message, today);
        boolean asks = AVAILABILITY.matcher(q).find();
        if (previous != null && previous.services() && !previous.products() && !previous.needs().isEmpty())
            return asks || time.dateMentioned() || time.timeMentioned();
        if (!q.matches(".*\\b(tam|ve sinh|mong|long|tai|go roi|combo|dich vu|care)\\b.*")) return false;
        return (time.dateMentioned() || asks) && (asks || ChatRecommendations.statedBudget(message) != null
                || q.matches(".*\\b(goi y|uu tien|de xuat|so sanh|tu van)\\b.*"));
    }

    static PlanWindow window(Details time, PlanWindow prior) {
        LocalDate date = time.dateMentioned() ? time.date() : prior == null ? null : prior.date();
        if (date == null && !time.timeMentioned()) return prior;
        if (time.timeMentioned()) return new PlanWindow(date, time.period(), time.minute(), time.untilMinute());
        return prior == null ? new PlanWindow(date, "ANY", null, null)
                : new PlanWindow(date, prior.period(), prior.minute(), prior.untilMinute());
    }
}

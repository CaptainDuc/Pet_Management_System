package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.BookingChat.Advice;
import com.petcare.platform.ai.dto.Recommendation.Selection;
import com.petcare.platform.servicecatalog.domain.CareService;
import java.util.*;
import java.util.regex.Pattern;
import static com.petcare.platform.ai.service.BookingChatLanguage.fold;

/** Narrow rewrites used only to read service requests. Keep the original message in chat history. */
final class ServiceLanguage {
    private ServiceLanguage() {}
    private static final Pattern DURATION = Pattern.compile(
            "\\b(toi da|trong vong|khong qua|duoi|thoi luong)\\s*(\\d{1,2})\\s*(?:tieng|gio|h)\\s*(?:(ruoi|\\d{1,2})\\s*(?:phut|p)?)?\\b");
    private static final Pattern CHANGE = Pattern.compile(
            "^(?:minh |toi )?(?:muon )?(?:bo|bot|go|thay|doi) (?!be |sang |ngay |gio |lich |ngan sach |uu tien |lai )(.+?)(?:(?:,? (?:va )?(?:them|bang|thanh|sang) )(.+))?[.!?]*$");

    static String normalize(String message) {
        String text = message.replaceAll("(?iU)\\btầm\\b", "khoảng")
                .replaceAll("(?iU)\\bdùng\\b", "su dung dich vu")
                .replaceAll("(?iU)\\bđúng (?=tắm|cắt|tỉa|chải|vệ sinh|combo)", "chính xác ");
        String q = fold(text);
        if (ChatRecommendations.productIntent(message) || q.matches(".*\\b(lich su|sua tam|khan tam|huy lich|xac nhan)\\b.*"))
            return message;
        String normalized = q.replaceAll("\\b(?:ko|k|khg|hok|hong|khum|khongg)\\b(?= (?:can|muon|cat|tam|ve sinh|lay|lam|uu tien|chon|kem|them|dung|thich|tia|cao|chai|combo|vs|vst|qua)\\b)", "khong")
                .replaceAll("\\b(?:goiy|goii+ y|goi yy+)\\b", "goi y")
                .replaceAll("\\b(?:dv|dvu)\\b", "dich vu")
                .replaceAll("\\bvst\\b", "ve sinh tai")
                .replaceAll("\\bvs (?=tai|rang|chan|mat|ban chan)", "ve sinh ")
                .replaceAll("\\btam+ (?:vs|ve sihn|ve sinhh)\\b", "tam ve sinh")
                .replaceAll("\\btamm+\\b", "tam")
                .replaceAll("\\bcat (?:monng|mogn|mongg|mog)\\b", "cat mong")
                .replaceAll("\\b(?:gia tot nhat|re nhat co the)\\b", "gia thap nhat")
                .replaceAll("(?<=\\d)\\s*(?:p|ph|mins)\\b", " phut")
                .replaceAll("(?<=\\d)\\s+(?:nghin dong|ngan dong|ngan|nghin)\\b", "k")
                .replaceAll("\\b(?:ng mai|ngay maii)\\b", "ngay mai");
        normalized = durations(normalized);
        return normalized.equals(fold(message)) ? message : normalized;
    }

    static String durations(String text) {
        return DURATION.matcher(text).replaceAll(m -> {
            int hours = Integer.parseInt(m.group(2));
            int minutes = m.group(3) == null ? 0 : m.group(3).equals("ruoi") ? 30 : Integer.parseInt(m.group(3));
            return "toi da " + (minutes > 59 ? 0 : hours * 60 + minutes) + " phut";
        });
    }

    static String petSwitch(String text) {
        String q = fold(text).replaceFirst("[?!.]+$", "");
        if (q.matches("(?:doi|chuyen)(?: sang| qua)? be(?: khac)?")) return "";
        var match = Pattern.compile("^(?:doi (?:sang |qua )?|chuyen (?:sang |qua )?|goi y lai cho |con |cho )"
                + "(?:be )?([^,?!.]{1,48}?)(?: thi sao| cung vay| nhu tren)?$").matcher(q);
        return match.matches() ? match.group(1) : null;
    }

    record Edit(Advice advice, String question) {}

    static Edit change(String text, Advice previous, List<CareService> catalog) {
        if (previous == null || !previous.services() || previous.products() || previous.needs().isEmpty()) return null;
        String q = fold(text);
        var edit = CHANGE.matcher(q);
        if (!edit.matches()) return null;
        var old = BookingChatSelection.mentions(edit.group(1), catalog);
        if (old.services().isEmpty() && old.alternatives().isEmpty()) return null;
        if (old.clarify() || old.services().size() != 1)
            return new Edit(null, "Bạn muốn bỏ dịch vụ nào? Hãy ghi rõ một tên dịch vụ nhé.");
        var remove = old.services().getFirst();
        var needs = new LinkedHashSet<>(previous.needs());
        if (!needs.remove(remove.getId())) return new Edit(null, "Dịch vụ này chưa được chọn riêng. Bạn ghi lại các dịch vụ cần làm nhé.");
        var avoid = new HashSet<>(previous.selection().excludedServiceIds());
        avoid.add(remove.getId());
        if (edit.group(2) != null) {
            var replacement = BookingChatSelection.mentions(edit.group(2), catalog);
            if (replacement.clarify() || replacement.services().size() != 1 ||
                    !replacement.services().getFirst().getIncludedServiceIds().isEmpty())
                return new Edit(null, "Bạn muốn thay bằng dịch vụ lẻ nào? Hãy ghi rõ tên dịch vụ nhé.");
            var id = replacement.services().getFirst().getId();
            needs.add(id);
            avoid.remove(id);
        } else if (q.matches("^(?:minh |toi )?(?:muon )?(?:thay|doi) .*")) {
            return new Edit(null, "Bạn muốn thay dịch vụ này bằng dịch vụ nào?");
        }
        if (needs.isEmpty()) return new Edit(null, "Nếu bỏ dịch vụ này thì chưa còn nhu cầu nào. Bạn muốn làm gì cho bé?");
        var limits = ChatRecommendations.parse("goi y lai " + q.replaceAll("\\bthem\\b", " "), previous, () -> List.of());
        var chosen = new Selection(previous.selection().scope(), avoid);
        return new Edit(new Advice(true, false, List.copyOf(needs), Set.of(),
                limits == null ? previous.budget() : limits.budget(), limits == null ? previous.minutes() : limits.minutes(),
                Map.of(), chosen, previous.window(), null), null);
    }
}

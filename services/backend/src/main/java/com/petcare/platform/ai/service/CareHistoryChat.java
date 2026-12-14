package com.petcare.platform.ai.service;

import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.service.PetService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.petcare.platform.ai.service.BookingChatLanguage.fold;
import static com.petcare.platform.ai.service.BookingChatLanguage.names;

@Service
@RequiredArgsConstructor
class CareHistoryChat {
    private final PetService pets;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private static final List<String> SERVICES = List.of("mong", "tam", "tai", "rang", "cat tia",
            "go roi", "chai long", "cao ve sinh", "ban chan", "tuyen hoi", "combo");

    static boolean asked(String question) {
        String q = fold(question);
        if (q.matches(".*\\b(dat lich|dat lai|dat hen|chot lich|tiem phong|chan doan|benh an)\\b.*")) return false;
        if (q.matches(".*\\b(lich su cham soc|lich su dich vu|lich su (cua )?be|ket qua cham soc|ghi chu cham soc|xem lai ghi chu)\\b.*")) return true;
        return q.matches(".*\\b((lan|buoi|dot)( [a-z]+){0,5} (truoc|gan nhat|gan day|cuoi)|hom truoc|da tung|truoc day|lich su)\\b.*")
                && (q.matches(".*\\b(cham soc|dich vu|luu y|ghi chu|ghi nhan|nhan vien|lam gi|lam nhung gi)\\b.*")
                    || !serviceTerms(q).isEmpty());
    }

    static Pet resolve(String question, List<Pet> owned, UUID selectedId) {
        var named = owned.stream().filter(p -> names(question, p.getName())).toList();
        if (named.size() == 1) return named.getFirst();
        if (named.size() > 1) return named.stream().filter(p -> p.getId().equals(selectedId)).findFirst().orElse(null);
        // An unfamiliar name needs an explicit choice even in a one-pet household.
        var mentioned = Pattern.compile("\\b(?:be|cua) (?:ten )?(\\p{L}+)").matcher(fold(question));
        if (mentioned.find() && !List.of("co","da","duoc","nha","cua","minh","can","khi","lan","lam","the","nay","di","luc",
                "cat","tam","ve","chai","cao","nhu","o","la","sau","tai","be","toi","buoi","dich","nhan","shop","em","khong")
                .contains(mentioned.group(1))) return null;
        return selectedId == null ? (owned.size() == 1 ? owned.getFirst() : null)
                : owned.stream().filter(p -> p.getId().equals(selectedId)).findFirst().orElse(null);
    }

    record Summary(String answer, List<UUID> serviceIds) {}

    Summary summary(UUID user, Pet pet, String question) {
        String q = fold(question).replaceAll("(?<![a-z0-9])" + Pattern.quote(fold(pet.getName())) + "(?![a-z0-9])", " ");
        // Match the service on the completed item. A note on a combo belongs to the whole combo.
        var terms = serviceTerms(q);
        var visits = pets.careHistory(user, pet.getId());
        var rows = visits.stream()
                .filter(row -> terms.isEmpty() || terms.stream().anyMatch(term -> names(row.serviceName(), term))).toList();
        if (rows.isEmpty()) return new Summary("Hồ sơ của " + pet.getName() + (terms.isEmpty()
                ? " chưa có dịch vụ đã hoàn tất." : " chưa có dịch vụ đã hoàn tất khớp với câu hỏi này."), List.of());
        boolean history = names(q, "lich su");
        var latest = rows.getFirst().bookingId();
        var reply = new StringBuilder(history ? "Các dịch vụ gần nhất của " : "Ghi nhận lần gần nhất của ")
                .append(pet.getName()).append(":");
        rows.stream().filter(row -> history || row.bookingId().equals(latest)).limit(history ? 5 : Long.MAX_VALUE)
                .forEach(row -> {
                    reply.append("\n• ");
                    if (row.visitAt() != null) reply.append(DATE.format(row.visitAt())).append(" · ");
                    reply.append(row.serviceName());
                    if (row.staffName() != null) reply.append(" · ").append(row.staffName());
                    reply.append("\n").append(row.careResult() == null || row.careResult().isBlank()
                            ? "Nhân viên chưa để lại ghi chú cho dịch vụ này." : "Nhân viên ghi: “" + row.careResult() + "”");
                });
        return new Summary(reply.toString(), visits.stream().filter(row -> row.bookingId().equals(latest))
                .map(PetService.CareVisit::serviceId).distinct().toList());
    }

    private static List<String> serviceTerms(String q) {
        return SERVICES.stream().filter(term -> term.equals("tai")
                ? q.matches(".*\\b(ve sinh|long|rua|ngoay|phan|o) tai\\b.*") : names(q, term)).toList();
    }
}

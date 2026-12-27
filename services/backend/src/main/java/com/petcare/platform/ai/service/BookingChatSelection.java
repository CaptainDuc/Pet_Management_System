package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.service.CatalogService;
import java.util.*;
import java.util.regex.Pattern;
import static com.petcare.platform.ai.service.BookingChatLanguage.fold;

final class BookingChatSelection {
    private BookingChatSelection() {}

    static List<CareService> selected(List<UUID> ids, List<CareService> catalog) {
        var byId = new HashMap<UUID, CareService>();
        catalog.forEach(service -> byId.put(service.getId(), service));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    static void add(List<UUID> ids, CareService service, List<CareService> catalog) {
        var previous = selected(ids, catalog);
        if (ids.contains(service.getId())) return;
        var next = new ArrayList<>(previous);
        next.add(service);
        CatalogService.validateSelection(next);
        ids.add(service.getId());
    }

    record Mentions(List<CareService> services, List<CareService> alternatives, boolean clarify) {}

    static void checkSlotSelection(String text, List<CareService> catalog, List<UUID> previous, List<UUID> proposed) {
        String q = fold(text.replaceAll("(?iu)\\btầm\\b", "khoảng"));
        var stated = mentions(q, catalog).services();
        if (stated.isEmpty() || q.matches("^(bo|go|bot|thay|doi|huy)\\b.*")
                || q.matches(".*\\b(lich su|lan truoc|doi sang|thay bang)\\b.*")) return;
        var allowed = new HashSet<>(previous);
        for (var service : stated) {
            if (!proposed.contains(service.getId()))
                throw new IllegalArgumentException("Giữ đúng dịch vụ khách đã chọn khi tìm giờ.");
            allowed.add(service.getId());
        }
        if (!allowed.containsAll(proposed))
            throw new IllegalArgumentException("Không tự thêm dịch vụ khi tìm giờ.");
    }

    // Language aliases only. Resolve to an active catalog entry, never to inferred prices or coverage.
    private static final Map<Integer,List<String>> ALIASES = Map.ofEntries(
            Map.entry(10, List.of("cat va mai mong", "cat va mai dua mong", "cat mai mong")),
            Map.entry(17, List.of("tam nhanh", "tam say nhanh")),
            Map.entry(19, List.of("tia long mat", "tia mat")),
            Map.entry(20, List.of("ve sinh vung quanh mat")),
            Map.entry(23, List.of("chai bot long rung", "chai long rung")),
            Map.entry(24, List.of("duong long mem muot")),
            Map.entry(25, List.of("quick care")), Map.entry(26, List.of("fresh care")),
            Map.entry(27, List.of("dental care")), Map.entry(28, List.of("paw care")),
            Map.entry(29, List.of("silky coat", "tam duong long")),
            Map.entry(30, List.of("de-shedding", "de shedding", "deshedding")),
            Map.entry(31, List.of("beauty care")));
    private static final Map<UUID,List<String>> BY_ID = new HashMap<>();
    static { ALIASES.forEach((number, aliases) -> BY_ID.put(CareService.catalogId(number), aliases)); }

    static String clarification(String text, List<CareService> catalog) {
        String q = fold(text.replaceAll("(?iu)\\btầm\\b", "khoảng"));
        if (!q.matches(".*\\b(tam|mong|tai|long|chan|mat|care|coat|shedding|combo|cao)\\b.*")
                || q.matches(".*\\b(lich su|lan truoc|da tung|sua tam|khan tam|luoc chai long)\\b.*")) return null;
        var match = mentions(q, catalog);
        if (!match.services().isEmpty() && q.matches(".*\\b(khong (?:muon |can |chon |lay |lam |co )?|dung )(?:tam|cat|mai|cao|ve sinh|duong|tia|chai|u |nho|combo|fresh|quick|paw|dental|silky|beauty|de-shedding).*"))
            return "Mình chưa đổi lựa chọn. Bạn ghi lại chỉ những dịch vụ muốn làm để tránh thêm bước đã loại trừ nhé.";
        if (q.matches(".*\\bcham soc ban chan\\b.*") && match.services().isEmpty()) {
            var options = catalog.stream().filter(s -> Set.of(CareService.catalogId(21), CareService.catalogId(22),
                    CareService.catalogId(28)).contains(s.getId())).map(CareService::getName).toList();
            return options.isEmpty() ? "Bạn mô tả rõ hơn phần chăm sóc bàn chân mong muốn nhé."
                    : "Bạn muốn chọn dịch vụ nào cho bàn chân? " + String.join(", ", options) + ".";
        }
        if (match.clarify() && !match.alternatives().isEmpty()
                && !q.matches(".*\\b(bang gia|gia|bao nhieu|may tien)\\b.*")) {
            String options = String.join(", ", match.alternatives().stream().map(CareService::getName).toList());
            return "Bạn muốn chọn dịch vụ nào trong các mục sau? " + options
                    + ". Hãy ghi rõ tên cùng các dịch vụ khác và giới hạn của bạn nhé.";
        }
        return null;
    }

    static Mentions mentions(String text, List<CareService> catalog) {
        String remaining = fold(text).replace("&", "va");
        var found = new TreeMap<Integer, CareService>();
        // Match full names first so words inside a combo never select another service.
        var terms = new LinkedHashMap<String,CareService>();
        for (var item : catalog) terms.put(fold(item.getName()).replace("&", "va"), item);
        for (var item : catalog)
            for (var alias : BY_ID.getOrDefault(item.getId(), List.of())) terms.putIfAbsent(alias, item);
        for (var name : terms.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed()).toList()) {
            var item = terms.get(name);
            var match = Pattern.compile("\\b" + Pattern.quote(name) + "\\b").matcher(remaining);
            if (match.find()) {
                found.put(match.start(), item);
                remaining = match.replaceAll(" ".repeat(name.length()));
            }
        }
        boolean clarify = false;
        var alternatives = new LinkedHashSet<CareService>();
        for (String alias : List.of("mai mong", "dua mong", "ve sinh tai", "nho long tai", "ve sinh rang",
                "chai long", "go roi", "tuyen hoi", "tam", "cat tia", "cao long", "mong", "combo")) {
            var match = Pattern.compile("\\b" + alias + "\\b").matcher(remaining);
            if (!match.find()) continue;
            boolean wantCombo = alias.equals("combo");
            var candidates = catalog.stream().filter(s -> wantCombo ? !s.getIncludedServiceIds().isEmpty() : s.getIncludedServiceIds().isEmpty())
                    .filter(s -> switch (alias) {
                        case "combo" -> true;
                        case "mai mong", "dua mong" -> BookingChatLanguage.names(s.getName(), "mong")
                                && (BookingChatLanguage.names(s.getName(), "mai") || BookingChatLanguage.names(s.getName(), "dua"));
                        case "ve sinh tai", "nho long tai" -> BookingChatLanguage.names(s.getName(), "tai");
                        default -> BookingChatLanguage.names(s.getName(), alias);
                    }).toList();
            if (candidates.size() == 1) found.put(match.start(), candidates.getFirst());
            else {
                clarify = true;
                alternatives.addAll(candidates);
            }
            remaining = match.replaceAll(" ".repeat(alias.length()));
        }
        return new Mentions(found.values().stream().distinct().toList(), List.copyOf(alternatives),
                clarify || remaining.matches(".*\\b(nhuom|tiem phong|kham benh)\\b.*"));
    }
}

package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;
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
        if (ids.contains(service.getId()) || previous.stream().anyMatch(s -> s.coveredServiceIds().contains(service.getId()))) return;
        var covered = service.coveredServiceIds();
        for (var item : previous) {
            if (covered.contains(item.getId()) || !Collections.disjoint(covered, item.coveredServiceIds())) ids.remove(item.getId());
        }
        ids.add(service.getId());
    }

    record Mentions(List<CareService> services, List<CareService> alternatives, boolean clarify) {}

    static Mentions mentions(String text, List<CareService> catalog) {
        String remaining = fold(text).replace("&", "va");
        var found = new TreeMap<Integer, CareService>();
        // Match full names first so words inside a combo never select another service.
        for (var item : catalog.stream().sorted(Comparator.comparingInt((CareService s) -> s.getName().length()).reversed()).toList()) {
            String name = fold(item.getName()).replace("&", "va");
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

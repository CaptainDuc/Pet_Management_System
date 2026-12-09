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

    record Mentions(List<CareService> services, boolean clarify) {}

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
        for (String alias : List.of("tam", "cat tia", "cao long", "mong", "combo")) {
            var match = Pattern.compile("\\b" + alias + "\\b").matcher(remaining);
            if (!match.find()) continue;
            boolean wantCombo = alias.equals("combo");
            var candidates = catalog.stream().filter(s -> wantCombo ? !s.getIncludedServiceIds().isEmpty() : s.getIncludedServiceIds().isEmpty())
                    .filter(s -> BookingChatLanguage.names(s.getName(), alias)).toList();
            if (candidates.size() == 1) found.put(match.start(), candidates.getFirst());
            else clarify = true;
        }
        return new Mentions(List.copyOf(found.values()), clarify || remaining.matches(".*\\b(nhuom|tiem phong|kham benh)\\b.*"));
    }
}

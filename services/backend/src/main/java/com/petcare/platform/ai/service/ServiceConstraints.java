package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.BookingChat.Advice;
import com.petcare.platform.ai.dto.Recommendation.Scope;
import com.petcare.platform.ai.dto.Recommendation.Selection;
import com.petcare.platform.servicecatalog.domain.CareService;

import java.util.*;
import java.util.regex.Pattern;

import static com.petcare.platform.ai.service.BookingChatLanguage.fold;

/** Extract exclusions before resolving positive mentions. Never send negated work to the booking agent. */
record ServiceConstraints(String text, Selection selection, String clarification, boolean reuse) {
    private ServiceConstraints(String text, Selection selection, String clarification) {
        this(text, selection, clarification, false);
    }
    private static final Pattern NEGATIVE = Pattern.compile(
            "\\b(?:khong (?:muon |can |chon |lay |lam |co |kem |them |thich )?|dung |tranh |loai tru |bo qua )"
            + "(?=tam\\b|cat\\b|mai\\b|cao\\b|tia\\b|chai\\b|go roi\\b|ve sinh\\b|nho\\b|vat\\b|duong\\b|u\\b|combo\\b|fresh care\\b|quick care\\b|dental care\\b|beauty care\\b|paw care\\b|silky coat\\b)");
    private static final Pattern EXACT = Pattern.compile("\\b(?:chi (?:goi y )?(?:dung (?:nhu cau|dich vu)|cac dich vu da chon)|khong (?:them|kem) dich vu|khong co dich vu bo sung)\\b");
    private static final Pattern SINGLES = Pattern.compile("\\b(?:chi (?:chon |dat )?le|chi (?:dat )?dich vu le|khong (?:chon |lay )?combo)\\b");
    private static final String ALL = "goi y lai, xem ca combo";
    private static final String UNCLEAR = "Mình chưa đổi lựa chọn. Bạn ghi rõ tên dịch vụ muốn làm và dịch vụ cần loại trừ nhé.";

    // "dùng" and "đúng" also become "dung" after folding. Keep them out of negative clauses.
    private static String normalized(String text) {
        return fold(text.replaceAll("(?iU)\\btầm\\b", "khoảng")
                .replaceAll("(?iU)\\bdùng\\b", "su dung dich vu")
                .replaceAll("(?iU)\\bđúng (?=tắm|cắt|tỉa|chải|vệ sinh|combo)", "chinh xac "))
                // Keep negation when "sử dụng" separates it from the service name.
                .replaceAll("\\bkhong (?:muon |can )?su dung (?:dich vu ){0,2}", "khong ")
                .replaceAll("\\bkhong (?:muon |can )?lam mong\\b", "khong cat mong")
                .replaceAll("\\bbo (?=cat (?:va mai )?mong\\b)", "bo qua ");
    }

    static String basicBath(String text) {
        return normalized(text).replaceAll("\\btam\\b(?! (?:ve sinh|khu mui|nhanh|say|duong))", "tam ve sinh");
    }

    static boolean applies(String text) {
        var q = normalized(text);
        return q.equals(ALL) || EXACT.matcher(q).find() || SINGLES.matcher(q).find() || NEGATIVE.matcher(q).find();
    }

    static ServiceConstraints read(String message, Advice prior, List<CareService> catalog) {
        String q = normalized(message);
        boolean exact = EXACT.matcher(q).find(), singles = SINGLES.matcher(q).find();
        boolean all = q.equals(ALL);
        if (!exact && !singles && !all && !NEGATIVE.matcher(q).find()) return null;
        if (q.matches(".*\\b(lich su|huy lich|da tung|sua tam|khan tam)\\b.*")) return null;
        q = SINGLES.matcher(EXACT.matcher(q).replaceAll(" ")).replaceAll(" ");
        if (all) q = "goi y lai";
        var negative = NEGATIVE.matcher(q);
        var positive = new StringBuilder();
        var avoid = new HashSet<UUID>();
        int start = 0;
        while (negative.find(start)) {
            positive.append(q, start, negative.start()).append(' ');
            String clause = q.substring(negative.end()).split("[,;.!?]|\\b(?:nhung|thay vao do|ngan sach|toi da|trong vong|khong|uu tien|cho be)\\b|\\d", 2)[0];
            var match = BookingChatSelection.mentions(clause, catalog);
            match.services().forEach(v -> avoid.add(v.getId()));
            match.alternatives().forEach(v -> avoid.add(v.getId()));
            int beforeClause = avoid.size();
            if (clause.matches(".*\\b(?:cat|tia|cat tia) long\\b.*")) {
                catalog.stream().filter(v -> fold(v.getName()).matches(".*\\b(cat tia|tia long|cat long)\\b.*"))
                        .forEach(v -> avoid.add(v.getId()));
            }
            if (avoid.size() == beforeClause && match.services().isEmpty() && match.alternatives().isEmpty()) {
                return new ServiceConstraints("", Selection.DEFAULT, UNCLEAR);
            }
            start = negative.end() + clause.length();
        }
        positive.append(q.substring(start));
        String clean = basicBath(positive.toString());
        var found = BookingChatSelection.mentions(clean, catalog);
        boolean reuse = prior != null && prior.services() && found.services().isEmpty() && !found.clarify();
        if ((!reuse && found.services().isEmpty()) || found.clarify() || (avoid.isEmpty() && !exact && !singles && !all))
            return new ServiceConstraints("", Selection.DEFAULT, UNCLEAR);
        var base = reuse ? prior.selection() : Selection.DEFAULT;
        avoid.addAll(base.excludedServiceIds());
        var scope = singles ? Scope.SINGLES : exact ? Scope.EXACT : all ? Scope.ALL : base.scope();
        return new ServiceConstraints((reuse ? "goi y lai " : "goi y ") + clean, new Selection(scope, avoid), null, reuse);
    }

    Advice apply(Advice advice) {
        if (!reuse || selection.excludedServiceIds().isEmpty()) return advice.withSelection(selection);
        var remaining = advice.needs().stream().filter(id ->
                Collections.disjoint(CareService.expandCoverage(Set.of(id)), selection.excludedServiceIds())).toList();
        return new Advice(true, advice.products(), remaining, advice.categories(), advice.budget(), advice.minutes(),
                advice.productTerms(), selection, advice.window(), null);
    }
}

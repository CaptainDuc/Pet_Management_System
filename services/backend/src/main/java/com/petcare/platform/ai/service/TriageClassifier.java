package com.petcare.platform.ai.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative routing rules; clinical review is required before enabling home monitoring. */
public final class TriageClassifier {
    private static final Pattern DANGER = Pattern.compile(
            "\\b(kho tho|khong tho|ngung tho|tho gap|co giat|bat tinh|ngat xiu|ngo doc|non ra mau|di ngoai ra mau|chay mau nhieu|tai nan|khong di tieu duoc|khong tieu duoc)\\b");
    private static final Pattern SYMPTOM = Pattern.compile(
            "\\b(non|oi|tieu chay|ngua|bo an|khong an|bieng an|an it|rung long|ho|met|sot|dau|kho tho|khong tho|co giat|ngo doc|chay mau|bat tinh)\\b");
    private static final Pattern AGE = Pattern.compile("\\b\\d+\\s*(tuoi|thang tuoi|thang)\\b");
    private static final Pattern DURATION = Pattern.compile(
            "\\b(\\d+\\s*(gio|ngay|tuan)|tu sang|hom nay|hom qua|moi bat dau)\\b");
    private static final Pattern HOME = Pattern.compile("\\b(ngua nhe|ho nhe)\\b");
    private static final Pattern SHORT_DURATION = Pattern.compile("\\b([1-6]\\s*gio|moi bat dau)\\b");

    public record Decision(String urgency, List<String> missing, String reason) {}

    public boolean looksLikeSymptoms(String text) {
        // Disambiguate Vietnamese words before accent folding makes them identical to “ói” or “đau”.
        String normalized = normalize(text == null ? "" : Normalizer.normalize(text, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT).replaceAll("(?U)\\b(ơi|đầu|dầu|đâu|ban dau)\\b", " ")
                .replaceAll("(?U)\\b(tìm|tim|mua|bán|ban|gợi ý|goi y) dau goi\\b", " "))
                .replaceAll("\\b(shop|ban|ad|petcare|bot|studio) oi\\b", "$1")
                .replaceAll("\\bo dau\\b", "o_dau")
                .replaceAll("\\bchich ngua\\b", "tiem_phong")
                .replaceAll("\\bthuoc giam dau\\b", "thuoc_giam_dau")
                .replaceAll("\\bho so\\b", "ho_so")
                .replaceAll("\\b(di|den) dau\\b", "dia_diem");
        return SYMPTOM.matcher(normalized).find() || DANGER.matcher(normalized).find();
    }

    public Decision evaluate(String text, String species, Integer ageMonths, int followUps,
                             boolean homeMonitoringApproved) {
        String normalized = normalize(text);
        Matcher danger = DANGER.matcher(normalized);
        while (danger.find()) {
            if (!clearlyNegated(normalized, danger.start())) {
                return new Decision("emergency", List.of(), danger.group());
            }
        }

        List<String> missing = new ArrayList<>();
        if ((species == null || species.isBlank()) && !normalized.matches(".*\\b(cho|cun|meo)\\b.*")) {
            missing.add("loài");
        }
        if (ageMonths == null && !AGE.matcher(normalized).find()) {
            missing.add("tuổi");
        }
        if (!DURATION.matcher(normalized).find()) {
            missing.add("thời gian triệu chứng kéo dài");
        }
        if (!missing.isEmpty()) {
            return new Decision(followUps >= 2 ? "same_day" : null, missing, "insufficient_details");
        }
        Matcher mild = HOME.matcher(normalized);
        boolean positiveMildSign = false;
        while (mild.find()) {
            if (!clearlyNegated(normalized, mild.start())) positiveMildSign = true;
        }
        if (homeMonitoringApproved && positiveMildSign
                && SHORT_DURATION.matcher(normalized).find()
                && onlyMildSymptoms(normalized)) {
            return new Decision("home_monitor", List.of(), "approved_mild_sign");
        }
        return new Decision("same_day", List.of(), "symptom_review");
    }

    private boolean onlyMildSymptoms(String normalized) {
        String withoutDuration = normalized.replaceAll(DURATION.pattern(), " ");
        Matcher symptoms = SYMPTOM.matcher(withoutDuration);
        while (symptoms.find()) {
            String sign = symptoms.group();
            if (!(sign.equals("ngua") || sign.equals("ho"))
                    || !withoutDuration.substring(symptoms.end()).matches("^ nhe\\b.*")) return false;
        }
        String remaining = normalized.replaceAll(HOME.pattern(), " ")
                .replaceAll(AGE.pattern(), " ").replaceAll(DURATION.pattern(), " ")
                .replaceAll("\\b(meo|cho|cun|be|con|nha|toi|cua|bi|co|dang|va|chi|khoang|tu|luc|moi|bat|dau)\\b", " ")
                .replaceAll("[\\p{Punct}\\s]+", "");
        return remaining.isEmpty();
    }

    private boolean clearlyNegated(String normalized, int start) {
        int clauseStart = Math.max(normalized.lastIndexOf(',', start),
                Math.max(normalized.lastIndexOf('.', start), normalized.lastIndexOf(" nhung ", start)));
        String prefix = normalized.substring(clauseStart + 1, start).trim();
        String[] words = prefix.split("\\s+");
        if (words.length == 0) return false;
        int from = Math.max(0, words.length - 3);
        String nearby = String.join(" ", java.util.Arrays.copyOfRange(words, from, words.length));
        return nearby.matches(".*\\bkhong( co)?\\b\\s*") && !nearby.contains("khong biet");
    }

    static String normalize(String text) {
        if (text == null) return "";
        String value = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd');
        value = value.replaceAll("\\b(ko|k|khg|khongg)\\b", "khong");
        return value.replaceAll("\\s+", " ").trim();
    }
}

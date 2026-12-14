package com.petcare.platform.ai.service;

import java.util.regex.Pattern;

/** Only route clearly care-related questions into the curated public corpus. */
final class CareIntentClassifier {
    private static final Pattern CARE = Pattern.compile(
            "\\b(thuc an|do an|do song|cho an|an gi|hat|pate|dinh duong|khau phan|can nang|beo|"
                    + "nhan|nguyen lieu|quang cao|bao bi|"
                    + "nuoc uong|uong nuoc|vitamin|bo sung|bao quan|tui thuc an|hop dung|bat an|bat nuoc|"
                    + "khay|cat ve sinh|cham soc|don meo|moi ve|chuan bi|chai long|long|cat mong|mong|tai cho|ve sinh tai|"
                    + "rang|do nhai|xuong|thuoc|tac dung phu|lieu|so co la|socola|chocolate|"
                    + "xylitol|keo|hanh|loi bap|nuot|giam dau|dieu tri|tai kham)\\b");
    private static final Pattern TREATMENT = Pattern.compile(
            "\\b(lieu dung|lieu thuoc|bao nhieu (mg|ml|vien|giot)|thuoc gi|ke thuoc|cho uong thuoc nao)\\b");
    private static final Pattern DOSAGE = Pattern.compile(
            "(?i)\\b\\d+(?:[.,]\\d+)?\\s*(?:mg|mcg|ml|vien|giot|mg/kg|ml/kg)\\b");
    private static final Pattern ROUTINE = Pattern.compile(
            "\\b(bao quan|bao bi|tui thuc an|tui hat|cat hat|hat kho|thuc an uot da mo|pate mo nap|hop dung|bat an|bat nuoc|"
                    + "khay cat|khay ve sinh|cat ve sinh|chai long|cat mong|ve sinh tai|tru cao|ban cao|cao (tham|ghe|sofa)|"
                    + "tim do choi|tro choi|cho choi|cun khong muon choi|choi gi voi (cho|cun))\\b");
    private static final Pattern CLINICAL = Pattern.compile(
            "\\b(benh|thuoc|dieu tri|lieu|ngo doc|non|oi|tieu chay|ngua|dau|sot|bo an|chay mau|co giat|kho tho|vet thuong)\\b");

    private CareIntentClassifier() {}

    static boolean isCareQuestion(String text) {
        return CARE.matcher(TriageClassifier.normalize(text)).find() || isRoutineCareQuestion(text);
    }

    static boolean isRoutineCareQuestion(String text) {
        // Keep location questions ("đâu") distinct from pain ("đau") before accent folding.
        String q = TriageClassifier.normalize(text == null ? "" : text.replaceAll("(?iuU)\\bđâu\\b", "vị trí"))
                .replaceAll("\\btai lieu\\b|\\b(o|de) dau\\b", " ");
        return ROUTINE.matcher(q).find() && !CLINICAL.matcher(q).find();
    }

    static boolean asksRoutineAdvice(String text) {
        String q = TriageClassifier.normalize(text);
        if (q.matches(".*\\b(dat lich|mua|ngan sach|gia bao nhieu|chon gio|book)\\b.*")) return false;
        return isRoutineCareQuestion(text) && q.matches(".*\\b(bao quan|giu tui|ve sinh bat|co nen|can lam gi|"
                + "the nao|lam sao|tai sao|ra sao|bao lau mot lan|co ich gi|co can|can giu|bao nhieu|"
                + "o dau|de dau|nen lam gi|choi gi|tro choi nao|loai .* nao)\\b.*");
    }

    static boolean asksForTreatment(String text) {
        return TREATMENT.matcher(TriageClassifier.normalize(text)).find();
    }

    static boolean containsDose(String answer) {
        return DOSAGE.matcher(TriageClassifier.normalize(answer)).find();
    }
}

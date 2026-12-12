package com.petcare.platform.ai.service;

import java.util.regex.Pattern;

/** Only route clearly care-related questions into the curated public corpus. */
final class CareIntentClassifier {
    private static final Pattern CARE = Pattern.compile(
            "\\b(thuc an|do an|do song|cho an|an gi|hat|pate|dinh duong|khau phan|can nang|beo|"
                    + "nhan|nguyen lieu|quang cao|"
                    + "nuoc uong|uong nuoc|vitamin|bo sung|bao quan|tui thuc an|hop dung|bat an|bat nuoc|"
                    + "khay|cat ve sinh|cham soc|don meo|moi ve|chuan bi|chai long|long|cat mong|mong|tai cho|ve sinh tai|"
                    + "rang|do nhai|xuong|thuoc|tac dung phu|lieu|so co la|socola|chocolate|"
                    + "xylitol|keo|hanh|loi bap|nuot|giam dau|dieu tri|tai kham)\\b");
    private static final Pattern TREATMENT = Pattern.compile(
            "\\b(lieu dung|lieu thuoc|bao nhieu (mg|ml|vien|giot)|thuoc gi|ke thuoc|cho uong thuoc nao)\\b");
    private static final Pattern DOSAGE = Pattern.compile(
            "(?i)\\b\\d+(?:[.,]\\d+)?\\s*(?:mg|mcg|ml|vien|giot|mg/kg|ml/kg)\\b");
    private static final Pattern ROUTINE = Pattern.compile(
            "\\b(bao quan|tui thuc an|hop dung|bat an|bat nuoc|khay cat|cat ve sinh|chai long|cat mong|ve sinh tai)\\b");
    private static final Pattern CLINICAL = Pattern.compile(
            "\\b(benh|thuoc|dieu tri|lieu|ngo doc|non|oi|tieu chay|ngua|dau|sot|bo an|chay mau|co giat|kho tho|vet thuong)\\b");

    private CareIntentClassifier() {}

    static boolean isCareQuestion(String text) {
        return CARE.matcher(TriageClassifier.normalize(text)).find();
    }

    static boolean isRoutineCareQuestion(String text) {
        String q = TriageClassifier.normalize(text);
        return ROUTINE.matcher(q).find() && !CLINICAL.matcher(q).find();
    }

    static boolean asksForTreatment(String text) {
        return TREATMENT.matcher(TriageClassifier.normalize(text)).find();
    }

    static boolean containsDose(String answer) {
        return DOSAGE.matcher(TriageClassifier.normalize(answer)).find();
    }
}

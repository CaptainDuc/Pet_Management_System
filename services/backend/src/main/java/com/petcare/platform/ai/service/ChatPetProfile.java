package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.BookingChat.Profile;
import com.petcare.platform.pet.dto.CreatePetRequest;
import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

import static com.petcare.platform.ai.service.BookingChatLanguage.fold;

/** Only explicit details go into the draft. Never derive a birthday from an age. */
final class ChatPetProfile {
    private ChatPetProfile() {}

    static String speciesCode(String value) {
        return switch (fold(value)) {
            case "dog", "cho", "cun" -> "DOG";
            case "cat", "meo" -> "CAT";
            default -> null;
        };
    }

    static String speciesLabel(String value) {
        return switch (Objects.toString(speciesCode(value), "")) {
            case "DOG" -> "Chó";
            case "CAT" -> "Mèo";
            default -> "Chưa rõ loài";
        };
    }

    static String speciesReply(String text) {
        return speciesCode(fold(text).replaceFirst("^(be (nha )?(minh )?)?(la )?", "")
                .replaceFirst("( nhe| a)?[.!]*$", ""));
    }

    private static String capture(String text, String regex) {
        var match = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS).matcher(text);
        return match.find() ? match.group(1).strip() : null;
    }

    static boolean requested(String text) {
        return fold(text).matches(".*\\b(tao|them|dang ky) (moi )?(ho so|thu cung|be|cho|meo)\\b.*");
    }

    static BigDecimal weightIn(String text) {
        String weight = capture(text, "(?<![\\d.,+-])(\\d+(?:[.,]\\d+)?)\\s*(?:kg|ký|kí)\\b");
        if (weight == null && text.matches("(?isU).*\\d\\s*(kg|ký|kí)\\b.*"))
            throw new IllegalArgumentException("Hãy kiểm tra lại cân nặng, ví dụ 4,5 kg.");
        if (weight != null) {
            BigDecimal value = new BigDecimal(weight.replace(',', '.'));
            if (value.signum() <= 0 || value.scale() > 2 || value.compareTo(BigDecimal.valueOf(9999.99)) > 0)
                throw new IllegalArgumentException("Hãy nhập cân nặng dương với tối đa hai chữ số thập phân, ví dụ 4,5 kg.");
            return value;
        }
        return null;
    }

    static String collect(Profile p, String text, boolean initial) {
        String normalized = fold(text);
        boolean awaitingAllergies = !initial && p.name != null && p.species != null && !p.askedAllergies;
        // A cat can be allergic to "lông chó". The allergen is not a species correction.
        String identity = text.split("(?iU)\\b(?:dị ứng|di ung)\\b", 2)[0];
        boolean dog = identity.matches("(?isU).*\\b(dog|cún|cun|chó)\\b.*") || normalized.equals("cho");
        boolean cat = identity.matches("(?isU).*\\b(cat|mèo|meo)\\b.*");
        if (dog != cat) {
            String species = dog ? "DOG" : "CAT";
            if (!species.equals(p.species)) p.breed = null;
            p.species = species;
        }

        try {
            BigDecimal weight = weightIn(text);
            if (weight != null) p.weight = weight;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        String name = capture(text, "\\b(?:tên|ten)(?: là)?\\s*[:=]?\\s+([\\p{L}\\p{M}0-9 -]+?)(?=\\s+(?:là|nặng|giống|chó|mèo|đực|cái|dị ứng|\\d)|[,.;!\\n]|$)");
        if (!initial && name == null && p.name == null) {
            String shortName = capture(text, "^(?:bé )?([\\p{L}\\p{M} -]{1,40}?)(?=,| (?:chó|mèo|\\d)|$)");
            if (shortName != null && !fold(shortName).matches("cho|meo|dog|cat|cun|duc|cai|khong|bo qua|ok|dong y|xac nhan|nang|di ung.*"))
                name = shortName;
        }
        if (name != null && name.length() > 100) return "Tên bé tối đa 100 ký tự.";
        if (name != null && !name.isBlank()) p.name = name;

        if (text.matches("(?isU).*\\bđực\\b.*")) p.gender = "MALE";
        if (text.matches("(?isU).*\\bcái\\b.*")) p.gender = "FEMALE";
        String age = capture(text, "\\b(\\d{1,2}\\s*(?:tuổi|tháng)(?: tuổi)?)\\b");
        if (age != null) p.age = age;
        String breed = capture(text, "\\bgiống\\s*:?\\s+([^,;.\\n]+?)(?=\\s+(?:nặng|đực|cái|\\d)|[,.;\\n]|$)");
        if (breed == null && name != null && !dog && !cat)
            breed = capture(text, Pattern.quote(name) + "\\s*,\\s*([\\p{L} -]+)(?=,|$)");
        if (breed != null && !fold(breed).matches("duc|cai|cho|meo|di ung.*")) p.breed = breed;

        return collectAllergies(p, text, awaitingAllergies);
    }

    // Split contrasting statements and profile fields, but keep lists such as "cá, tôm" intact.
    private static final Pattern CLAUSE = Pattern.compile(
            "(?iU)\\s*(?:\\b(?:nhưng|nhung)\\b|[;!\\n]|\\.(?!\\d)|"
            + "(?:,|\\bvà\\b)\\s*(?=(?:bé|không|chưa|dị ứng|giống|nặng|đực|cái|tên)\\b|\\d)|"
            + "(?=\\bnặng\\s+\\d))\\s*");
    private static final Pattern SHORT_ALLERGEN = Pattern.compile(
            "(?:thit )?(?:ga|bo|vit|cuu|heo|lon|tho)|ca(?: hoi| ngu| trang)?|hai san|tom|cua|muc|"
            + "trung(?: ga| vit)?|sua(?: bo)?|lua mi|dau nanh|dau phong|lac|gao|ngo|gluten|phan hoa|bui");
    private static final String CLARIFY = "Bạn ghi rõ chất gây dị ứng nhé, ví dụ “Dị ứng thịt gà, tôm”. "
            + "Nếu bé không có dị ứng, hãy nhắn “Không dị ứng”.";

    private static String collectAllergies(Profile p, String text, boolean awaiting) {
        List<String> positives = new ArrayList<>();
        boolean none = false;
        for (String raw : CLAUSE.split(text)) {
            String clause = raw.strip();
            String q = fold(clause).replaceFirst("\\s+(?:a|nhe|nha)$", "");
            if (q.isBlank()) continue;
            if (awaiting && q.matches("(?:be )?(?:khong(?: co| bi)?|chua (?:ro|biet)|khong biet)")) {
                none = true;
                continue;
            }
            if (q.contains("di ung")) {
                if (q.indexOf("di ung") != q.lastIndexOf("di ung") || clause.contains("?")
                        || q.matches(".*\\b(?:chua ro|chua biet|khong biet|khong ro|khong chac)\\b.*"))
                    return CLARIFY;
                String before = q.substring(0, q.indexOf("di ung")).strip();
                if (before.matches(".*\\b(?:khong|chua)(?: tung| thay| ghi nhan)?(?: co| bi)?$")) {
                    if (q.matches(".*\\b(?:tru|ngoai|chi|con)\\b.*")) return CLARIFY;
                    none = true;
                    continue;
                }
                String item = capture(clause, "\\b(?:dị ứng|di ung)\\b\\s*[:=]?\\s*(?:(?:với|voi)\\s+)?(.+)$");
                if (item == null || fold(item).matches("(?:gi|gi ca|khong|voi|nao|chua ro|chua biet)")
                        || fold(item).matches(".*\\b(?:khong|chua)\\b.*")) return CLARIFY;
                positives.add(item);
            } else if (awaiting && !text.contains("?") && Arrays.stream(q.split("\\s*(?:,|/|\\bva\\b)\\s*", -1))
                    .allMatch(item -> SHORT_ALLERGEN.matcher(item).matches())) {
                // A bare response must look like an ingredient list, never arbitrary conversation.
                positives.add(clause);
            }
        }
        if (none || !positives.isEmpty()) {
            String result = String.join(", ", positives);
            if (result.length() > 500) return "Thông tin dị ứng tối đa 500 ký tự.";
            p.allergies = result.isEmpty() ? null : result;
            p.askedAllergies = true;
        }
        return null;
    }

    static String prompt(Profile p) {
        if (p.name == null || p.species == null)
            return "Bạn cho mình biết tên và loài của bé nhé. Ví dụ “Bé tên Milo, chó, giống Poodle, đực, 5 kg, 2 tuổi”.";
        if (!p.askedAllergies)
            return "Bé " + p.name + " có dị ứng gì không? Ví dụ “Dị ứng thịt gà”."
                    + (p.weight == null ? " Bạn có thể bổ sung cân nặng theo kg." : "");
        return null;
    }

    static String review(Profile p) {
        return "Kiểm tra hồ sơ trước khi lưu\n" + p.name + " · " + (p.species.equals("DOG") ? "Chó" : "Mèo")
                + (p.breed == null ? "" : " · " + p.breed)
                + (p.gender == null ? "" : p.gender.equals("MALE") ? " · Đực" : " · Cái")
                + (p.weight == null ? "" : "\nCân nặng · " + p.weight + " kg")
                + (p.age == null ? "" : "\nTuổi ghi chú · " + p.age)
                + "\nDị ứng · " + Objects.toString(p.allergies, "Chưa ghi nhận");
    }

    static CreatePetRequest request(Profile p, UUID breedId) {
        var notes = new ArrayList<String>();
        if (breedId == null && p.breed != null) notes.add("Giống " + p.breed);
        if (p.age != null) notes.add("Khi tạo hồ sơ bé " + p.age);
        return new CreatePetRequest(p.name, p.species, breedId, p.gender, null, p.weight, null,
                notes.isEmpty() ? null : String.join(". ", notes), p.allergies);
    }
}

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

    private static String capture(String text, String regex) {
        var match = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS).matcher(text);
        return match.find() ? match.group(1).strip() : null;
    }

    static boolean requested(String text) {
        return fold(text).matches(".*\\b(tao|them|dang ky) (moi )?(ho so|thu cung|be|cho|meo)\\b.*");
    }

    static String collect(Profile p, String text, boolean initial) {
        String normalized = fold(text);
        boolean dog = text.matches("(?isU).*\\b(dog|cún|cun|chó)\\b.*") || normalized.equals("cho");
        boolean cat = text.matches("(?isU).*\\b(cat|mèo|meo)\\b.*");
        if (dog != cat) {
            String species = dog ? "DOG" : "CAT";
            if (!species.equals(p.species)) p.breed = null;
            p.species = species;
        }

        String weight = capture(text, "(?<![\\d.,+-])(\\d+(?:[.,]\\d+)?)\\s*(?:kg|ký|kí)\\b");
        if (weight == null && text.matches("(?isU).*\\d\\s*(kg|ký|kí)\\b.*"))
            return "Hãy kiểm tra lại cân nặng, ví dụ 4,5 kg.";
        if (weight != null) {
            BigDecimal value = new BigDecimal(weight.replace(',', '.'));
            if (value.signum() <= 0 || value.scale() > 2 || value.compareTo(BigDecimal.valueOf(9999.99)) > 0)
                return "Hãy nhập cân nặng dương với tối đa hai chữ số thập phân, ví dụ 4,5 kg.";
            p.weight = value;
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

        String allergies = capture(text, "\\bdị ứng\\s*(?:với\\s+)?[:=]?\\s*(.+)$");
        if (normalized.matches("(be )?khong( co)?( di ung.*)?[.!]?")) {
            p.allergies = null;
            p.askedAllergies = true;
        } else if (normalized.matches("chua ro|khong biet|chua biet")) {
            p.askedAllergies = true;
        } else if (allergies != null || (!initial && !p.askedAllergies && name == null && !dog && !cat
                && weight == null && age == null && breed == null && p.name != null && p.species != null
                && text.matches("[\\p{L} ,;-]+") && !normalized.matches("ok|co|xac nhan|dong y|chua ro|khong biet"))) {
            if (allergies == null) allergies = text.strip();
            if (allergies.length() > 500) return "Thông tin dị ứng tối đa 500 ký tự.";
            p.allergies = allergies;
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

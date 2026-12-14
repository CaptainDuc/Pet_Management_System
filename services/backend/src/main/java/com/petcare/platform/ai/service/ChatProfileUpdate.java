package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.BookingChat.ProfileUpdate;
import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.dto.CreatePetRequest;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

import static com.petcare.platform.ai.service.BookingChatLanguage.fold;

/** Interpret only weight and allergy changes. All other fields come from the persisted pet. */
final class ChatProfileUpdate {
    private ChatProfileUpdate() {}

    static final String HELP = "Bạn muốn sửa cân nặng hay dị ứng? Ví dụ “Bé còn 5 kg”, “Thêm dị ứng tôm” "
            + "hoặc “Hết dị ứng gà”. Để bỏ toàn bộ danh sách, hãy nhắn “Xóa tất cả dị ứng”.";
    private static final Pattern MASS = Pattern.compile("(?iU)\\d\\s*(kg|ký|kí)\\b");
    private static final Pattern ALLERGY = Pattern.compile("(?iU)\\b(?:dị ứng|di ung)\\b");

    static boolean asks(String text) {
        String q = fold(text);
        return q.matches(".*\\b(xem|kiem tra|cho (toi|minh) xem|thong tin) (lai )?(ho so|thong tin (cua )?(be|thu cung))\\b.*")
                || q.matches(".*\\b(can nang|nang bao nhieu|nang may (kg|ky|can)|bao nhieu (kg|ky|can)|nang .* (chua|khong)|di ung (voi )?(gi|nhung gi)|"
                        + "con (bi )?di ung|co (bi )?di ung|di ung.* khong|di ung nao|di ung (cua|hien tai)|danh sach di ung)\\b.*")
                && !q.matches(".*\\b(bao nhieu tien|gia|nen|can lam gi|tai sao|lam sao|dieu tri|goi y|dat lich|mua|tu van|ngan sach)\\b.*");
    }

    static boolean changes(String text) {
        String q = fold(text);
        if (q.matches(".*\\b(mua|tim|goi y|tu van|sua tam)\\b.*") && !q.matches(".*\\b(cap nhat|chinh sua|sua ho so)\\b.*"))
            return false;
        if (q.matches(".*\\b(khong (muon )?(sua|cap nhat|doi)|dung (sua|cap nhat)|hay khong|dung khong)\\b.*")) return false;
        if (q.contains("?") || q.matches(".*\\b(khong|chua|bao nhieu)\\s*[.!]*$")) return false;
        if (q.matches(".*\\b(cap nhat|chinh sua|sua|doi|thay doi|them|xoa|bo|go)\\b.*")
                && (MASS.matcher(text).find() || q.matches(".*\\b(ho so|can nang|di ung|trong luong)\\b.*"))) return true;
        if (q.matches(".*\\b(gia|goi y|dat lich|dich vu|nen|lam sao|tai sao|co con|bao nhieu|duoc khong|dat cho|tu van)\\b.*")) return false;
        return q.matches(".*\\b(het|khong con|khong bi|khong) (bi )?di ung\\b.*")
                || (MASS.matcher(text).find() && q.matches(".*\\b(bay gio|hien tai|gio chi|con|nang|giam|tang)\\b.*"));
    }

    static String weight(BigDecimal kg) {
        return kg == null ? "Chưa ghi nhận" : kg.stripTrailingZeros().toPlainString().replace('.', ',') + " kg";
    }

    private static String allergies(String value) {
        return value == null || value.isBlank() ? "Chưa ghi nhận" : value;
    }

    static String summary(Pet pet) {
        return "Hồ sơ hiện tại của " + pet.getName() + " · " + ChatPetProfile.speciesLabel(pet.getSpecies())
                + "\nCân nặng · " + weight(pet.getWeight()) + "\nDị ứng · " + allergies(pet.getAllergies());
    }

    static Map<String,Object> context(Pet pet) {
        var data = new LinkedHashMap<String,Object>();
        data.put("id", pet.getId());
        data.put("name", pet.getName());
        data.put("species", ChatPetProfile.speciesCode(pet.getSpecies()));
        data.put("weightKg", pet.getWeight());
        data.put("allergies", tags(pet.getAllergies()));
        return data;
    }

    static ProfileUpdate start(Pet pet) {
        return new ProfileUpdate(pet.getId(), pet.getVersion(), pet.getWeight(),
                Objects.toString(pet.getAllergies(), ""), null);
    }

    static ProfileUpdate revise(ProfileUpdate old, String text) {
        var masses = MASS.matcher(text);
        if (masses.find() && (masses.find() || fold(text).matches(".*\\b(giam|tang|bot|them) (duoc )?\\d.*")))
            throw new IllegalArgumentException("Hãy nhập một cân nặng hiện tại, ví dụ “Bé nặng 5 kg”.");
        BigDecimal kg = ChatPetProfile.weightIn(text);
        String next = old.allergies();
        if (ALLERGY.matcher(text).find()) next = updateAllergies(next, text);
        else if (kg == null) throw new IllegalArgumentException(HELP);
        return new ProfileUpdate(old.petId(), old.version(), kg == null ? old.weight() : kg, next, UUID.randomUUID());
    }

    private static List<String> tags(String value) {
        return Arrays.stream(Objects.toString(value, "").split("[,;/\\n]")).map(String::strip)
                .filter(t -> !t.isBlank()).toList();
    }

    private static String key(String tag) {
        return fold(tag).replaceFirst("^thit ", "");
    }

    private static String updateAllergies(String previous, String text) {
        String[] parts = ALLERGY.split(text, -1);
        if (parts.length != 2) throw new IllegalArgumentException("Bạn sửa từng nhóm dị ứng một nhé.");
        String before = fold(parts[0]);
        String after = parts[1].strip()
                .replaceFirst("(?iu)^(?:[:=]|với\\b|voi\\b|thành\\b|là\\b|thêm\\b)\\s*", "")
                .replaceFirst("(?iU)(?:[,.!;]?\\s+(?:rồi|roi|nữa|nhé|nha|ạ|giúp|giup|hãy|cho|cập nhật|cap nhat|nặng|và nặng|và còn|và cập nhật)\\b.*|[.!]+)$", "")
                .strip();
        if (before.matches(".*\\b(chua ro|khong ro|khong chac|khong biet|co phai|khong muon|khong xoa)\\b.*")
                || after.contains("?") || fold(after).matches(".*\\b(khong|chua|ngoai tru|hay la)\\b.*")
                || MASS.matcher(after).find()) throw new IllegalArgumentException(HELP);
        boolean removing = before.matches(".*\\b(het|khong con|khong|xoa|bo|go)( (bi|co|het|tat ca|toan bo|thong tin|danh sach))*$");
        if (removing && (after.isBlank() || fold(after).matches("(gi|gi ca|nao|het|roi|nua|nua roi|tat ca)"))) {
            if (before.matches(".*\\b(xoa|bo|go)( thong tin)?$"))
                throw new IllegalArgumentException("Bạn muốn xóa mục nào? Để xóa hết, hãy nhắn “Xóa tất cả dị ứng”.");
            return "";
        }
        if (after.isBlank() || fold(after).matches("gi|nao|cua .*|voi|thanh|cho .*")) throw new IllegalArgumentException(HELP);
        var requested = tags(after.replaceAll("(?iU)\\s+(?:và|va)\\s+", ","));
        if (requested.isEmpty()) throw new IllegalArgumentException(HELP);
        var entries = new ArrayList<>(tags(previous.replaceAll("(?iU)\\s+(?:và|va)\\s+", ",")));
        if (removing) {
            for (var tag : requested) {
                if (!entries.removeIf(saved -> key(saved).equals(key(tag))))
                    throw new IllegalArgumentException("Không tìm thấy “" + tag + "” trong danh sách. Hãy ghi đúng tên mục cần xóa.");
            }
        } else {
            if (before.matches(".*\\b(doi|thay|dat lai)( danh sach)?$") || fold(parts[1]).startsWith("thanh ")) entries.clear();
            for (var tag : requested) if (entries.stream().noneMatch(saved -> key(saved).equals(key(tag)))) entries.add(tag);
        }
        String result = String.join(", ", entries);
        if (result.length() > 500) throw new IllegalArgumentException("Thông tin dị ứng tối đa 500 ký tự.");
        return result;
    }

    static String review(Pet pet, ProfileUpdate update) {
        var lines = new ArrayList<String>();
        if (!weight(pet.getWeight()).equals(weight(update.weight())))
            lines.add("Cân nặng · " + weight(pet.getWeight()) + " → " + weight(update.weight()));
        if (!allergies(pet.getAllergies()).equals(allergies(update.allergies())))
            lines.add("Dị ứng · " + allergies(pet.getAllergies()) + " → " + allergies(update.allergies()));
        return lines.isEmpty() ? null : "Kiểm tra thay đổi của " + pet.getName() + "\n" + String.join("\n", lines);
    }

    static CreatePetRequest request(Pet pet, ProfileUpdate update) {
        return new CreatePetRequest(pet.getName(), pet.getSpecies(), pet.getBreedId(), pet.getGender(), pet.getDateOfBirth(),
                update.weight(), pet.getPhotoUrl(), pet.getNotes(), update.allergies());
    }
}

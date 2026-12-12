package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.BookingChat.ProfileUpdate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

class ChatProfileUpdateTest {
    private final ProfileUpdate old = new ProfileUpdate(UUID.randomUUID(), 2, BigDecimal.valueOf(8), "thịt gà, cá", null);

    @ParameterizedTest
    @ValueSource(strings = {"Bông hiện tại nặng bao nhiêu kg?", "Bông còn dị ứng gì không?",
            "Bông có dị ứng thịt bò không", "Bông có dị ứng sữa không", "Xem hồ sơ thú cưng"})
    void readsAreNotEdits(String text) {
        assertThat(ChatProfileUpdate.asks(text)).isTrue();
        assertThat(ChatProfileUpdate.changes(text)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bông bây giờ còn 5 kg và hết dị ứng thịt gà rồi, cập nhật giúp tôi.",
            "Bông giờ còn 5 kg và không còn bị dị ứng với thịt gà nữa",
            "Bông giờ nặng 5kg và không còn dị ứng thịt gà, hãy cập nhật giúp tôi"})
    void weightAndSpecificRemoval(String text) {
        assertThat(ChatProfileUpdate.changes(text)).isTrue();
        var change = ChatProfileUpdate.revise(old, text);
        assertThat(change.weight()).isEqualByComparingTo("5");
        assertThat(change.allergies()).isEqualTo("cá");
    }

    @Test void weightDeltaAloneStartsAnEditButNeedsAnAbsoluteValue() {
        assertThat(ChatProfileUpdate.changes("Bông giảm 2 kg")).isTrue();
        assertThatIllegalArgumentException().isThrownBy(() -> ChatProfileUpdate.revise(old, "Bông giảm 2 kg"));
        assertThat(ChatProfileUpdate.revise(old, "Bông giảm xuống còn 6 kg").weight()).isEqualByComparingTo("6");
    }

    @Test void changesOnlyTheRequestedItems() {
        var edited = ChatProfileUpdate.revise(old, "Xóa dị ứng với gà cho Bông");
        assertThat(edited.allergies()).isEqualTo("cá");
        var added = ChatProfileUpdate.revise(edited, "Thêm dị ứng với tôm và cá");
        assertThat(added.allergies()).isEqualTo("cá, tôm");
        assertThat(ChatProfileUpdate.revise(old, "Thay đổi cân nặng thành 5 kg và thêm dị ứng tôm").allergies())
                .isEqualTo("thịt gà, cá, tôm");
        assertThat(added.confirmation()).isNotEqualTo(edited.confirmation());
        assertThat(ChatProfileUpdate.revise(added, "Xóa tất cả dị ứng").allergies()).isEmpty();
        assertThat(ChatProfileUpdate.revise(old, "Bé không còn dị ứng nữa").allergies()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bông giảm 2 kg", "8 kg hay 5 kg", "0 kg", "-5 kg", "5,555 kg",
            "Bỏ dị ứng tôm", "Xóa dị ứng", "Hết dị ứng gà nhưng còn dị ứng cá"})
    void asksForClarificationInsteadOfInventingValues(String text) {
        assertThatIllegalArgumentException().isThrownBy(() -> ChatProfileUpdate.revise(old, text));
    }
}

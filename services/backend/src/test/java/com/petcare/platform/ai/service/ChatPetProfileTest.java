package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.BookingChat.Profile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class ChatPetProfileTest {
    private Profile waitingForAllergies() {
        Profile p = new Profile();
        ChatPetProfile.collect(p, "Tạo hồ sơ mèo tên Miu", true);
        assertThat(ChatPetProfile.prompt(p)).contains("dị ứng");
        return p;
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bé không bị dị ứng gì", "Bé chưa từng bị dị ứng", "Không có ạ",
            "Không ạ", "Bé không bị dị ứng", "Không dị ứng gì cả", "khong di ung", "Chưa biết"})
    void noKnownAllergyLeavesTheFieldEmpty(String reply) {
        var p = waitingForAllergies();
        assertThat(ChatPetProfile.collect(p, reply, false)).isNull();
        assertThat(ChatPetProfile.prompt(p)).isNull();
        assertThat(ChatPetProfile.request(p, null).allergies()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Chào bạn", "Cảm ơn", "Mình muốn đặt lịch sáng mai", "Có",
            "Bé chưa rõ có dị ứng không", "Dị ứng gì?", "Không bị dị ứng trừ gà", "Dị ứng"})
    void unrelatedOrUncertainAnswerDoesNotBecomeAnAllergen(String reply) {
        var p = waitingForAllergies();
        ChatPetProfile.collect(p, reply, false);
        assertThat(p.askedAllergies).isFalse();
        assertThat(p.allergies).isNull();
        assertThat(ChatPetProfile.prompt(p)).contains("dị ứng");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Không dị ứng với cá nhưng dị ứng gà", "Dị ứng gà, không dị ứng với cá",
            "Bé không bị dị ứng cá nhưng bị dị ứng với gà", "Dị ứng gà", "gà"})
    void keepsOnlyThePositiveStatement(String reply) {
        var p = waitingForAllergies();
        assertThat(ChatPetProfile.collect(p, reply, false)).isNull();
        assertThat(ChatPetProfile.request(p, null).allergies()).isEqualTo("gà");
    }

    @Test void weightAndAllergensAreSeparateFields() {
        var p = waitingForAllergies();
        ChatPetProfile.collect(p, "Bé dị ứng với cá, tôm, nặng 4,5 kg", false);
        assertThat(p.allergies).isEqualTo("cá, tôm");
        assertThat(p.weight).isEqualByComparingTo(new BigDecimal("4.5"));
        ChatPetProfile.collect(p, "Bé nặng 4kg, không dị ứng", false);
        assertThat(p.weight).isEqualByComparingTo("4");
        assertThat(p.allergies).isNull();
        assertThat(p.askedAllergies).isTrue();
    }

    @Test void explicitAllergensNeedNotBeOnTheShortAnswerList() {
        var p = waitingForAllergies();
        ChatPetProfile.collect(p, "Dị ứng lông chó", false);
        assertThat(p.species).isEqualTo("CAT");
        assertThat(p.allergies).isEqualTo("lông chó");
    }
}

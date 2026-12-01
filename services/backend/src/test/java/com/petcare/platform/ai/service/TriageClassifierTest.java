package com.petcare.platform.ai.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TriageClassifierTest {
    private final TriageClassifier triage = new TriageClassifier();

    @Test void dangerTakesPriorityOverMissingDetails() {
        assertThat(triage.evaluate("Mèo khó thở, muốn đặt lịch", null, null, 0, false).urgency())
                .isEqualTo("emergency");
    }

    @Test void clearNegationDoesNotTriggerEmergency() {
        assertThat(triage.evaluate("Mèo 2 tuổi ko khó thở nhưng nôn 2 ngày", null, null, 0, false).urgency())
                .isEqualTo("same_day");
    }

    @Test void uncertainNegationStaysConservative() {
        assertThat(triage.evaluate("Không biết mèo có khó thở không", null, null, 0, false).urgency())
                .isEqualTo("emergency");
    }

    @Test void missingSpeciesAgeAndDurationPromptTwiceThenEscalate() {
        assertThat(triage.evaluate("Bé bị nôn", null, null, 0, false).urgency()).isNull();
        assertThat(triage.evaluate("Bé bị nôn", null, null, 1, false).urgency()).isNull();
        assertThat(triage.evaluate("Bé bị nôn", null, null, 2, false).urgency()).isEqualTo("same_day");
    }

    @Test void petProfileSuppliesSpeciesAndAgeButNotDuration() {
        var decision = triage.evaluate("Bé bị ngứa nhẹ", "cat", 24, 0, true);
        assertThat(decision.urgency()).isNull();
        assertThat(decision.missing()).containsExactly("thời gian triệu chứng kéo dài");
    }

    @Test void homeMonitoringRequiresClinicalApproval() {
        assertThat(triage.evaluate("Mèo 2 tuổi ngứa nhẹ 1 giờ", null, null, 0, false).urgency())
                .isEqualTo("same_day");
        assertThat(triage.evaluate("Mèo 2 tuổi ngứa nhẹ 1 giờ", null, null, 0, true).urgency())
                .isEqualTo("home_monitor");
        assertThat(triage.evaluate("Mèo 2 tuổi ngứa nhẹ 1 tuần", null, null, 0, true).urgency())
                .isEqualTo("same_day");
        assertThat(triage.evaluate("Mèo 2 tuổi ngứa nhẹ 1 giờ và không ăn", null, null, 0, true).urgency())
                .isEqualTo("same_day");
        assertThat(triage.evaluate("Mèo 2 tuổi không ngứa nhẹ 1 giờ", null, null, 0, true).urgency())
                .isEqualTo("same_day");
        assertThat(triage.evaluate("Chó 3 tuổi ho nhẹ 2 giờ và ói liên tục", null, null, 0, true).urgency())
                .isEqualTo("same_day");
        assertThat(triage.evaluate("Chó 3 tuổi ho nhẹ 2 giờ và bầm tím", null, null, 0, true).urgency())
                .isEqualTo("same_day");
    }

    @Test void commonNoAccentAndNoBreathingPhrasesAreEmergency() {
        assertThat(triage.evaluate("meo 2 tuoi khong tho", null, null, 0, false).urgency())
                .isEqualTo("emergency");
        assertThat(triage.looksLikeSymptoms("Mèo ngừng thở")).isTrue();
        assertThat(triage.looksLikeSymptoms("Mèo đi ngoài ra máu")).isTrue();
        assertThat(triage.evaluate("Mèo không đi tiểu được", null, null, 0, false).urgency())
                .isEqualTo("emergency");
    }

    @Test void commonNotEatingPhraseIsRecognizedAsSymptom() {
        assertThat(triage.looksLikeSymptoms("Mèo không ăn 2 ngày")).isTrue();
        assertThat(triage.looksLikeSymptoms("bé cún của mình bị biếng ăn rụng lông nhiều")).isTrue();
        assertThat(triage.looksLikeSymptoms("Chó ăn ít và rụng lông")).isTrue();
    }

    @Test void locationQuestionIsNotPainSymptom() {
        assertThat(triage.looksLikeSymptoms("Địa chỉ phòng khám ở đâu?")).isFalse();
        assertThat(triage.looksLikeSymptoms("Lịch chích ngừa cho mèo?")).isFalse();
    }
}

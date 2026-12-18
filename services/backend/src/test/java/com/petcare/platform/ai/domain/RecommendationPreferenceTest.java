package com.petcare.platform.ai.domain;

import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;
import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static org.assertj.core.api.Assertions.*;

class RecommendationPreferenceTest {
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID PET = UUID.randomUUID();
    private static final UUID REQUEST = UUID.randomUUID();
    private static final UUID OPTION = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-17T10:55:03.123456Z");
    private static final Weights BEFORE = Weights.defaults();
    private static final Weights AFTER = new Weights(ONE, ZERO, ZERO);

    private static RecommendationFeedback feedback(List<Criterion> reasons, String alpha, long revision) {
        return new RecommendationFeedback(REQUEST, OPTION, CUSTOMER, PET, reasons, new BigDecimal(alpha),
                BEFORE, AFTER, revision, NOW);
    }

    @Test
    void defaultWeightsMatchV47To34DecimalPlaces() {
        assertThat(BEFORE.wPrice()).isEqualByComparingTo("0.5833333333333333333333333333333333");
        assertThat(BEFORE.wDuration()).isEqualByComparingTo("0.25");
        assertThat(BEFORE.wHistory()).isEqualByComparingTo("0.1666666666666666666666666666666667");
        assertThat(BEFORE.wPrice().add(BEFORE.wDuration()).add(BEFORE.wHistory())).isEqualByComparingTo(ONE);
    }

    @Test
    void zeroAndOneAreValidAndWeightEqualityIgnoresTrailingZeros() {
        assertThat(new Weights(new BigDecimal("1.00"), ZERO, new BigDecimal("0.000"))).isEqualTo(AFTER);
        assertThat(new Weights(ZERO, ONE, ZERO).wDuration()).isEqualTo(ONE);
        assertThat(new Weights(ZERO, ZERO, ONE).wHistory()).isEqualTo(ONE);
        assertThatNullPointerException().isThrownBy(() -> new Weights(ONE, null, ZERO));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.499999999", "0.500000001", "0.500000000000000000000000000000000001"})
    void toleranceIsInclusiveAndDoesNotRoundWeights(String price) {
        var weights = new Weights(new BigDecimal(price), new BigDecimal("0.5"), ZERO);
        assertThat(weights.wPrice()).isEqualByComparingTo(price);
    }

    @ParameterizedTest
    @CsvSource({"-0.0000000001,1,0", "0,1.0000000001,0", "1,0,-0.1",
            "0.499999998999999999999999999999999999,0.5,0",
            "0.500000001000000000000000000000000001,0.5,0", "0,0,0"})
    void invalidIndividualWeightsAndTotalsAreRejected(String price, String duration, String history) {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new Weights(new BigDecimal(price), new BigDecimal(duration), new BigDecimal(history)));
    }

    @Test
    void profileRequiresOwnerPetTimestampsAndNonnegativeCount() {
        var profile = new RecommendationPreference(CUSTOMER, PET, BEFORE, 0, NOW, NOW);
        assertThat(profile.feedbackCount()).isZero();
        assertThat(profile.weights()).isEqualTo(BEFORE);
        assertThat(profile.updatedAt()).isEqualTo(NOW);
        assertThatIllegalArgumentException().isThrownBy(() ->
                new RecommendationPreference(CUSTOMER, PET, BEFORE, -1, NOW, NOW));
        assertThatNullPointerException().isThrownBy(() -> new RecommendationPreference(null, PET, BEFORE, 0, NOW, NOW));
        assertThatNullPointerException().isThrownBy(() -> new RecommendationPreference(CUSTOMER, null, BEFORE, 0, NOW, NOW));
        assertThatNullPointerException().isThrownBy(() -> new RecommendationPreference(CUSTOMER, PET, null, 0, NOW, NOW));
        assertThatNullPointerException().isThrownBy(() -> new RecommendationPreference(CUSTOMER, PET, BEFORE, 0, NOW, null));
        assertThat(profile.toString()).doesNotContain(CUSTOMER.toString(), PET.toString(), BEFORE.wPrice().toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.01", "1.0001", "1.000000000000000000000000000000000001"})
    void alphaMustBePositiveAndAtMostOne(String alpha) {
        assertThatIllegalArgumentException().isThrownBy(() -> feedback(List.of(LOW_PRICE), alpha, 1));
    }

    @Test
    void preservesBothWeightSnapshotsAndRequiresAPositiveRevision() {
        var row = feedback(List.of(LOW_PRICE), "1", Long.MAX_VALUE);
        assertThat(row.beforeWeights()).isEqualTo(BEFORE);
        assertThat(row.afterWeights()).isEqualTo(AFTER);
        assertThat(row.alpha()).isEqualByComparingTo(ONE);
        assertThat(row.profileRevision()).isEqualTo(Long.MAX_VALUE);
        assertThatIllegalArgumentException().isThrownBy(() -> feedback(List.of(LOW_PRICE), "0.1", 0));
        assertThatNullPointerException().isThrownBy(() ->
                new RecommendationFeedback(REQUEST, OPTION, CUSTOMER, PET, List.of(LOW_PRICE), ONE, BEFORE, null, 1, NOW));
        assertThat(row.toString()).doesNotContain(CUSTOMER.toString(), PET.toString(), "LOW_PRICE");
        assertThat(BEFORE.toString()).doesNotContain(BEFORE.wPrice().toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"LOW_PRICE", "SHORT_DURATION", "FAMILIAR_SERVICE", "LOW_PRICE,SHORT_DURATION",
            "LOW_PRICE,FAMILIAR_SERVICE", "SHORT_DURATION,FAMILIAR_SERVICE", "LOW_PRICE,SHORT_DURATION,FAMILIAR_SERVICE"})
    void canonicalizesAllSevenReasonSetsAllowedByV47(String expected) {
        var reasons = Arrays.stream(expected.split(",")).map(Criterion::valueOf).toList();
        var input = new ArrayList<>(reasons.reversed());
        var row = feedback(input, "0.1", 1);
        input.clear();
        assertThat(row.reasons()).containsExactlyElementsOf(reasons);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> row.reasons().clear());
    }

    @Test
    void rejectsMissingUnknownAndDuplicateFeedbackReasons() {
        assertThatIllegalArgumentException().isThrownBy(() -> feedback(List.of(), "0.1", 1));
        assertThatIllegalArgumentException().isThrownBy(() -> feedback(List.of(LOW_PRICE, LOW_PRICE), "0.1", 1));
        assertThatIllegalArgumentException().isThrownBy(() -> Criterion.valueOf("UNKNOWN"));
        assertThatNullPointerException().isThrownBy(() -> feedback(Arrays.asList(LOW_PRICE, null), "0.1", 1));
        assertThatNullPointerException().isThrownBy(() -> feedback(null, "0.1", 1));
    }
}

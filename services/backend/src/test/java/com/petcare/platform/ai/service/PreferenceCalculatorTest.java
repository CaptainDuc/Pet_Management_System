package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;
import static com.petcare.platform.ai.service.PreferenceCalculator.*;
import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static org.assertj.core.api.Assertions.*;

class PreferenceCalculatorTest {
    private static final Weights START = Weights.defaults();
    private static final List<Criterion> PRICE = List.of(LOW_PRICE);
    private static final List<Criterion> TIME = List.of(SHORT_DURATION);
    private static final List<Criterion> ALL = List.of(LOW_PRICE, SHORT_DURATION, FAMILIAR_SERVICE);
    private static final List<BigDecimal> ALPHAS = List.of(new BigDecimal("0.01"), new BigDecimal("0.05"),
            DEFAULT_ALPHA, new BigDecimal("0.2"), new BigDecimal("0.5"), ONE);
    private static final MathContext REFERENCE = new MathContext(80, RoundingMode.HALF_EVEN);
    // For these alphas a local error <= 2e-34 is damped by at most 0.99 per step.
    private static final BigDecimal SERIES_TOLERANCE = new BigDecimal("2e-32");
    private static final BigDecimal STEP_TOLERANCE = new BigDecimal("2e-34");

    private static Weights weights(String price, String duration, String history) {
        return new Weights(new BigDecimal(price), new BigDecimal(duration), new BigDecimal(history));
    }

    private static void assertWeights(Weights actual, Weights expected) {
        assertThat(actual.wPrice()).as("price").isEqualByComparingTo(expected.wPrice());
        assertThat(actual.wDuration()).as("duration").isEqualByComparingTo(expected.wDuration());
        assertThat(actual.wHistory()).as("history").isEqualByComparingTo(expected.wHistory());
    }

    private record Example(List<Criterion> reasons, Weights target, Weights first) {}

    private static List<Example> examples() {
        var third = ONE.divide(BigDecimal.valueOf(3), REFERENCE);
        return List.of(
                new Example(PRICE, new Weights(ONE, ZERO, ZERO), weights("0.625", "0.225", "0.15")),
                new Example(TIME, new Weights(ZERO, ONE, ZERO), weights("0.525", "0.325", "0.15")),
                new Example(List.of(FAMILIAR_SERVICE), new Weights(ZERO, ZERO, ONE), weights("0.525", "0.225", "0.25")),
                new Example(List.of(LOW_PRICE, SHORT_DURATION), weights("0.5", "0.5", "0"),
                        weights("0.575", "0.275", "0.15")),
                new Example(List.of(LOW_PRICE, FAMILIAR_SERVICE), weights("0.5", "0", "0.5"),
                        weights("0.575", "0.225", "0.20")),
                new Example(List.of(SHORT_DURATION, FAMILIAR_SERVICE), weights("0", "0.5", "0.5"),
                        weights("0.525", "0.275", "0.20")),
                new Example(ALL, new Weights(third, third, third), weights("0.5583333333333333333333333333333333",
                        "0.2583333333333333333333333333333333", "0.1833333333333333333333333333333333")));
    }

    @Test
    void startsFromFullV1Ratios() {
        assertThat(DEFAULT_ALPHA).isEqualByComparingTo("0.1");
        assertWeights(START, weights("0.5833333333333333333333333333333333", "0.25",
                "0.1666666666666666666666666666666667"));
    }

    @ParameterizedTest
    @MethodSource("examples")
    void sevenVectorsAndFirstSteps(Example example) {
        var reasons = example.reasons();
        var target = example.target();
        var vector = feedbackVector(reasons);
        assertWeights(vector, new Weights(target.wPrice().round(MathContext.DECIMAL128),
                target.wDuration().round(MathContext.DECIMAL128), target.wHistory().round(MathContext.DECIMAL128)));
        assertWeights(update(START, reasons, DEFAULT_ALPHA), example.first());
        assertWeights(update(START, reasons, new BigDecimal("1.00")), vector);

        var repeated = new ArrayList<>(reasons.reversed());
        repeated.add(reasons.getFirst());
        var original = List.copyOf(repeated);
        var canonical = canonicalReasons(repeated);
        assertWeights(feedbackVector(repeated), vector);
        assertWeights(update(START, reasons.reversed(), DEFAULT_ALPHA), example.first());
        assertWeights(update(START, repeated, DEFAULT_ALPHA), example.first());
        assertThat(repeated).containsExactlyElementsOf(original);
        repeated.clear();
        assertThat(canonical).containsExactlyElementsOf(reasons);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(canonical::clear);
    }

    @Test
    void rejectsAbsentInputsAndEmptyReasons() {
        var withNull = Arrays.asList(LOW_PRICE, null);
        assertThatNullPointerException().isThrownBy(() -> update(null, PRICE, DEFAULT_ALPHA));
        assertThatNullPointerException().isThrownBy(() -> update(START, PRICE, null));
        assertThatNullPointerException().isThrownBy(() -> update(START, null, DEFAULT_ALPHA));
        assertThatNullPointerException().isThrownBy(() -> update(START, withNull, DEFAULT_ALPHA));
        assertThatIllegalArgumentException().isThrownBy(() -> update(START, List.of(), DEFAULT_ALPHA));
        assertThatNullPointerException().isThrownBy(() -> feedbackVector(null));
        assertThatNullPointerException().isThrownBy(() -> feedbackVector(withNull));
        assertThatIllegalArgumentException().isThrownBy(() -> feedbackVector(Set.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.01", "1.000000000000000000000000000000000001"})
    void rejectsOutOfRangeAlphaBeforeRounding(String alpha) {
        assertThatIllegalArgumentException().isThrownBy(() -> update(START, PRICE, new BigDecimal(alpha)));
    }

    @Test
    void preservesDecimal128OperationOrderAndDoesNotRenormalize() {
        // Rounding just once at the end would give ...3333 for price instead of ...3332.
        assertWeights(update(START, ALL, new BigDecimal("0.5")), weights("0.4583333333333333333333333333333332",
                "0.2916666666666666666666666666666666", "0.25"));
        var nearLimit = weights("0.500000001", "0.5", "0");
        assertWeights(update(nearLimit, PRICE, DEFAULT_ALPHA), weights("0.5500000009", "0.45", "0"));
        var tiny = new BigDecimal("1e-40");
        assertThat(update(new Weights(ONE, ZERO, ZERO), TIME, tiny).wDuration()).isEqualByComparingTo(tiny);
    }

    @Test
    void fourStepGoldenSequence() {
        var first = update(START, PRICE, DEFAULT_ALPHA);
        assertWeights(first, weights("0.625000", "0.225000", "0.150000"));
        var second = update(first, PRICE, DEFAULT_ALPHA);
        assertWeights(second, weights("0.662500", "0.202500", "0.135000"));
        var third = update(second, TIME, DEFAULT_ALPHA);
        assertWeights(third, weights("0.596250", "0.282250", "0.121500"));
        var fourth = update(third, List.of(FAMILIAR_SERVICE), DEFAULT_ALPHA);
        assertWeights(fourth, weights("0.536625", "0.254025", "0.209350"));
    }

    @Test
    void durationFirstOvertakesPriceOnSixthChange() {
        var w = START;
        for (int i = 0; i < 10; i++) w = update(w, PRICE, DEFAULT_ALPHA);
        assertWeights(w, weights("0.854717316625", "0.087169610025", "0.058113073350"));
        for (int i = 1; i <= 5; i++) {
            w = update(w, TIME, DEFAULT_ALPHA);
            assertThat(w.wPrice()).isGreaterThan(w.wDuration());
        }
        assertWeights(w, weights("0.50470202829389625", "0.46098278302366225", "0.0343151886824415"));
        w = update(w, TIME, DEFAULT_ALPHA);
        assertWeights(w, weights("0.454231825464506625", "0.514884504721296025", "0.03088366981419735"));
        assertThat(w.wDuration()).isGreaterThan(w.wPrice());
    }

    @Test
    void selectedPriceCanFallTowardHalf() {
        var next = update(START, List.of(LOW_PRICE, LOW_PRICE, SHORT_DURATION), DEFAULT_ALPHA);
        assertThat(next.wPrice()).isGreaterThan(new BigDecimal("0.5")).isLessThan(START.wPrice());
        assertWeights(next, weights("0.575", "0.275", "0.15"));
    }

    @Test
    void alternatingFeedbackFavorsTheNewestReasonAndDependsOnOrder() {
        var reversed = update(update(START, TIME, DEFAULT_ALPHA), PRICE, DEFAULT_ALPHA);
        assertWeights(reversed, weights("0.5725", "0.2925", "0.135"));
        var w = START;
        for (int n = 1; n <= 1000; n++) {
            var old = w;
            if (n % 2 == 1) {
                w = update(old, PRICE, DEFAULT_ALPHA);
                assertThat(w.wPrice()).isGreaterThan(old.wPrice());
            } else {
                w = update(old, TIME, DEFAULT_ALPHA);
                assertThat(w.wDuration()).isGreaterThan(old.wDuration());
            }
            checkInvariants(w);
            if (n == 2) {
                assertWeights(w, weights("0.5625", "0.3025", "0.135"));
                assertThat(w.wPrice()).isLessThan(reversed.wPrice());
            }
            if (n == 4) assertWeights(w, weights("0.545625", "0.345025", "0.10935"));
        }
    }

    @Test
    void interleavedProfilesAreIndependentAndInputsStayUnchanged() {
        var other = new Weights(ZERO, ZERO, ONE);
        var a = update(START, PRICE, DEFAULT_ALPHA);
        var b = update(other, TIME, DEFAULT_ALPHA);
        assertWeights(update(a, PRICE, DEFAULT_ALPHA), weights("0.6625", "0.2025", "0.135"));
        assertWeights(update(b, TIME, DEFAULT_ALPHA), weights("0", "0.19", "0.81"));
        assertWeights(a, weights("0.625", "0.225", "0.15"));
        assertWeights(b, weights("0", "0.1", "0.9"));
        assertWeights(START, Weights.defaults());
        assertWeights(other, new Weights(ZERO, ZERO, ONE));
    }

    private static BigDecimal checkInvariants(Weights w) {
        assertThat(w.wPrice()).isBetween(ZERO, ONE);
        assertThat(w.wDuration()).isBetween(ZERO, ONE);
        assertThat(w.wHistory()).isBetween(ZERO, ONE);
        var error = w.wPrice().add(w.wDuration()).add(w.wHistory()).subtract(ONE).abs();
        assertThat(error).isLessThanOrEqualTo(new BigDecimal("1e-9"));
        return error;
    }

    private static BigDecimal distance(Weights a, Weights b) {
        return a.wPrice().subtract(b.wPrice()).abs()
                .max(a.wDuration().subtract(b.wDuration()).abs())
                .max(a.wHistory().subtract(b.wHistory()).abs());
    }

    // Independent interpolation at 80 digits. The target is supplied by the test cases.
    private static Weights interpolate(Weights from, Weights to, BigDecimal fraction) {
        return new Weights(from.wPrice().add(to.wPrice().subtract(from.wPrice()).multiply(fraction), REFERENCE),
                from.wDuration().add(to.wDuration().subtract(from.wDuration()).multiply(fraction), REFERENCE),
                from.wHistory().add(to.wHistory().subtract(from.wHistory()).multiply(fraction), REFERENCE));
    }

    @Test
    void repeatedFeedbackMatchesClosedFormAtEightCheckpoints() {
        var checkpoints = Set.of(0, 1, 3, 5, 10, 20, 100, 1000);
        var maxError = ZERO;
        var maxSumError = ZERO;
        for (var sample : examples()) {
            for (var alpha : ALPHAS) {
                var w = START;
                for (int n = 0; n <= 1000; n++) {
                    if (n > 0) w = update(w, sample.reasons(), alpha);
                    maxSumError = maxSumError.max(checkInvariants(w));
                    if (checkpoints.contains(n)) {
                        // W_n = F + (W_0 - F) * (1 - alpha)^n, including n = 0 for alpha = 1.
                        var retained = ONE.subtract(alpha).pow(n, REFERENCE);
                        var expected = interpolate(sample.target(), START, retained);
                        var error = distance(w, expected);
                        assertThat(error).as("%s alpha=%s n=%s", sample.reasons(), alpha, n)
                                .isLessThanOrEqualTo(SERIES_TOLERANCE);
                        maxError = maxError.max(error);
                    }
                }
            }
        }
        assertThat(maxSumError).isLessThanOrEqualTo(SERIES_TOLERANCE.multiply(BigDecimal.valueOf(3)));
        System.out.printf("Closed form max component error=%s, max sum error=%s%n", maxError, maxSumError);
    }

    @ParameterizedTest
    @MethodSource("examples")
    void convergesMonotonicallyWithoutAFloor(Example sample) {
        var target = sample.target();
        var w = START;
        for (int n = 1; n <= 1000; n++) {
            var next = update(w, sample.reasons(), DEFAULT_ALPHA);
            closer(w.wPrice(), next.wPrice(), target.wPrice());
            closer(w.wDuration(), next.wDuration(), target.wDuration());
            closer(w.wHistory(), next.wHistory(), target.wHistory());
            w = next;
        }
        assertThat(distance(w, target)).isLessThan(new BigDecimal("1e-32"));
    }

    private static void closer(BigDecimal old, BigDecimal next, BigDecimal target) {
        assertThat(next.subtract(target).abs()).isLessThanOrEqualTo(old.subtract(target).abs());
        if (target.signum() == 0) assertThat(next).isPositive().isLessThan(old);
    }

    @Test
    void generatedProfilesAreDeterministicAndStayWithinConvexBounds() {
        var random = new Random(2401L);
        var samples = examples();
        for (int i = 0; i < 128; i++) {
            var x = BigDecimal.valueOf(random.nextInt(1_000_001), 6);
            var y = BigDecimal.valueOf(random.nextInt(1_000_001), 6);
            var start = new Weights(x.min(y), x.subtract(y).abs(), ONE.subtract(x.max(y)));
            for (var sample : samples) {
                for (var alpha : ALPHAS) {
                    var w = update(start, sample.reasons(), alpha);
                    assertWeights(update(start, sample.reasons(), alpha), w);
                    checkInvariants(w);
                    var target = sample.target();
                    convex(w.wPrice(), start.wPrice(), target.wPrice());
                    convex(w.wDuration(), start.wDuration(), target.wDuration());
                    convex(w.wHistory(), start.wHistory(), target.wHistory());
                    assertThat(distance(w, interpolate(start, target, alpha))).isLessThanOrEqualTo(STEP_TOLERANCE);
                }
            }
        }
    }

    private static void convex(BigDecimal actual, BigDecimal old, BigDecimal target) {
        assertThat(actual).isBetween(old.min(target).subtract(STEP_TOLERANCE), old.max(target).add(STEP_TOLERANCE));
    }

    @Test
    void seededMixedSequenceTracksHighPrecisionWithoutResets() {
        var random = new Random(20261218L);
        var samples = examples();
        var w = START;
        var reference = START;
        var maxError = ZERO;
        var maxSumError = ZERO;
        for (int n = 1; n <= 10_000; n++) {
            var sample = samples.get(random.nextInt(samples.size()));
            // Exclude alpha = 1 so a complete replacement cannot hide accumulated error.
            var alpha = ALPHAS.get(random.nextInt(ALPHAS.size() - 1));
            w = update(w, sample.reasons(), alpha);
            reference = interpolate(reference, sample.target(), alpha);
            maxError = maxError.max(distance(w, reference));
            maxSumError = maxSumError.max(checkInvariants(w));
        }
        assertThat(maxError).isLessThanOrEqualTo(SERIES_TOLERANCE);
        assertThat(maxSumError).isLessThanOrEqualTo(SERIES_TOLERANCE.multiply(BigDecimal.valueOf(3)));
        System.out.printf("Seeded sequence max component error=%s, max sum error=%s%n", maxError, maxSumError);
    }
}

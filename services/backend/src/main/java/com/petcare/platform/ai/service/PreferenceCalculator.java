package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;
import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static java.math.MathContext.DECIMAL128;
import static java.util.Objects.requireNonNull;

final class PreferenceCalculator {
    static final BigDecimal DEFAULT_ALPHA = new BigDecimal("0.1");

    private PreferenceCalculator() {}

    /** Deduplicate in V47 order before constructing a feedback record. */
    static List<Criterion> canonicalReasons(Collection<Criterion> reasons) {
        var unique = EnumSet.noneOf(Criterion.class);
        for (var reason : requireNonNull(reasons, "reasons"))
            unique.add(requireNonNull(reason, "reason"));
        if (unique.isEmpty()) throw new IllegalArgumentException("Missing reasons");
        return List.copyOf(unique);
    }

    static Weights feedbackVector(Collection<Criterion> reasons) {
        var selected = canonicalReasons(reasons);
        var share = ONE.divide(BigDecimal.valueOf(selected.size()), DECIMAL128);
        return new Weights(selected.contains(LOW_PRICE) ? share : ZERO,
                selected.contains(SHORT_DURATION) ? share : ZERO,
                selected.contains(FAMILIAR_SERVICE) ? share : ZERO);
    }

    /** One explicit feedback step from the caller's current profile weights. */
    static Weights update(Weights current, Collection<Criterion> reasons, BigDecimal alpha) {
        requireNonNull(current, "current");
        if (requireNonNull(alpha, "alpha").signum() <= 0 || alpha.compareTo(ONE) > 0)
            throw new IllegalArgumentException("Alpha outside (0,1]");

        var target = feedbackVector(reasons);
        var retained = ONE.subtract(alpha, DECIMAL128);
        return new Weights(ema(current.wPrice(), target.wPrice(), retained, alpha),
                ema(current.wDuration(), target.wDuration(), retained, alpha),
                ema(current.wHistory(), target.wHistory(), retained, alpha));
    }

    private static BigDecimal ema(BigDecimal current, BigDecimal target, BigDecimal retained, BigDecimal alpha) {
        // Round each product separately before adding, also in DECIMAL128.
        return retained.multiply(current, DECIMAL128).add(alpha.multiply(target, DECIMAL128), DECIMAL128);
    }
}

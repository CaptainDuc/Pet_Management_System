package com.petcare.platform.ai.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

public record RecommendationPreference(UUID customerId, UUID petId, Weights weights,
                                       long feedbackCount, Instant createdAt, Instant updatedAt,
                                       boolean paused, long resetRevision, long controlVersion) {
    public RecommendationPreference(UUID customerId, UUID petId, Weights weights, long feedbackCount,
                                    Instant createdAt, Instant updatedAt) {
        this(customerId, petId, weights, feedbackCount, createdAt, updatedAt, false, 0, 0);
    }

    public RecommendationPreference {
        requireNonNull(customerId, "customerId");
        requireNonNull(petId, "petId");
        requireNonNull(weights, "weights");
        requireNonNull(createdAt, "createdAt");
        requireNonNull(updatedAt, "updatedAt");
        if (feedbackCount < 0) throw new IllegalArgumentException("Negative feedbackCount");
    }

    // Declaration order is the canonical order of ck_feedback_reasons in V47.
    public enum Criterion { LOW_PRICE, SHORT_DURATION, FAMILIAR_SERVICE }

    public record Weights(BigDecimal wPrice, BigDecimal wDuration, BigDecimal wHistory) {
        private static final BigDecimal TOLERANCE = new BigDecimal("1e-9");

        public Weights {
            wPrice = weight(wPrice, "wPrice");
            wDuration = weight(wDuration, "wDuration");
            wHistory = weight(wHistory, "wHistory");
            var error = wPrice.add(wDuration).add(wHistory).subtract(BigDecimal.ONE).abs();
            if (error.compareTo(TOLERANCE) > 0) throw new IllegalArgumentException("Weights must sum to one");
        }

        private static BigDecimal weight(BigDecimal value, String field) {
            if (requireNonNull(value, field).signum() < 0 || value.compareTo(BigDecimal.ONE) > 0)
                throw new IllegalArgumentException(field + " outside [0,1]");
            return value.stripTrailingZeros();
        }

        public static Weights defaults() {
            var total = BigDecimal.valueOf(60);
            return new Weights(BigDecimal.valueOf(35).divide(total, MathContext.DECIMAL128),
                    BigDecimal.valueOf(15).divide(total, MathContext.DECIMAL128),
                    BigDecimal.valueOf(10).divide(total, MathContext.DECIMAL128));
        }

        @Override public String toString() { return "Weights[redacted]"; }
    }

    @Override public String toString() { return "RecommendationPreference[redacted]"; }
}

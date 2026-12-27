package com.petcare.platform.ai.domain;

import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

public record RecommendationFeedback(UUID recommendationId, UUID optionId, UUID customerId, UUID petId,
                                     List<Criterion> reasons, BigDecimal alpha, Weights beforeWeights,
                                     Weights afterWeights, long profileRevision, Instant createdAt) {
    public RecommendationFeedback {
        requireNonNull(recommendationId, "recommendationId");
        requireNonNull(optionId, "optionId");
        requireNonNull(customerId, "customerId");
        requireNonNull(petId, "petId");
        requireNonNull(beforeWeights, "beforeWeights");
        requireNonNull(afterWeights, "afterWeights");
        requireNonNull(createdAt, "createdAt");
        if (profileRevision < 1) throw new IllegalArgumentException("Expected positive profileRevision");
        if (requireNonNull(alpha, "alpha").signum() <= 0 || alpha.compareTo(BigDecimal.ONE) > 0)
            throw new IllegalArgumentException("Alpha outside (0,1]");

        if (requireNonNull(reasons, "reasons").isEmpty()) throw new IllegalArgumentException("Missing reasons");
        var ordered = EnumSet.noneOf(Criterion.class);
        for (var reason : reasons) {
            if (!ordered.add(requireNonNull(reason, "reason")))
                throw new IllegalArgumentException("Duplicate feedback reason");
        }
        reasons = List.copyOf(ordered);
    }

    @Override public String toString() { return "RecommendationFeedback[redacted]"; }
}

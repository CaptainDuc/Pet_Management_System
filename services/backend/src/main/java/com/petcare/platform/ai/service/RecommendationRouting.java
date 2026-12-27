package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationPreference;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.Ranking;
import com.petcare.platform.ai.domain.RecommendationTracking.RankingMode;
import com.petcare.platform.ai.dto.Recommendation.EngineWeights;
import com.petcare.platform.ai.repository.RecommendationPreferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

import static com.petcare.platform.ai.domain.RecommendationTracking.ModelVersion.*;
import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;

@Component
@RequiredArgsConstructor
class RecommendationRouting {
    private final RecommendationProperties properties;
    private final RecommendationPreferenceRepository preferences;

    Ranking select(UUID customer, UUID pet, Criterion priority, boolean hasHistory, boolean mixed) {
        if (mixed) return v1(MIXED_V1, priority);
        if (!properties.adaptiveEnabled()) return v1(FEATURE_DISABLED, priority);

        RecommendationPreference profile;
        try {
            profile = preferences.findByCustomerAndPet(customer, pet).orElse(null);
        } catch (IllegalArgumentException invalidRow) {
            return v1(INVALID_PROFILE, priority);
        } catch (InvalidDataAccessApiUsageException translated) {
            if (translated.getCause() instanceof IllegalArgumentException) return v1(INVALID_PROFILE, priority);
            throw translated;
        }
        long version = profile == null ? 0 : profile.controlVersion();
        if (profile != null) {
            var w = profile.weights();
            if (!customer.equals(profile.customerId()) || !pet.equals(profile.petId())
                    || !supported(w.wPrice()) || !supported(w.wDuration()) || !supported(w.wHistory()))
                return v1(INVALID_PROFILE, priority);
            if (profile.paused())
                return new Ranking(KNOWLEDGE_BASED_V1, FEATURE_DISABLED, priority, Weights.defaults(), 0, version);
        }

        // A one-turn preference needs no learned weights, including immediately after RESET.
        boolean cold = profile == null || profile.feedbackCount() == profile.resetRevision();
        if (priority != null && (priority != Criterion.FAMILIAR_SERVICE || hasHistory))
            return new Ranking(ADAPTIVE_V2, EXPLICIT_PRIORITY, priority,
                    PreferenceCalculator.feedbackVector(java.util.List.of(priority)), cold ? 0 : profile.feedbackCount(), version);
        if (cold) return new Ranking(KNOWLEDGE_BASED_V1, COLD_START, priority, Weights.defaults(), 0, version);
        return new Ranking(ADAPTIVE_V2, ADAPTIVE, priority, profile.weights(), profile.feedbackCount(), version);
    }

    private static Ranking v1(RankingMode mode, Criterion priority) {
        return new Ranking(KNOWLEDGE_BASED_V1, mode, priority, Weights.defaults(), 0);
    }

    // BigDecimal.toString() preserves tiny EMA terms without padding the mantissa with zeroes.
    private static boolean supported(BigDecimal weight) {
        var wire = weight.toString();
        int exponent = wire.indexOf('E');
        return wire.length() <= 128 && (exponent < 0 || wire.length() - exponent <= 5);
    }

    static EngineWeights weights(Ranking ranking) {
        if (ranking.modelVersion() != ADAPTIVE_V2) return null;
        var w = ranking.weights();
        return new EngineWeights(w.wPrice().toString(), w.wDuration().toString(), w.wHistory().toString());
    }
}

package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationPreference;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.dto.Recommendation.PreferenceUpdate;
import com.petcare.platform.ai.repository.RecommendationFeedbackRepository;
import com.petcare.platform.ai.repository.RecommendationPreferenceRepository;
import com.petcare.platform.pet.repository.PetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.petcare.platform.ai.dto.Recommendation.PreferenceAction.*;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class PetPreferences {
    private static final int PAGE = 10;
    private final PetRepository pets;
    private final RecommendationPreferenceRepository profiles;
    private final RecommendationFeedbackRepository feedback;
    private final RecommendationProperties properties;

    public record Percentages(BigDecimal price, BigDecimal duration, BigDecimal history) {
        private static BigDecimal pct(BigDecimal value) {
            return value.movePointRight(2).setScale(2, RoundingMode.HALF_UP);
        }

        static Percentages from(Weights w) {
            return new Percentages(pct(w.wPrice()), pct(w.wDuration()), pct(w.wHistory()));
        }
    }

    public record Change(long revision, Instant createdAt, List<Criterion> reasons,
                         Percentages before, Percentages after) {}
    public record Profile(UUID petId, boolean available, boolean paused, long version, long feedbackCount,
                          long resetRevision, Percentages weights, List<Change> history, Long nextBefore) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Profile read(UUID customer, UUID pet, Long before) {
        if (pets.findByIdAndActiveTrue(pet).filter(p -> customer.equals(p.getOwnerId())).isEmpty())
            throw missing();
        if (before != null && before <= 0) throw new ResponseStatusException(BAD_REQUEST, "INVALID_REVISION");
        var profile = profiles.findByCustomerAndPet(customer, pet).orElseGet(() ->
                new RecommendationPreference(customer, pet, Weights.defaults(), 0, Instant.EPOCH, Instant.EPOCH));
        return view(profile, before);
    }

    @Transactional
    public Profile update(UUID customer, UUID pet, PreferenceUpdate body) {
        if (pets.lockActiveOwnedPet(customer, pet).isEmpty()) throw missing();
        var profile = profiles.getOrCreateForUpdate(customer, pet);
        if (profile.controlVersion() != body.version() || profile.feedbackCount() != body.feedbackCount())
            throw new ResponseStatusException(CONFLICT, "PREFERENCES_CHANGED");
        boolean reset = body.action() == RESET;
        boolean paused = reset ? profile.paused() : body.action() == PAUSE;
        if (reset || paused != profile.paused()) profile = profiles.changeControls(profile, paused, reset);
        return view(profile, null);
    }

    private Profile view(RecommendationPreference profile, Long before) {
        var rows = feedback.history(profile.customerId(), profile.petId(), before == null ? Long.MAX_VALUE : before, PAGE + 1);
        var changes = rows.stream().limit(PAGE).map(row -> new Change(row.profileRevision(), row.createdAt(),
                row.reasons(), Percentages.from(row.beforeWeights()), Percentages.from(row.afterWeights()))).toList();
        return new Profile(profile.petId(), properties.adaptiveEnabled(), profile.paused(), profile.controlVersion(),
                profile.feedbackCount(), profile.resetRevision(), Percentages.from(profile.weights()), changes,
                rows.size() > PAGE ? changes.getLast().revision() : null);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(NOT_FOUND, "PET_NOT_FOUND");
    }
}

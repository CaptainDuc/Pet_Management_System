package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationFeedback;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationTracking.Request;
import com.petcare.platform.ai.repository.RecommendationFeedbackRepository;
import com.petcare.platform.ai.repository.RecommendationPreferenceRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.pet.repository.PetRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static com.petcare.platform.ai.service.PreferenceCalculator.DEFAULT_ALPHA;
import static com.petcare.platform.ai.service.RecommendationFeedbackService.Failure.*;
import static java.time.temporal.ChronoUnit.MICROS;

@Service
@EnableConfigurationProperties(RecommendationProperties.class)
class RecommendationFeedbackService {
    private final RecommendationTrackingRepository tracking;
    private final RecommendationPreferenceRepository preferences;
    private final RecommendationFeedbackRepository feedback;
    private final PetRepository pets;
    private final RecommendationProperties properties;
    private final Clock clock;

    RecommendationFeedbackService(RecommendationTrackingRepository tracking,
                                  RecommendationPreferenceRepository preferences,
                                  RecommendationFeedbackRepository feedback, PetRepository pets,
                                  RecommendationProperties properties, Clock clock) {
        this.tracking = tracking;
        this.preferences = preferences;
        this.feedback = feedback;
        this.pets = pets;
        this.properties = properties;
        this.clock = clock;
    }

    record FeedbackResult(RecommendationFeedback feedback, boolean duplicate) {}

    enum Failure {
        INVALID_FEEDBACK, RECOMMENDATION_NOT_FOUND, PET_UNAVAILABLE, OPTION_NOT_FOUND, OPTION_NOT_SELECTED,
        FEEDBACK_CONFLICT, ADAPTIVE_DISABLED, FEEDBACK_EXPIRED, FEEDBACK_NOT_ELIGIBLE, FEEDBACK_UNAVAILABLE
    }

    static final class FeedbackException extends IllegalStateException {
        private final Failure failure;

        FeedbackException(Failure failure) {
            super("Cannot submit feedback (" + failure + ")");
            this.failure = failure;
        }

        Failure failure() { return failure; }
    }

    /** The caller supplies the customer ID from the authenticated principal. */
    @Transactional
    public FeedbackResult submitFeedback(UUID authenticatedCustomerId, UUID recommendationId, UUID optionId,
                                         Collection<Criterion> reasons) {
        if (authenticatedCustomerId == null || recommendationId == null || optionId == null)
            throw new FeedbackException(INVALID_FEEDBACK);
        var canonical = validateReasons(reasons);
        var request = lockOwnedRequest(authenticatedCustomerId, recommendationId);
        var existing = feedback.findByRecommendationId(authenticatedCustomerId, recommendationId);
        if (existing.isPresent()) return retry(request, optionId, canonical, existing.get());

        if (!properties.adaptiveEnabled()) throw new FeedbackException(ADAPTIVE_DISABLED);
        if (!FeedbackPolicy.rankingAllowsFeedback(request.ranking().rankingMode()))
            throw new FeedbackException(FEEDBACK_NOT_ELIGIBLE);
        var option = tracking.findOption(authenticatedCustomerId, recommendationId, optionId)
                .orElseThrow(() -> new FeedbackException(OPTION_NOT_FOUND));
        // V47 uq_rec_selected makes this the only possible official selection, even without DISPLAYED.
        var exposure = option.exposure();
        if (exposure.offeredRank() == null || exposure.selectedAt() == null)
            throw new FeedbackException(OPTION_NOT_SELECTED);
        checkWindow(exposure.selectedAt());

        var petId = request.petId();
        var profile = preferences.getOrCreateForUpdate(authenticatedCustomerId, petId);
        if (profile.paused() || profile.controlVersion() != request.ranking().controlVersion())
            throw new FeedbackException(FEEDBACK_NOT_ELIGIBLE);
        var after = PreferenceCalculator.update(profile.weights(), canonical, DEFAULT_ALPHA);
        // Acceptance time is sampled again after any wait for profile initialization or its row lock.
        var acceptedAt = checkWindow(exposure.selectedAt());
        var candidate = new RecommendationFeedback(recommendationId, optionId, authenticatedCustomerId, petId,
                canonical, DEFAULT_ALPHA, profile.weights(), after, Math.incrementExact(profile.feedbackCount()), acceptedAt);
        var result = feedback.insertIfAbsent(candidate);
        if (!result.inserted()) return retry(request, optionId, canonical, result.feedback());

        var updated = preferences.updateWeights(authenticatedCustomerId, petId, profile.feedbackCount(), after);
        if (!result.feedback().equals(candidate) || updated.feedbackCount() != candidate.profileRevision()
                || !updated.weights().equals(after) || !updated.customerId().equals(authenticatedCustomerId)
                || !updated.petId().equals(petId))
            throw new FeedbackException(FEEDBACK_UNAVAILABLE);
        return new FeedbackResult(result.feedback(), false);
    }

    private static List<Criterion> validateReasons(Collection<Criterion> reasons) {
        try {
            return PreferenceCalculator.canonicalReasons(reasons);
        } catch (IllegalArgumentException | NullPointerException | ClassCastException invalid) {
            throw new FeedbackException(INVALID_FEEDBACK);
        }
    }

    private Request lockOwnedRequest(UUID customerId, UUID recommendationId) {
        var petId = tracking.findById(customerId, recommendationId)
                .orElseThrow(() -> new FeedbackException(RECOMMENDATION_NOT_FOUND)).petId();
        if (pets.lockActiveOwnedPet(customerId, petId).isEmpty())
            throw new FeedbackException(PET_UNAVAILABLE);
        return tracking.findForUpdate(customerId, recommendationId)
                .filter(r -> r.customerId().equals(customerId) && r.recommendationId().equals(recommendationId)
                        && r.petId().equals(petId))
                .orElseThrow(() -> new FeedbackException(RECOMMENDATION_NOT_FOUND));
    }

    private static FeedbackResult retry(Request request, UUID optionId, List<Criterion> reasons,
                                        RecommendationFeedback stored) {
        if (!stored.customerId().equals(request.customerId()) || !stored.petId().equals(request.petId())
                || !stored.recommendationId().equals(request.recommendationId()))
            throw new FeedbackException(RECOMMENDATION_NOT_FOUND);
        if (!stored.optionId().equals(optionId) || !stored.reasons().equals(reasons))
            throw new FeedbackException(FEEDBACK_CONFLICT);
        return new FeedbackResult(stored, true);
    }

    private Instant checkWindow(Instant selectedAt) {
        var now = clock.instant().truncatedTo(MICROS);
        if (!FeedbackPolicy.windowOpen(selectedAt, now))
            throw new FeedbackException(now.isBefore(selectedAt) ? FEEDBACK_NOT_ELIGIBLE : FEEDBACK_EXPIRED);
        return now;
    }
}

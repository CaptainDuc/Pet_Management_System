package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.ai.repository.RecommendationFeedbackRepository;
import com.petcare.platform.ai.service.RecommendationFeedbackService.FeedbackException;
import com.petcare.platform.ai.service.RecommendationTrackingService.InteractionException;
import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.repository.PetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.UUID;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class RecommendationInteractions {
    private final RecommendationTrackingService tracking;
    private final RecommendationFeedbackService learning;
    private final RecommendationFeedbackRepository feedback;
    private final PetRepository pets;
    private final RecommendationProperties properties;
    private final Clock clock;

    @Transactional
    public EventResponse record(UUID customer, UUID recommendation, EventRequest body) {
        try {
            var interaction = switch (body.eventType()) {
                case DISPLAYED -> tracking.recordDisplayed(customer, recommendation, body.optionId());
                case SELECTED -> tracking.recordDirectSelection(customer, recommendation, body.optionId());
            };
            // Tracking still holds the active pet and (for SELECTED) request locks here.
            Boolean eligible = null;
            if (body.eventType() == EventType.SELECTED) {
                eligible = properties.adaptiveEnabled() && interaction.rankingAllowsFeedback()
                        && interaction.feedbackWindowOpen(clock.instant())
                        && tracking.allowsLearning(customer, recommendation)
                        && feedback.findByRecommendationId(customer, recommendation).isEmpty();
            }
            return new EventResponse(interaction.recommendationId(), interaction.optionId(), body.eventType(),
                    interaction.recordedAt(), interaction.duplicate(), interaction.feedbackDeadline(), eligible);
        } catch (InteractionException ex) {
            var status = switch (ex.failure()) {
                case RECOMMENDATION_NOT_FOUND, PET_UNAVAILABLE, OPTION_NOT_FOUND -> NOT_FOUND;
                case NOT_OFFERED -> UNPROCESSABLE_ENTITY;
                case WRONG_SELECTION_FLOW, CONFLICT -> CONFLICT;
            };
            throw new ResponseStatusException(status, status == NOT_FOUND ? "RECOMMENDATION_NOT_FOUND" : ex.failure().name());
        }
    }

    @Transactional
    public FeedbackResponse submit(UUID customer, UUID recommendation, FeedbackRequest body) {
        try {
            var result = learning.submitFeedback(customer, recommendation, body.optionId(), body.reasons());
            var row = result.feedback();
            LearningSummary summary = null;
            if (!result.duplicate()) {
                var name = pets.findByIdAndActiveTrue(row.petId()).filter(p -> customer.equals(p.getOwnerId()))
                        .map(Pet::getName).orElse(null);
                var before = row.beforeWeights();
                var after = row.afterWeights();
                summary = new LearningSummary(name, row.profileRevision() - 1, row.profileRevision(),
                        change(before.wPrice(), after.wPrice()), change(before.wDuration(), after.wDuration()),
                        change(before.wHistory(), after.wHistory()));
            }
            return new FeedbackResponse(row.recommendationId(), row.optionId(), row.reasons(),
                    row.profileRevision(), !result.duplicate(), result.duplicate(), summary);
        } catch (FeedbackException ex) {
            var status = switch (ex.failure()) {
                case INVALID_FEEDBACK -> BAD_REQUEST;
                case RECOMMENDATION_NOT_FOUND, PET_UNAVAILABLE, OPTION_NOT_FOUND -> NOT_FOUND;
                case FEEDBACK_CONFLICT, OPTION_NOT_SELECTED, ADAPTIVE_DISABLED -> CONFLICT;
                case FEEDBACK_EXPIRED -> GONE;
                case FEEDBACK_NOT_ELIGIBLE -> UNPROCESSABLE_ENTITY;
                case FEEDBACK_UNAVAILABLE -> SERVICE_UNAVAILABLE;
            };
            throw new ResponseStatusException(status, status == NOT_FOUND ? "RECOMMENDATION_NOT_FOUND" : ex.failure().name());
        } catch (DataAccessException | TransactionException | ArithmeticException ex) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE, "FEEDBACK_UNAVAILABLE");
        }
    }

    // Keep the full stored decimals. The visible delta compares the two displayed percentages.
    static WeightChange change(BigDecimal before, BigDecimal after) {
        var from = before.movePointRight(2).setScale(2, RoundingMode.HALF_UP);
        var to = after.movePointRight(2).setScale(2, RoundingMode.HALF_UP);
        return new WeightChange(before.toString(), after.toString(), from, to, to.subtract(from));
    }
}

package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationTracking.RankingMode;

import java.time.Duration;
import java.time.Instant;

final class FeedbackPolicy {
    static final Duration WINDOW = Duration.ofHours(24);
    private FeedbackPolicy() {}

    static boolean rankingAllowsFeedback(RankingMode mode) {
        return switch (mode) {
            case COLD_START, ADAPTIVE, EXPLICIT_PRIORITY -> true;
            case FEATURE_DISABLED, MIXED_V1, INVALID_PROFILE -> false;
        };
    }

    static Instant deadline(Instant selectedAt) {
        return selectedAt.plus(WINDOW);
    }

    static boolean windowOpen(Instant selectedAt, Instant serverTime) {
        return !serverTime.isBefore(selectedAt) && serverTime.isBefore(deadline(selectedAt));
    }
}

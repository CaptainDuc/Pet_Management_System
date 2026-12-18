package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationTracking.RankingMode;
import com.petcare.platform.ai.dto.BookingChat.FeedbackPrompt;
import com.petcare.platform.ai.dto.BookingChat.Response;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.ai.service.RecommendationTrackingService.Interaction;
import com.petcare.platform.booking.dto.BookingResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.*;

@Component
@RequiredArgsConstructor
class ChatFeedback {
    private static final List<String> MODES = Arrays.stream(RankingMode.values())
            .filter(FeedbackPolicy::rankingAllowsFeedback).map(Enum::name).toList();

    private final RecommendationTrackingRepository repository;
    private final RecommendationProperties properties;
    private final Clock clock;

    FeedbackPrompt selected(UUID user, UUID conversation, Interaction selected) {
        return selected == null ? null : current(user, conversation, selected.recommendationId(), selected.optionId());
    }

    private FeedbackPrompt current(UUID user, UUID conversation, UUID recommendation, UUID option) {
        if (recommendation == null || option == null || !properties.adaptiveEnabled()) return null;
        var now = clock.instant();
        return repository.pendingChat(user, now.minus(FeedbackPolicy.WINDOW), now, MODES, recommendation).stream()
                .filter(row -> conversation.equals(row.conversationId()) && option.equals(row.optionId()))
                .map(ChatFeedback::prompt).findFirst().orElse(null);
    }

    private static FeedbackPrompt prompt(RecommendationTrackingRepository.Pending row) {
        return new FeedbackPrompt(row.recommendationId(), row.optionId(), FeedbackPolicy.deadline(row.selectedAt()), true);
    }

    List<FeedbackPrompt> pending(UUID customer) {
        if (!properties.adaptiveEnabled()) return List.of();
        var now = clock.instant();
        return repository.pendingChat(customer, now.minus(FeedbackPolicy.WINDOW), now, MODES, null).stream()
                .map(ChatFeedback::prompt).toList();
    }

    Response refresh(UUID user, Response last, boolean includePending, BookingResponse booking) {
        var previous = last.feedbackPrompt();
        var prompt = previous == null ? null : current(user, last.conversationId(), previous.recommendationId(), previous.optionId());
        var pending = includePending ? pending(user).stream().filter(p -> !p.equals(prompt)).toList() : List.<FeedbackPrompt>of();
        return new Response(last.conversationId(), last.revision(), last.currentDatetime(), last.stage(), last.answer(),
                last.choices(), last.slots(), last.draft(), booking, last.messages(), last.tools(), last.petId(), prompt, pending);
    }
}

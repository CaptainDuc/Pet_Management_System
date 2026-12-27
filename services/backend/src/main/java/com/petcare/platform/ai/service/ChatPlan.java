package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationTracking;
import com.petcare.platform.ai.dto.BookingChat.*;
import com.petcare.platform.common.exception.ConflictException;
import com.petcare.platform.servicecatalog.domain.CareService;

import java.util.*;

import static com.petcare.platform.ai.domain.RecommendationTracking.Source.*;

/** Only a PLAN from the locked session's last response can create this selection context. */
final class ChatPlan {
    private final UUID customer;
    private final UUID conversation;
    private final State state;
    private final Choice choice;
    private final List<CareService> catalog;

    private ChatPlan(UUID customer, UUID conversation, State state, Choice choice, List<CareService> catalog) {
        this.customer = customer;
        this.conversation = conversation;
        this.state = state;
        this.choice = choice;
        this.catalog = catalog;
    }

    UUID customer() { return customer; }
    Choice choice() { return choice; }

    static ChatPlan resolve(UUID customer, Request request, State state, Response last, List<CareService> catalog) {
        if (!"PLAN".equals(request.action()) || last == null || state.petId == null || state.bookingId != null
                || !last.conversationId().equals(request.conversationId()) || last.revision() != request.revision()
                || !state.petId.equals(last.petId()) || state.recommendations == null
                || !state.petId.equals(state.recommendations.petId())) throw changed();
        var matches = last.choices().stream().filter(c -> "PLAN".equals(c.action()) && c.id().equals(request.choiceId())).toList();
        if (matches.size() != 1) throw changed();
        var card = matches.getFirst();
        if (request.recommendationId() != null && !request.recommendationId().equals(card.recommendationId())
                || request.optionId() != null && !request.optionId().equals(card.optionId())) throw changed();
        return new ChatPlan(customer, last.conversationId(), state, card, catalog);
    }

    boolean legacy() {
        var result = state.recommendations;
        if (state.offeredOptions == null && state.planComponents == null
                && result.recommendationId() == null && result.rankingMode() == null
                && result.generatedAt() == null && result.priorityApplied() == null
                && result.recommendations().stream().allMatch(o -> o.optionId() == null)
                && choice.recommendationId() == null && choice.optionId() == null && choice.modelVersion() == null
                && choice.rank() == null && choice.personalizationReason() == null && choice.feedbackEligible() == null)
            return true;
        if (state.planComponents == null || result.recommendationId() == null || choice.recommendationId() == null
                || choice.optionId() == null || choice.modelVersion() == null || choice.rank() == null
                || state.offeredOptions == null || !choice.optionId().equals(state.offeredOptions.get(choice.id()))
                || result.rankingMode() == null || result.generatedAt() == null || result.priorityApplied() == null
                || Boolean.TRUE.equals(choice.feedbackEligible())) throw changed();
        return false;
    }

    void selectLegacy() {
        var selected = state.recommendations.recommendations().stream()
                .filter(o -> ChatRecommendations.planId(o.serviceIds()).equals(choice.id())).toList();
        if (selected.size() != 1) throw changed();
        apply(selected.getFirst().serviceIds());
    }

    void verify(RecommendationTracking.Request request, RecommendationTracking.Option option) {
        if (request.source() != CHAT_RULE && request.source() != CHAT_AGENT
                || !conversation.equals(request.conversationId()) || !customer.equals(request.customerId())
                || !state.petId.equals(request.petId()) || !choice.id().equals(option.planId())
                || !choice.rank().equals(option.exposure().offeredRank())
                || !choice.modelVersion().equals(request.ranking().modelVersion().dbValue())
                || !ChatRecommendations.planId(option.serviceIds()).equals(choice.id())) throw changed();

        var items = option.itemsSnapshot();
        var current = BookingChatSelection.selected(option.serviceIds(), catalog);
        if (current.size() != items.size()) throw changed();
        for (int i = 0; i < current.size(); i++) {
            var service = current.get(i);
            var item = items.get(i);
            if (!service.getId().toString().equals(item.path("id").asText())
                    || !service.getName().equals(item.path("name").asText())
                    || service.getBasePrice().compareTo(item.path("price").decimalValue()) != 0
                    || service.getDurationMinutes() != item.path("durationMinutes").asInt()
                    || !(service.performedComponents().equals(state.planComponents.get(service.getId()))
                    || service.getIncludedServiceIds().equals(state.planComponents.get(service.getId())))) throw changed();
            var components = service.performedComponents();
            if (catalog.stream().filter(c -> components.contains(c.getId()) && c.getIncludedServiceIds().isEmpty())
                    .count() != components.size()) throw changed();
        }
        apply(option.serviceIds());
    }

    private void apply(List<UUID> ids) {
        var services = BookingChatSelection.selected(ids, catalog);
        if (services.size() != ids.size()) throw changed();
        com.petcare.platform.servicecatalog.service.CatalogService.validateSelection(services);
        state.serviceIds.clear();
        services.forEach(item -> BookingChatSelection.add(state.serviceIds, item, catalog));
        if (!state.serviceIds.equals(ids)) throw changed();
    }

    static ConflictException changed() {
        return new ConflictException("CHAT_CHANGED: Hồ sơ, dịch vụ hoặc gợi ý vừa thay đổi. Bạn yêu cầu gợi ý lại nhé.");
    }
}

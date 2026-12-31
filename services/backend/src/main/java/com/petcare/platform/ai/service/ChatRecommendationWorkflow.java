package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.dto.BookingChat;
import com.petcare.platform.ai.dto.BookingChat.Choice;
import com.petcare.platform.ai.dto.BookingChat.State;
import com.petcare.platform.ai.dto.Recommendation;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.RequestConflictException;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Saved;
import com.petcare.platform.ai.service.RecommendationTrackingService.*;
import com.petcare.platform.servicecatalog.domain.CareService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;

import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;

@Component
@RequiredArgsConstructor
class ChatRecommendationWorkflow {
    private final RecommendationCore core;
    private final RecommendationService services;
    private final RecommendationTrackingService tracking;

    private record Call(Generated generated, Recommendation.Response response,
                        Map<UUID, Recommendation.CatalogItem> catalog) {}

    Turn begin(UUID customer, UUID conversation, BookingChat.Request request) {
        return new Turn(customer, conversation, request);
    }

    /** One instance per locked turn, never serialized or reused between requests. */
    @RequiredArgsConstructor
    final class Turn {
        final UUID customer;
        private final UUID conversation;
        private final BookingChat.Request turn;
        private final List<Call> calls = new ArrayList<>();
        private Interaction selection;

        Recommendation.Response recommend(Source source, UUID pet, List<UUID> ids, BigDecimal budget,
                                            Integer minutes, boolean mixed) {
            return recommend(source, pet, ids, budget, minutes, mixed, Recommendation.Selection.DEFAULT, null);
        }

        Recommendation.Response recommend(Source source, UUID pet, List<UUID> ids, BigDecimal budget,
                                            Integer minutes, boolean mixed, Recommendation.Selection selection,
                                            Criterion priority) {
            if (source == Source.CHAT_AGENT) {
                priority = "MESSAGE".equals(turn.action()) ? ChatRecommendations.priority(turn.message()) : null;
            }
            var request = new Recommendation.Request(pet, ids, budget, minutes, null, priority, selection);
            var name = services.ownedPetName(customer, pet);
            var identity = RecommendationRequestIdentity.chat(customer, conversation, turn.requestId(), source,
                    calls.size(), request, mixed);
            var prepared = core.prepare(identity, request);
            var generated = tracking.prepare(core.generate(prepared));
            var result = core.response(generated.request(), generated.options(), name);
            var catalog = new HashMap<UUID, Recommendation.CatalogItem>();
            for (var item : prepared.catalog().services()) catalog.put(item.id(), item);
            calls.add(new Call(generated, result, catalog));
            return result;
        }

        // Retain distinct alternatives for the same pet and limits. Prefer the latest call for duplicate plan IDs.
        List<Choice> serviceChoices(Recommendation.Response active) {
            if (active == null) return List.of();
            var choices = new LinkedHashMap<UUID, Choice>();
            for (var call : calls.reversed()) {
                var result = call.response();
                if (!active.petId().equals(result.petId()) || !Objects.equals(active.budget(), result.budget())
                        || active.maxDurationMinutes() != result.maxDurationMinutes()
                        || result.rankingMode() == MIXED_V1) continue;
                for (var choice : ChatRecommendations.serviceChoices(result)) choices.putIfAbsent(choice.id(), choice);
            }
            return List.copyOf(choices.values());
        }

        List<Choice> finish(State state, List<Choice> visible) {
            if (calls.isEmpty()) return visible;
            var offers = new LinkedHashMap<UUID, List<UUID>>();
            var cards = new ArrayList<Choice>();
            state.offeredOptions = new HashMap<>();
            state.planComponents = new HashMap<>();
            try {
                var saved = new HashMap<UUID, Saved>();
                for (var call : calls) {
                    var rows = tracking.recordChatGenerated(call.generated());
                    saved.put(rows.request().recommendationId(), rows);
                }
                for (var card : visible) {
                    if (!"PLAN".equals(card.action())) {
                        cards.add(card);
                        continue;
                    }
                    var rows = saved.get(card.recommendationId());
                    if (rows == null || !rows.request().petId().equals(state.petId)
                            || state.offeredOptions.putIfAbsent(card.id(), card.optionId()) != null)
                        throw ChatPlan.changed();
                    var request = rows.request();
                    var option = rows.options().stream().filter(o -> o.optionId().equals(card.optionId())
                            && o.planId().equals(card.id())).findFirst().orElseThrow(ChatPlan::changed);
                    var ids = offers.computeIfAbsent(request.recommendationId(), ignored -> new ArrayList<>());
                    ids.add(option.optionId());
                    var catalog = calls.get(request.callNo()).catalog();
                    var detail = new StringBuilder(card.detail());
                    for (var id : option.serviceIds()) {
                        var service = catalog.get(id);
                        var components = service.includedServiceIds();
                        state.planComponents.put(id, components);
                        if (!components.isEmpty()) {
                            var names = components.stream().sorted().map(catalog::get)
                                    .map(Recommendation.CatalogItem::name).toList();
                            detail.append("\n").append(service.name()).append(" gồm ").append(String.join(", ", names));
                        }
                    }
                    cards.add(new Choice(card.id(), card.label(), detail.toString(), card.action(), card.selected(),
                            card.included(), card.variantIds(), card.productTotal(), request.recommendationId(),
                            option.optionId(), request.ranking().modelVersion().dbValue(), ids.size(),
                            explanation(request, option), false, card.availability()));
                }
                offers.forEach((id, ids) -> tracking.markOffered(customer, id, ids));
                return List.copyOf(cards);
            } catch (RequestConflictException | InteractionException | OfferException conflict) {
                throw ChatPlan.changed();
            }
        }

        void select(State state, BookingChat.Response last, List<CareService> catalog) {
            select(state, last, catalog, turn);
        }

        void select(State state, BookingChat.Response last, List<CareService> catalog, BookingChat.Request selectionRequest) {
            var plan = ChatPlan.resolve(customer, selectionRequest, state, last, catalog);
            if (plan.legacy()) plan.selectLegacy();
            else {
                try {
                    selection = tracking.recordChatSelection(plan);
                } catch (InteractionException conflict) {
                    throw ChatPlan.changed();
                }
            }
        }

        Interaction selection() { return selection; }
    }

    static String explanation(Request request, Option option) {
        var mode = request.ranking().rankingMode();
        if (mode != ADAPTIVE && mode != EXPLICIT_PRIORITY) return null;
        var scores = option.scores();
        var parts = scores.componentScores();
        var weights = request.ranking().weights();
        var pool = request.candidates();
        if (weights.wHistory().signum() > 0 && scores.featureHistory().signum() > 0
                && parts.path("history").decimalValue().signum() > 0)
            return "Điểm gợi ý có tính đến dịch vụ bé từng sử dụng trong phương án này.";
        if (weights.wDuration().signum() > 0 && option.durationMinutes() == pool.minDuration()
                && scores.featureDuration().signum() > 0 && parts.path("duration").decimalValue().signum() > 0)
            return mode == EXPLICIT_PRIORITY ? "Thời lượng ngắn nhất trong các phương án, đúng ưu tiên làm nhanh của bạn."
                    : "Thời lượng ngắn nhất trong các phương án và được tính vào điểm gợi ý cá nhân.";
        if (weights.wPrice().signum() > 0 && option.totalPrice().compareTo(pool.minPrice()) == 0
                && scores.featurePrice().signum() > 0 && parts.path("price").decimalValue().signum() > 0)
            return mode == EXPLICIT_PRIORITY ? "Giá thấp nhất trong các phương án, đúng ưu tiên tiết kiệm của bạn."
                    : "Giá thấp nhất trong các phương án và được tính vào điểm gợi ý cá nhân.";
        return null;
    }
}

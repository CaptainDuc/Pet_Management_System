package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.dto.Recommendation.Item;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Change;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.RequestConflictException;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Saved;
import com.petcare.platform.pet.repository.PetRepository;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static java.util.Objects.requireNonNull;

/** Generation uses caller-validated data. Interactions recheck ownership against stored data. */
@Service
class RecommendationTrackingService {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Set<String> COMPONENTS = Set.of("needs", "price", "duration", "history");

    private final RecommendationTrackingRepository repository;
    private final PetRepository pets;
    private final Clock clock;

    RecommendationTrackingService(RecommendationTrackingRepository repository, PetRepository pets, Clock clock) {
        this.repository = repository;
        this.pets = pets;
        this.clock = clock;
    }

    /** The identity is the sole source of customer, pet, request scope and constraints. */
    record Generation(RecommendationRequestIdentity identity, Ranking ranking, List<Item> needs,
                      BigDecimal baselinePrice, int baselineDurationMinutes, int candidateCount,
                      BigDecimal minPrice, Integer minDuration, List<Plan> plans, String message) {
        Generation {
            requireNonNull(identity, "identity");
            requireNonNull(ranking, "ranking");
            needs = List.copyOf(needs);
            plans = List.copyOf(plans);
            requireNonNull(message, "message");
        }

        @Override public String toString() { return "Generation[count=" + candidateCount + "]"; }
    }

    /** Items have already been resolved against the backend catalog, in engine order. */
    record Plan(List<Item> items, BigDecimal totalPrice, int durationMinutes, BigDecimal savings,
                Scores scores, List<String> reasons, List<String> extraServices, List<String> components) {
        Plan(List<Item> items, BigDecimal totalPrice, int durationMinutes, BigDecimal savings,
             Scores scores, List<String> reasons, List<String> extraServices) {
            this(items, totalPrice, durationMinutes, savings, scores, reasons, extraServices, List.of());
        }
        Plan {
            components = List.copyOf(components);
            items = List.copyOf(items);
            requireNonNull(scores, "scores");
            reasons = List.copyOf(reasons);
            extraServices = List.copyOf(extraServices);
        }

        @Override public String toString() { return "Plan[redacted]"; }
    }

    static final class OfferException extends IllegalStateException {
        private final Change change;

        OfferException(Change change) {
            super("Cannot record offer (" + change + ")");
            this.change = change;
        }

        Change change() { return change; }
    }

    /** Call before contacting the engine. An empty result does not reserve the key. */
    @Transactional(readOnly = true)
    public Optional<Saved> findExisting(RecommendationRequestIdentity identity) {
        return lookup(identity);
    }

    private Optional<Saved> lookup(RecommendationRequestIdentity identity) {
        var found = repository.findByKey(identity.customerId(), identity.requestKey(), identity.callNo());
        return switch (identity.classify(found)) {
            case NEW -> Optional.empty();
            case CONFLICT -> throw new RequestConflictException();
            case RETRY -> {
                var request = found.orElseThrow();
                if (!request.petId().equals(identity.input().petId()) || request.source() != identity.source()
                        || !Objects.equals(request.conversationId(), identity.conversationId()))
                    throw new RequestConflictException();
                var options = repository.findOptions(identity.customerId(), request.recommendationId());
                yield Optional.of(new Saved(request, options, false));
            }
        };
    }

    @Transactional
    public Saved recordGenerated(Generation generation) {
        return saveGenerated(generation);
    }

    private Saved saveGenerated(Generation generation) {
        var identity = generation.identity();
        var existing = lookup(identity);
        if (existing.isPresent()) return existing.get();
        return persist(prepare(generation));
    }

    record Generated(Request request, List<Option> options) {}

    // Allocate stable option IDs in memory. Chat can now finish all tool rounds before taking any pet locks.
    Generated prepare(Generation generation) {
        var identity = generation.identity();
        var input = identity.input();
        if ((identity.source() == Source.DIRECT) != (identity.conversationId() == null)
                || generation.ranking().priority() != input.priority()
                || identity.source() != Source.DIRECT && identity.mixed() != (generation.ranking().rankingMode() == RankingMode.MIXED_V1))
            throw new IllegalArgumentException("Inconsistent generation context");
        var summary = new CandidateSummary(input.serviceIds(), input.budget(), input.maxDurationMinutes(),
                generation.baselinePrice(), generation.baselineDurationMinutes(), generation.candidateCount(),
                generation.minPrice(), generation.minDuration());
        if (generation.plans().size() != Math.min(3, summary.candidateCount()))
            throw new IllegalArgumentException("Unexpected number of top plans");
        if (generation.needs().size() != input.serviceIds().size()
                || !new HashSet<>(ids(generation.needs())).containsAll(input.serviceIds()))
            throw new IllegalArgumentException("Needs do not match request");
        validateTotals(generation.needs(), summary.baselinePrice(), summary.baselineDuration());

        var id = UUID.randomUUID();
        var options = options(id, summary, generation.plans());
        var request = new Request(id, identity.customerId(), input.petId(), identity.conversationId(), identity.requestKey(),
                identity.callNo(), identity.requestHash(), identity.source(), generation.ranking(), summary,
                engineSnapshot(generation, options), generation.message(), clock.instant().truncatedTo(ChronoUnit.MICROS));
        return new Generated(request, options);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Saved recordChatGenerated(Generated generated) {
        var request = generated.request();
        if (request.source() == Source.DIRECT || request.conversationId() == null)
            throw new IllegalArgumentException("Missing chat scope");
        if (pets.lockActiveOwnedPet(request.customerId(), request.petId()).isEmpty())
            throw new InteractionException(InteractionFailure.PET_UNAVAILABLE);
        var saved = persist(generated);
        // A valid retry would already have replayed the locked session before any tool ran.
        if (!saved.created()) throw new RequestConflictException();
        return saved;
    }

    private Saved persist(Generated generated) {
        try {
            return repository.save(generated.request(), generated.options());
        } catch (InvalidDataAccessApiUsageException e) {
            // The application's JPA exception translator wraps the repository's IllegalStateException.
            if (e.getCause() instanceof RequestConflictException conflict) throw conflict;
            throw e;
        }
    }

    /** One-based generated ranks in final delivery order. Resolve them only against a winning insert. */
    @Transactional
    public Saved recordGeneratedAndOffered(Generation generation, List<Integer> offeredRanks) {
        var saved = saveGenerated(generation);
        if (!saved.created()) return saved;
        var ranks = List.copyOf(offeredRanks);
        if (ranks.isEmpty()) return saved;
        if (ranks.size() > saved.options().size())
            throw new IllegalArgumentException("Too many offered ranks");
        var ids = new ArrayList<UUID>();
        for (int rank : ranks) {
            if (rank < 1 || rank > saved.options().size())
                throw new IllegalArgumentException("Unknown generated rank");
            // save() returns persisted options ordered by generated_rank.
            ids.add(saved.options().get(rank - 1).optionId());
        }
        var request = saved.request();
        applyOffer(request.customerId(), request.recommendationId(), ids);
        return new Saved(request, repository.findOptions(request.customerId(), request.recommendationId()), true);
    }

    /** Finalize an ordered subset of persisted option IDs, possibly in a caller's transaction. */
    @Transactional
    public Change markOffered(UUID authenticatedCustomerId, UUID recommendationId, List<UUID> optionIds) {
        return applyOffer(authenticatedCustomerId, recommendationId, optionIds);
    }

    private Change applyOffer(UUID customerId, UUID recommendationId, List<UUID> optionIds) {
        var ids = List.copyOf(optionIds);
        if (ids.size() > 3 || new HashSet<>(ids).size() != ids.size())
            throw new IllegalArgumentException("Expected at most three distinct options");
        var change = repository.markOffered(requireNonNull(customerId), requireNonNull(recommendationId), ids);
        return switch (change) {
            case APPLIED, RETRY -> change;
            case CONFLICT, NOT_FOUND, NOT_OFFERED -> throw new OfferException(change);
        };
    }

    enum EventType { DISPLAYED, SELECTED }

    enum InteractionFailure {
        RECOMMENDATION_NOT_FOUND, PET_UNAVAILABLE, OPTION_NOT_FOUND, NOT_OFFERED, WRONG_SELECTION_FLOW, CONFLICT
    }

    static final class InteractionException extends IllegalStateException {
        private final InteractionFailure failure;

        InteractionException(InteractionFailure failure) {
            super("Cannot record interaction (" + failure + ")");
            this.failure = failure;
        }

        InteractionFailure failure() { return failure; }
    }

    record Interaction(UUID recommendationId, UUID optionId, EventType eventType, Instant recordedAt,
                       boolean duplicate, RankingMode rankingMode) {
        Instant feedbackDeadline() {
            return eventType == EventType.SELECTED ? FeedbackPolicy.deadline(recordedAt) : null;
        }

        boolean feedbackWindowOpen(Instant serverTime) {
            return eventType == EventType.SELECTED && FeedbackPolicy.windowOpen(recordedAt, serverTime);
        }

        // Ranking alone cannot determine whether a new feedback submission is allowed.
        boolean rankingAllowsFeedback() {
            return FeedbackPolicy.rankingAllowsFeedback(rankingMode);
        }

        @Override public String toString() { return "Interaction[type=" + eventType + ", duplicate=" + duplicate + "]"; }
    }

    boolean allowsLearning(UUID customer, UUID recommendation) {
        return repository.controlsMatch(customer, recommendation);
    }

    /** The caller supplies the authenticated principal's ID for both event methods. */
    @Transactional
    public Interaction recordDisplayed(UUID authenticatedCustomerId, UUID recommendationId, UUID optionId) {
        return recordInteraction(authenticatedCustomerId, recommendationId, optionId, EventType.DISPLAYED, null);
    }

    @Transactional
    public Interaction recordDirectSelection(UUID authenticatedCustomerId, UUID recommendationId, UUID optionId) {
        return recordInteraction(authenticatedCustomerId, recommendationId, optionId, EventType.SELECTED, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Interaction recordChatSelection(ChatPlan plan) {
        var choice = plan.choice();
        return recordInteraction(plan.customer(), choice.recommendationId(), choice.optionId(), EventType.SELECTED, plan);
    }

    private Interaction recordInteraction(UUID customerId, UUID recommendationId, UUID optionId, EventType event, ChatPlan plan) {
        if (customerId == null || recommendationId == null || optionId == null)
            throw new IllegalArgumentException("Missing interaction ID");

        var request = repository.findById(customerId, recommendationId)
                .orElseThrow(() -> new InteractionException(InteractionFailure.RECOMMENDATION_NOT_FOUND));
        if (pets.lockActiveOwnedPet(customerId, request.petId()).isEmpty())
            throw new InteractionException(InteractionFailure.PET_UNAVAILABLE);
        var option = repository.findOption(customerId, recommendationId, optionId)
                .orElseThrow(() -> new InteractionException(InteractionFailure.OPTION_NOT_FOUND));
        if (option.exposure().offeredRank() == null)
            throw new InteractionException(InteractionFailure.NOT_OFFERED);
        if (plan != null) plan.verify(request, option);
        else if (event == EventType.SELECTED && request.source() != Source.DIRECT)
            throw new InteractionException(InteractionFailure.WRONG_SELECTION_FLOW);

        var change = switch (event) {
            case DISPLAYED -> repository.markDisplayed(customerId, recommendationId, optionId);
            case SELECTED -> repository.markSelected(customerId, recommendationId, optionId);
        };
        boolean duplicate = switch (change) {
            case APPLIED -> false;
            case RETRY -> true;
            case CONFLICT -> throw new InteractionException(InteractionFailure.CONFLICT);
            case NOT_FOUND -> throw new InteractionException(InteractionFailure.OPTION_NOT_FOUND);
            case NOT_OFFERED -> throw new InteractionException(InteractionFailure.NOT_OFFERED);
        };

        // Both paths return PostgreSQL's first timestamp, including a concurrent winner's value.
        var exposure = repository.findOption(customerId, recommendationId, optionId)
                .orElseThrow(() -> new IllegalStateException("Recorded option missing")).exposure();
        var recordedAt = event == EventType.DISPLAYED ? exposure.displayedAt() : exposure.selectedAt();
        if (recordedAt == null) throw new IllegalStateException("Recorded timestamp missing");
        return new Interaction(recommendationId, optionId, event, recordedAt, duplicate, request.ranking().rankingMode());
    }

    private static List<Option> options(UUID recommendationId, CandidateSummary summary, List<Plan> plans) {
        var generated = new ArrayList<Option>();
        var serviceSets = new HashSet<Set<UUID>>();
        var optionIds = new HashSet<UUID>();
        for (var plan : plans) {
            if (plan.items().isEmpty() || plan.items().size() > 6)
                throw new IllegalArgumentException("Expected 1 to 6 service items");
            var services = ids(plan.items());
            if (!serviceSets.add(Set.copyOf(services)))
                throw new IllegalArgumentException("Duplicate set of services");
            var optionId = UUID.randomUUID();
            if (!optionIds.add(optionId)) throw new IllegalStateException("Duplicate option ID");
            var option = new Option(optionId, recommendationId, ChatRecommendations.planId(services), services,
                    itemsSnapshot(plan.items()), new Exposure(generated.size() + 1, null, null, null),
                    plan.totalPrice(), plan.durationMinutes(), plan.savings(), plan.scores(),
                    plan.reasons(), plan.extraServices());
            validatePlan(summary, option, plan.items());
            generated.add(option);
        }
        // Only when all candidates are present can we also verify that both minima were attained.
        if (!generated.isEmpty() && summary.candidateCount() == generated.size()
                && (generated.stream().noneMatch(o -> o.totalPrice().compareTo(summary.minPrice()) == 0)
                || generated.stream().noneMatch(o -> o.durationMinutes() == summary.minDuration())))
            throw new IllegalArgumentException("Unattained candidate minima");
        return List.copyOf(generated);
    }

    private static void validatePlan(CandidateSummary summary, Option option, List<Item> items) {
        var price = option.totalPrice();
        if ((summary.budget() != null && price.compareTo(summary.budget()) > 0)
                || option.durationMinutes() > summary.maxDurationMinutes())
            throw new IllegalArgumentException("Plan exceeds request limits");
        if (price.compareTo(summary.minPrice()) < 0 || option.durationMinutes() < summary.minDuration())
            throw new IllegalArgumentException("Plan below candidate minima");
        if (summary.baselinePrice().subtract(price).max(BigDecimal.ZERO).compareTo(option.savings()) != 0)
            throw new IllegalArgumentException("Inconsistent savings");
        validateTotals(items, price, option.durationMinutes());

        var components = option.scores().componentScores();
        if (components.size() != COMPONENTS.size()) throw new IllegalArgumentException("Unexpected score fields");
        for (String name : COMPONENTS) {
            var value = components.path(name);
            if (!value.isIntegralNumber() && !value.isBigDecimal())
                throw new IllegalArgumentException("Missing or imprecise score component");
        }
    }

    private static void validateTotals(List<Item> items, BigDecimal price, int duration) {
        var total = BigDecimal.ZERO;
        long minutes = 0;
        for (var item : items) {
            requireNonNull(item.name(), "service name");
            if (item.price().signum() < 0 || item.price().stripTrailingZeros().scale() > 2
                    || item.durationMinutes() <= 0 || item.durationMinutes() > 210)
                throw new IllegalArgumentException("Invalid service item");
            total = total.add(item.price());
            minutes += item.durationMinutes();
        }
        if (total.compareTo(price) != 0 || minutes != duration)
            throw new IllegalArgumentException("Inconsistent item totals");
    }

    private static List<UUID> ids(List<Item> items) {
        return items.stream().map(Item::id).toList();
    }

    private static ArrayNode itemsSnapshot(List<Item> items) {
        var array = JSON.arrayNode();
        for (var item : items) {
            array.addObject().put("id", item.id().toString()).put("name", item.name())
                    .put("price", item.price()).put("durationMinutes", item.durationMinutes());
        }
        return array;
    }

    // Only validated recommendation fields. No serialized HTTP body, customer context or generated IDs.
    private static ObjectNode engineSnapshot(Generation generation, List<Option> options) {
        var snapshot = JSON.objectNode();
        snapshot.put("modelVersion", generation.ranking().modelVersion().dbValue())
                .put("baselinePrice", generation.baselinePrice())
                .put("baselineDurationMinutes", generation.baselineDurationMinutes())
                .put("candidateCount", generation.candidateCount())
                .put("minPrice", generation.minPrice()).put("minDuration", generation.minDuration())
                .put("message", generation.message());
        if (generation.ranking().controlVersion() > 0)
            snapshot.put("controlVersion", generation.ranking().controlVersion());
        var selection = generation.identity().input().selection();
        if (!com.petcare.platform.ai.dto.Recommendation.Selection.DEFAULT.equals(selection)) {
            snapshot.put("scope", selection.scope().name());
            var excluded = snapshot.putArray("excludedServiceIds");
            selection.excludedServiceIds().stream().map(UUID::toString).sorted().forEach(excluded::add);
        }
        snapshot.set("needs", itemsSnapshot(generation.needs()));
        var plans = snapshot.putArray("recommendations");
        for (var option : options) {
            var scores = option.scores();
            var plan = plans.addObject().put("totalPrice", option.totalPrice())
                    .put("durationMinutes", option.durationMinutes()).put("savings", option.savings())
                    .put("featurePrice", scores.featurePrice()).put("featureDuration", scores.featureDuration())
                    .put("featureHistory", scores.featureHistory()).put("rawScore", scores.rawScore())
                    .put("score", scores.score());
            plan.set("items", option.itemsSnapshot());
            var components = generation.plans().get(option.exposure().generatedRank() - 1).components();
            if (!components.isEmpty() && !generation.identity().mixed())
                components.forEach(plan.putArray("components")::add);
            plan.set("scores", scores.componentScores());
            var services = plan.putArray("serviceIds");
            option.serviceIds().forEach(id -> services.add(id.toString()));
            option.reasons().forEach(plan.putArray("reasons")::add);
            option.extraServices().forEach(plan.putArray("extraServices")::add);
        }
        return snapshot;
    }
}

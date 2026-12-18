package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.dto.Recommendation;
import com.petcare.platform.ai.dto.Recommendation.Item;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Change;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.RequestConflictException;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Saved;
import com.petcare.platform.ai.service.RecommendationTrackingService.Generation;
import com.petcare.platform.ai.service.RecommendationTrackingService.OfferException;
import com.petcare.platform.ai.service.RecommendationTrackingService.Plan;
import com.petcare.platform.pet.repository.PetRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.InvalidDataAccessApiUsageException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.LOW_PRICE;
import static com.petcare.platform.ai.repository.RecommendationTrackingRepository.Change.*;
import static com.petcare.platform.ai.service.TrackingFixtures.*;
import static java.math.BigDecimal.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecommendationTrackingServiceTest {
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID PET = UUID.randomUUID();
    private static final RecommendationRequestIdentity ID = identity(CUSTOMER, PET, "client-id", 200000, 90);
    private static final Instant NOW = Instant.parse("2026-12-17T11:09:13.123456789Z");
    private final RecommendationTrackingRepository repository = mock(RecommendationTrackingRepository.class);
    private final RecommendationTrackingService service =
            new RecommendationTrackingService(repository, mock(PetRepository.class), Clock.fixed(NOW, ZoneOffset.UTC));

    private void acceptInsert() {
        when(repository.save(any(), anyList())).thenAnswer(call ->
                new Saved(call.getArgument(0), call.getArgument(1), true));
    }

    private static Generation withPlans(Generation g, int count, BigDecimal minPrice, Integer minMinutes,
                                        List<Plan> plans) {
        return new Generation(g.identity(), g.ranking(), g.needs(), g.baselinePrice(), g.baselineDurationMinutes(),
                count, minPrice, minMinutes, plans, g.message());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 5})
    void generatedGraphUsesServerIdsRanksAndTime(int count) {
        acceptInsert();
        var input = generation(ID, count);
        assertThat(service.findExisting(ID)).isEmpty();
        verify(repository, never()).save(any(), anyList());
        var saved = service.recordGenerated(input);
        var r = saved.request();
        assertThat(saved.created()).isTrue();
        assertThat(r.customerId()).isEqualTo(CUSTOMER);
        assertThat(r.petId()).isEqualTo(PET);
        assertThat(r.conversationId()).isNull();
        assertThat(r.requestKey()).isEqualTo(ID.requestKey());
        assertThat(r.requestHash()).isEqualTo(ID.requestHash());
        assertThat(r.source()).isEqualTo(Source.DIRECT);
        assertThat(r.callNo()).isZero();
        assertThat(r.generatedAt()).isEqualTo(Instant.parse("2026-12-17T11:09:13.123456Z"));
        assertThat(r.recommendationId().version()).isEqualTo(4);
        assertThat(r.candidates().candidateCount()).isEqualTo(count);
        assertThat(r.candidates().minPrice()).isEqualTo(input.minPrice());
        assertThat(r.candidates().minDuration()).isEqualTo(input.minDuration());
        assertThat(saved.options()).hasSize(Math.min(count, 3)).extracting(Option::optionId).doesNotHaveDuplicates();
        for (int i = 0; i < saved.options().size(); i++) {
            var option = saved.options().get(i);
            assertThat(option.optionId().version()).isEqualTo(4);
            assertThat(option.optionId()).isNotIn(r.recommendationId(), option.planId());
            assertThat(option.recommendationId()).isEqualTo(r.recommendationId());
            assertThat(option.planId()).isEqualTo(ChatRecommendations.planId(option.serviceIds()));
            assertThat(option.exposure()).isEqualTo(new Exposure(i + 1, null, null, null));
        }
        verify(repository, never()).markOffered(any(), any(), anyList());
    }

    @Test
    void zeroCandidatesCreateOnlyTheRequest() {
        acceptInsert();
        var empty = generation(identity(CUSTOMER, PET, "no-match", 0, 90), 0);
        var saved = service.recordGeneratedAndOffered(empty, List.of());
        assertThat(saved.options()).isEmpty();
        assertThat(saved.request().candidates().minPrice()).isNull();
        assertThat(saved.request().candidates().minDuration()).isNull();
        assertThat(saved.request().engineSnapshot().get("minPrice").isNull()).isTrue();
        assertThat(saved.request().engineSnapshot().get("minDuration").isNull()).isTrue();
        verify(repository, never()).markOffered(any(), any(), anyList());
    }

    @Test
    void newKeyForSameInputAndPlanCreatesNewIds() {
        acceptInsert();
        var first = service.recordGenerated(generation(ID, 1));
        var next = service.recordGenerated(generation(identity(CUSTOMER, PET, "another", 200000, 90), 1));
        assertThat(next.request().requestHash()).isEqualTo(first.request().requestHash());
        assertThat(next.request().recommendationId()).isNotEqualTo(first.request().recommendationId());
        assertThat(next.options().getFirst().planId()).isEqualTo(first.options().getFirst().planId());
        assertThat(next.options().getFirst().optionId()).isNotEqualTo(first.options().getFirst().optionId());
    }

    @Test
    void rejectsInvalidCountCardinalityAndMissingMetadata() {
        var g = generation(ID, 3);
        for (int count : List.of(-1, 1, 2))
            assertThatIllegalArgumentException().isThrownBy(() ->
                    service.recordGenerated(withPlans(g, count, g.minPrice(), 60, g.plans())));
        assertThatIllegalArgumentException().isThrownBy(() ->
                service.recordGenerated(withPlans(g, 5, g.minPrice(), 60, g.plans().subList(0, 2))));
        var four = new ArrayList<>(g.plans());
        four.add(four.getFirst());
        assertThatIllegalArgumentException().isThrownBy(() ->
                service.recordGenerated(withPlans(g, 4, g.minPrice(), 60, four)));
        assertThatNullPointerException().isThrownBy(() ->
                service.recordGenerated(withPlans(g, 3, null, 60, g.plans())));
        assertThatNullPointerException().isThrownBy(() ->
                service.recordGenerated(withPlans(g, 3, g.minPrice(), null, g.plans())));
        assertThatIllegalArgumentException().isThrownBy(() ->
                service.recordGenerated(withPlans(g, 0, ZERO, 60, List.of())));
        verify(repository, never()).save(any(), anyList());
    }

    @Test
    void rejectsSameServiceSetInDifferentOrders() {
        var g = generation(ID, 2);
        var p = g.plans().getFirst();
        var items = List.of(new Item(BATH, "A", valueOf(60000), 30),
                new Item(new UUID(0, 2), "B", valueOf(60000), 30));
        var plans = List.of(items, items.reversed()).stream().map(list -> new Plan(list, p.totalPrice(), 60,
                ZERO, p.scores(), p.reasons(), List.of())).toList();
        assertThatIllegalArgumentException().isThrownBy(() ->
                service.recordGenerated(withPlans(g, 2, g.minPrice(), 60, plans)))
                .withMessageContaining("Duplicate set");
        verify(repository, never()).save(any(), anyList());
    }

    @Test
    void enforcesLimitsAndMinimaAcrossTheWholeTopThree() {
        for (var id : List.of(identity(CUSTOMER, PET, "budget", 110000, 90),
                identity(CUSTOMER, PET, "time", 200000, 55)))
            assertThatIllegalArgumentException().isThrownBy(() -> service.recordGenerated(generation(id, 5)))
                    .withMessageContaining("exceeds");
        var g = generation(ID, 3);
        for (var bad : List.of(withPlans(g, 5, valueOf(120001), 60, g.plans()),
                withPlans(g, 5, g.minPrice(), 61, g.plans()), withPlans(g, 3, ONE, 60, g.plans()),
                withPlans(g, 3, g.minPrice(), 59, g.plans())))
            assertThatIllegalArgumentException().isThrownBy(() -> service.recordGenerated(bad));
        verify(repository, never()).save(any(), anyList());
    }

    @Test
    void checksIdentityRankingAndCatalogTotals() {
        var g = generation(ID, 1);
        var r = g.ranking();
        var wrong = new Ranking(r.modelVersion(), RankingMode.EXPLICIT_PRIORITY, LOW_PRICE, r.weights(), 2);
        var other = new Item(UUID.randomUUID(), "Other", g.baselinePrice(), 60);
        for (var bad : List.of(new Generation(ID, wrong, g.needs(), g.baselinePrice(), 60, 1, g.minPrice(), 60, g.plans(), "x"),
                new Generation(ID, r, List.of(other), g.baselinePrice(), 60, 1, g.minPrice(), 60, g.plans(), "x"),
                new Generation(ID, r, g.needs(), ONE, 60, 1, g.minPrice(), 60, g.plans(), "x")))
            assertThatIllegalArgumentException().isThrownBy(() -> service.recordGenerated(bad));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new Ranking(ModelVersion.KNOWLEDGE_BASED_V1, RankingMode.ADAPTIVE, null, r.weights(), 2));
        verify(repository, never()).save(any(), anyList());
    }

    @ParameterizedTest
    @EnumSource(RankingMode.class)
    void preservesProvidedRankingMode(RankingMode mode) {
        acceptInsert();
        var priority = mode == RankingMode.EXPLICIT_PRIORITY ? LOW_PRICE : null;
        var id = RecommendationRequestIdentity.direct(CUSTOMER, "ranking",
                new Recommendation.Request(PET, List.of(BATH), ZERO, null), priority);
        var g = generation(id, 0);
        var model = switch (mode) {
            case EXPLICIT_PRIORITY, ADAPTIVE -> ModelVersion.ADAPTIVE_V2;
            default -> ModelVersion.KNOWLEDGE_BASED_V1;
        };
        var ranking = model == ModelVersion.KNOWLEDGE_BASED_V1
                ? new Ranking(model, mode, priority, Weights.defaults(), 0)
                : new Ranking(model, mode, priority, g.ranking().weights(), 1);
        var input = new Generation(id, ranking, g.needs(), g.baselinePrice(), 60, 0, null, null, List.of(), "none");
        assertThat(service.recordGenerated(input).request().ranking()).isEqualTo(ranking);
    }

    private static Option exposed(Option o, Integer offeredRank, Instant displayed, Instant selected) {
        return new Option(o.optionId(), o.recommendationId(), o.planId(), o.serviceIds(), o.itemsSnapshot(),
                new Exposure(o.exposure().generatedRank(), offeredRank, displayed, selected), o.totalPrice(),
                o.durationMinutes(), o.savings(), o.scores(), o.reasons(), o.extraServices());
    }

    @Test
    void mapsPersistedRanksAndReadsBackFinalOffer() {
        acceptInsert();
        var generated = service.recordGenerated(generation(ID, 3));
        var id = generated.request().recommendationId();
        var rows = generated.options();
        var after = List.of(exposed(rows.getFirst(), 2, null, null), rows.get(1), exposed(rows.getLast(), 1, null, null));
        when(repository.save(any(), anyList())).thenReturn(generated);
        var order = List.of(rows.getLast().optionId(), rows.getFirst().optionId());
        when(repository.markOffered(CUSTOMER, id, order)).thenReturn(APPLIED);
        when(repository.findOptions(CUSTOMER, id)).thenReturn(after);
        var result = service.recordGeneratedAndOffered(generation(ID, 3), List.of(3, 1));
        assertThat(result.options()).isEqualTo(after);
        assertThat(result.options()).extracting(o -> o.exposure().generatedRank()).containsExactly(1, 2, 3);
        assertThat(result.options()).extracting(o -> o.exposure().offeredRank()).containsExactly(2, null, 1);
        verify(repository).markOffered(CUSTOMER, id, order);
    }

    @Test
    void fullOfferRetryAndEmptyOfferFollowRepositorySemantics() {
        var id = UUID.randomUUID();
        var all = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(repository.markOffered(CUSTOMER, id, List.of())).thenReturn(RETRY);
        when(repository.markOffered(CUSTOMER, id, all)).thenReturn(APPLIED, RETRY);
        assertThat(service.markOffered(CUSTOMER, id, List.of())).isEqualTo(RETRY);
        assertThat(service.markOffered(CUSTOMER, id, all)).isEqualTo(APPLIED);
        assertThat(service.markOffered(CUSTOMER, id, all)).isEqualTo(RETRY);
    }

    @Test
    void rejectsDuplicateOversizedAndUnknownOffers() {
        var id = UUID.randomUUID();
        var option = UUID.randomUUID();
        assertThatIllegalArgumentException().isThrownBy(() ->
                service.markOffered(CUSTOMER, id, List.of(option, option)));
        assertThatIllegalArgumentException().isThrownBy(() ->
                service.markOffered(CUSTOMER, id, List.of(option, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())));
        acceptInsert();
        assertThatIllegalArgumentException().isThrownBy(() ->
                service.recordGeneratedAndOffered(generation(ID, 1), List.of(2)));
        verify(repository, never()).markOffered(any(), any(), anyList());
    }

    @Test
    void propagatesForeignUnknownAndConflictingOffers() {
        acceptInsert();
        var first = service.recordGenerated(generation(ID, 1));
        var id = UUID.randomUUID();
        var foreign = List.of(first.options().getFirst().optionId());
        var unknown = List.of(UUID.randomUUID());
        when(repository.markOffered(CUSTOMER, id, foreign)).thenReturn(NOT_FOUND);
        when(repository.markOffered(CUSTOMER, id, unknown)).thenReturn(NOT_FOUND);
        when(repository.markOffered(CUSTOMER, id, List.of())).thenReturn(CONFLICT, NOT_OFFERED);
        for (var options : List.of(foreign, unknown))
            assertThatExceptionOfType(OfferException.class).isThrownBy(() -> service.markOffered(CUSTOMER, id, options))
                    .extracting(OfferException::change).isEqualTo(NOT_FOUND);
        for (var change : List.of(CONFLICT, NOT_OFFERED))
            assertThatExceptionOfType(OfferException.class).isThrownBy(() -> service.markOffered(CUSTOMER, id, List.of()))
                    .extracting(OfferException::change).isEqualTo(change);
    }

    @Test
    void retryAndConflictNeverReplaceTheStoredGraph() {
        acceptInsert();
        var first = service.recordGenerated(generation(ID, 1));
        var r = first.request();
        var offered = List.of(exposed(first.options().getFirst(), 1, NOW, NOW));
        when(repository.findByKey(CUSTOMER, ID.requestKey(), 0)).thenReturn(Optional.of(r));
        when(repository.findOptions(CUSTOMER, r.recommendationId())).thenReturn(offered);
        var expected = new Saved(r, offered, false);
        assertThat(service.findExisting(ID)).contains(expected);
        assertThat(service.recordGeneratedAndOffered(generation(ID, 5, true), List.of(2))).isEqualTo(expected);
        var conflict = identity(CUSTOMER, PET, "client-id", 199999, 90);
        assertThatThrownBy(() -> service.findExisting(conflict)).isInstanceOf(RequestConflictException.class);
        assertThatThrownBy(() -> service.recordGenerated(generation(conflict, 1))).isInstanceOf(RequestConflictException.class);
        var stranger = identity(UUID.randomUUID(), PET, "client-id", 200000, 90);
        when(repository.findByKey(stranger.customerId(), ID.requestKey(), 0)).thenReturn(Optional.of(r));
        assertThat(service.findExisting(stranger)).isEmpty();
        verify(repository, times(1)).save(any(), anyList());
        verify(repository, never()).markOffered(any(), any(), anyList());
    }

    @Test
    void unwrapsOnlyTheRepositoryConflict() {
        var conflict = new RequestConflictException();
        var unrelated = new InvalidDataAccessApiUsageException("Unrelated", new IllegalStateException());
        when(repository.save(any(), anyList()))
                .thenThrow(new InvalidDataAccessApiUsageException("Translated", conflict))
                .thenThrow(unrelated);
        var g = generation(ID, 1);
        assertThatThrownBy(() -> service.recordGenerated(g)).isSameAs(conflict);
        assertThatThrownBy(() -> service.recordGenerated(g)).isSameAs(unrelated);
    }

    @Test
    void losingInsertReturnsWinnersOptionsWithoutOfferingLosersRanks() {
        acceptInsert();
        var first = service.recordGenerated(generation(ID, 1));
        var winner = new Saved(first.request(), List.of(exposed(first.options().getFirst(), 1, null, null)), false);
        when(repository.save(any(), anyList())).thenReturn(winner);
        var result = service.recordGeneratedAndOffered(generation(ID, 5, true), List.of(3, 2));
        assertThat(result).isSameAs(winner);
        verify(repository, never()).markOffered(any(), any(), anyList());
    }

    @Test
    void snapshotsAreExactImmutableAndLimitedToRecommendationFields() {
        acceptInsert();
        var g = generation(ID, 5);
        var plans = new ArrayList<>(g.plans());
        var caller = withPlans(g, 5, g.minPrice(), g.minDuration(), plans);
        var saved = service.recordGenerated(caller);
        assertThat(plans).containsExactlyElementsOf(g.plans());
        plans.clear();
        assertThat(caller.plans()).hasSize(3);
        var r = saved.request();
        assertThat(r.ranking().weights().wPrice()).isEqualTo(WEIGHT);
        assertThat(r.ranking().profileRevision()).isEqualTo(4_000_000_000L);
        var first = saved.options().getFirst();
        assertThat(first.scores().featurePrice()).isEqualTo(FEATURE);
        assertThat(first.scores().rawScore()).isEqualTo(RAW);
        assertThat(first.scores().componentScores().get("price").decimalValue()).isEqualTo(new BigDecimal("4.94"));
        var snapshot = r.engineSnapshot();
        assertThat(snapshot.at("/recommendations/0/rawScore").decimalValue()).isEqualTo(RAW);
        assertThat(snapshot.toString()).doesNotContain(CUSTOMER.toString(), PET.toString(), ID.requestKey(),
                "Authorization", "password", "token", "payment", "conversation");
        assertThat(snapshot.fieldNames()).toIterable().containsExactlyInAnyOrder("modelVersion", "baselinePrice",
                "baselineDurationMinutes", "candidateCount", "minPrice", "minDuration", "needs", "message", "recommendations");
        ((ObjectNode) snapshot).removeAll();
        ((ArrayNode) first.itemsSnapshot()).removeAll();
        assertThat(r.engineSnapshot().at("/recommendations/0/items/0/name").asText()).isEqualTo("Bath");
        assertThat(first.itemsSnapshot().size()).isOne();
        assertThat(caller.toString() + caller.plans().getFirst()).doesNotContain("Bath", "Original result", RAW.toString());
    }

    @Test
    void blocksUnapprovedOrInexactComponentData() {
        var g = generation(ID, 1);
        var p = g.plans().getFirst();
        for (var field : List.of("Authorization", "password", "refreshToken", "payment", "chat", "price")) {
            var node = (ObjectNode) p.scores().componentScores();
            node.put(field, "must never be persisted");
            var scores = new Scores(ONE, ONE, ONE, ONE, valueOf(100), node);
            var plan = new Plan(p.items(), p.totalPrice(), 60, ZERO, scores, p.reasons(), List.of());
            assertThatIllegalArgumentException().isThrownBy(() ->
                    service.recordGenerated(withPlans(g, 1, g.minPrice(), 60, List.of(plan))));
        }
        verify(repository, never()).save(any(), anyList());
    }

    @Test
    void rejectsInconsistentPlanTotalsDurationAndSavingsBeforeSaving() {
        var g = generation(ID, 1);
        var p = g.plans().getFirst();
        for (var bad : List.of(
                new Plan(p.items(), p.totalPrice().add(ONE), 60, ZERO, p.scores(), p.reasons(), List.of()),
                new Plan(p.items(), p.totalPrice(), 61, ZERO, p.scores(), p.reasons(), List.of()),
                new Plan(p.items(), p.totalPrice(), 60, ONE, p.scores(), p.reasons(), List.of()))) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    service.recordGenerated(withPlans(g, 1, g.minPrice(), 60, List.of(bad))))
                    .withMessageContaining("Inconsistent");
        }
        verify(repository, never()).save(any(), anyList());
    }
}

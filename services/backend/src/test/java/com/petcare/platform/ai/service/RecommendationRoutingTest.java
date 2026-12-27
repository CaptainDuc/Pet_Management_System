package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.ai.domain.RecommendationPreference;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.dto.Recommendation.EngineRequest;
import com.petcare.platform.ai.repository.RecommendationPreferenceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;
import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecommendationRoutingTest {
    private final RecommendationPreferenceRepository repository = mock(RecommendationPreferenceRepository.class);
    private final RecommendationRouting routing = new RecommendationRouting(new RecommendationProperties(true), repository);
    private final UUID customer = UUID.randomUUID(), pet = UUID.randomUUID();

    private RecommendationPreference profile(Weights weights, long revision) {
        return new RecommendationPreference(customer, pet, weights, revision, Instant.EPOCH, Instant.EPOCH);
    }

    @Test void mixedHasPrecedenceOverFlagAndNeitherReadsPreferences() {
        var off = new RecommendationRouting(new RecommendationProperties(false), repository);
        assertThat(off.select(customer, pet, LOW_PRICE, true, true).rankingMode()).isEqualTo(MIXED_V1);
        assertThat(off.select(customer, pet, LOW_PRICE, true, false).rankingMode()).isEqualTo(FEATURE_DISABLED);
        assertThat(routing.select(customer, pet, null, true, true).rankingMode()).isEqualTo(MIXED_V1);
        verifyNoInteractions(repository);
    }

    @Test void absentZeroInvalidAndDatabaseFailureDiffer() {
        when(repository.findByCustomerAndPet(customer, pet)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(profile(Weights.defaults(), 0)))
                .thenThrow(new IllegalArgumentException("bad weights"))
                .thenThrow(new DataAccessResourceFailureException("database offline"));
        for (var expected : List.of(COLD_START, COLD_START, INVALID_PROFILE)) {
            var result = routing.select(customer, pet, null, true, false);
            assertThat(result.rankingMode()).isEqualTo(expected);
            assertThat(result.priority()).isNull();
            assertThat(result.weights()).isEqualTo(Weights.defaults());
            assertThat(RecommendationRouting.weights(result)).isNull();
        }
        assertThatThrownBy(() -> routing.select(customer, pet, null, false, false))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test void explicitPriorityNeedsNoLearning() {
        for (var state : List.of(Optional.<RecommendationPreference>empty(), Optional.of(profile(Weights.defaults(), 0)))) {
            when(repository.findByCustomerAndPet(customer, pet)).thenReturn(state);
            for (var criterion : List.of(LOW_PRICE, SHORT_DURATION, FAMILIAR_SERVICE)) {
                var ranking = routing.select(customer, pet, criterion, true, false);
                assertThat(ranking.rankingMode()).isEqualTo(EXPLICIT_PRIORITY);
                assertThat(ranking.profileRevision()).isZero();
                assertThat(ranking.weights()).isEqualTo(PreferenceCalculator.feedbackVector(List.of(criterion)));
            }
            assertThat(routing.select(customer, pet, FAMILIAR_SERVICE, false, false).rankingMode()).isEqualTo(COLD_START);
        }
        when(repository.findByCustomerAndPet(customer, pet)).thenThrow(new IllegalArgumentException());
        assertThat(routing.select(customer, pet, LOW_PRICE, true, false).rankingMode()).isEqualTo(INVALID_PROFILE);
    }

    @Test void familiarNeedsHistoryAndNeverWritesTheProfile() {
        var row = profile(Weights.defaults(), 12);
        when(repository.findByCustomerAndPet(customer, pet)).thenReturn(Optional.of(row));
        var ignored = routing.select(customer, pet, FAMILIAR_SERVICE, false, false);
        assertThat(ignored.weights()).isEqualTo(row.weights());
        assertThat(ignored.rankingMode()).isEqualTo(ADAPTIVE);
        assertThat(ignored.priority()).isEqualTo(FAMILIAR_SERVICE);
        var applied = routing.select(customer, pet, FAMILIAR_SERVICE, true, false);
        assertThat(applied.rankingMode()).isEqualTo(EXPLICIT_PRIORITY);
        assertThat(applied.profileRevision()).isEqualTo(12);
        assertThat(applied.weights()).isEqualTo(new Weights(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE));
        verify(repository, times(2)).findByCustomerAndPet(customer, pet);
        verifyNoMoreInteractions(repository);
    }

    @Test void exactWireWeightsAreStringsOnlyInV2() {
        var tiny = new BigDecimal("4.369678129306629024149936547911642E-47");
        var row = profile(new Weights(BigDecimal.ONE, tiny, BigDecimal.ZERO), 800);
        when(repository.findByCustomerAndPet(customer, pet)).thenReturn(Optional.of(row));
        var mapper = new ObjectMapper();
        for (boolean mixed : List.of(false, true)) {
            var ranking = routing.select(customer, pet, null, false, mixed);
            var wire = mapper.valueToTree(new EngineRequest(List.of(), List.of(), Set.of(), null, 210,
                    ranking.modelVersion().dbValue(), true, RecommendationRouting.weights(ranking)));
            assertThat(wire.has("weights")).isEqualTo(!mixed);
            if (!mixed) {
                assertThat(wire.at("/weights/duration").textValue()).isEqualTo(tiny.toString());
                assertThat(wire.at("/weights/price").textValue()).isEqualTo("1");
                assertThat(wire.at("/weights/history").textValue()).isEqualTo("0");
            }
        }
    }
}

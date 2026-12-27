package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.petcare.platform.ai.domain.RecommendationTracking.ModelVersion.*;
import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;
import static com.petcare.platform.ai.service.RecommendationExplanationService.compare;
import static java.math.BigDecimal.*;
import static org.assertj.core.api.Assertions.assertThat;

class RecommendationExplanationServiceTest {
    private static final Ranking V1 = new Ranking(KNOWLEDGE_BASED_V1, COLD_START, null, Weights.defaults(), 0);
    private static final Ranking V2 = new Ranking(ADAPTIVE_V2, ADAPTIVE, null, Weights.defaults(), 1);
    private static final UUID REQUEST = UUID.randomUUID();

    private Option option(int rank, long price, int minutes, BigDecimal raw) {
        var json = JsonNodeFactory.instance;
        var components = json.objectNode().put("needs", 40).put("price", 35).put("duration", 15).put("history", 10);
        return new Option(UUID.randomUUID(), REQUEST, UUID.randomUUID(), List.of(new UUID(0, rank)),
                json.arrayNode().add(json.objectNode()), new Exposure(rank, rank, null, null), valueOf(price),
                minutes, ZERO, new Scores(ONE, ONE, ONE, raw, valueOf(100), components), List.of("full"), List.of());
    }

    @Test void equalDisplayUsesStoredV2KeyButV1BreaksTiesOnCost() {
        var a = option(1, 100000, 60, ONE);
        var b = option(2, 100001, 60, ONE.subtract(new BigDecimal("1e-33")));
        assertThat(compare(V2, a, b).reason()).contains("trước khi làm tròn").doesNotContain("giá");
        assertThat(compare(V1, a, b).reason()).contains("giá thấp hơn");
    }

    @Test void saturatedScoresUseOnlyTheTieBreakEvenWithZeroPrice() {
        var a = option(1, 0, 60, ONE);
        var b = option(2, 0, 60, ONE);
        var tie = compare(V2, a, b);
        assertThat(tie.reason()).contains("quy tắc sắp xếp cố định").doesNotContain("ưu tiên", a.optionId().toString());
        assertThat(tie.scoreDelta()).isZero();
        assertThat(tie.priceDelta()).isZero();
        assertThat(compare(V2, a, option(2, 0, 75, ONE)).reason()).contains("thời lượng ngắn hơn");
        assertThat(compare(V2, a, option(2, 1, 45, ONE)).reason()).contains("giá thấp hơn");
    }

    @Test void equalVisiblePercentagesHaveNoChange() {
        var change = RecommendationInteractions.change(new BigDecimal("0.501231"), new BigDecimal("0.501249"));
        assertThat(change.deltaPoints()).isZero();
        assertThat(change.before()).isNotEqualTo(change.after());
    }
}

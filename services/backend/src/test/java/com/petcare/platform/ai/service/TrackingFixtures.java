package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.dto.Recommendation;
import com.petcare.platform.ai.dto.Recommendation.Item;
import com.petcare.platform.ai.service.RecommendationTrackingService.Generation;
import com.petcare.platform.ai.service.RecommendationTrackingService.Plan;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static java.math.BigDecimal.*;

final class TrackingFixtures {
    private TrackingFixtures() {}

    static final UUID BATH = new UUID(0, 1);
    static final BigDecimal FEATURE = new BigDecimal("0.66666666666666666666666666666666666666");
    static final BigDecimal RAW = new BigDecimal("0.83333333333333333333333333333333333333");
    static final BigDecimal WEIGHT = new BigDecimal("0.12345678901234567890123456789012345678");

    static RecommendationRequestIdentity identity(UUID customer, UUID pet, String key, long budget, int minutes) {
        return RecommendationRequestIdentity.direct(customer, key,
                new Recommendation.Request(pet, List.of(BATH), valueOf(budget), minutes), null);
    }

    static Generation generation(RecommendationRequestIdentity identity, int count) {
        return generation(identity, count, false);
    }

    // For five candidates the two unseen plans attain the minima. Only three familiar plans are returned.
    static Generation generation(RecommendationRequestIdentity identity, int count, boolean changed) {
        var price = valueOf(changed ? 150000 : 120000);
        int minutes = changed ? 75 : 60;
        var weight = changed ? new BigDecimal("0.25") : WEIGHT;
        var weights = new Weights(weight, new BigDecimal("0.5").subtract(weight), new BigDecimal("0.5"));
        var ranking = new Ranking(ModelVersion.ADAPTIVE_V2, RankingMode.ADAPTIVE, null, weights,
                changed ? 4_000_000_001L : 4_000_000_000L);
        var bath = new Item(BATH, changed ? "New bath" : "Bath", price, minutes);
        if (count == 0)
            return new Generation(identity, ranking, List.of(bath), price, minutes, 0, null, null, List.of(), "None");
        boolean full = count <= 3;
        var components = JsonNodeFactory.instance.objectNode().put("needs", 40)
                .put("price", new BigDecimal(changed ? (full ? "15.00" : "10.00") : (full ? "7.41" : "4.94")))
                .put("duration", new BigDecimal(changed ? (full ? "15.00" : "10.00") : (full ? "22.59" : "15.06")))
                .put("history", 30);
        var scores = new Scores(full ? ONE : FEATURE, full ? ONE : FEATURE, ONE,
                full ? ONE : RAW, valueOf(full ? 100 : 90), components);
        var plans = IntStream.rangeClosed(1, Math.min(count, 3)).mapToObj(i -> {
            var item = i == 1 ? bath : new Item(new UUID(0, (changed ? 10 : 0) + i), "Combo " + i, price, minutes);
            return new Plan(List.of(item), price, minutes, ZERO, scores, List.of("Familiar", "Tắm, sấy"),
                    i == 1 ? List.of() : List.of("Extra " + i));
        }).toList();
        return new Generation(identity, ranking, List.of(bath), price, minutes, count,
                full ? price : valueOf(changed ? 100000 : 80000), full ? minutes : (changed ? 50 : 40),
                plans, changed ? "Updated result" : "Original result");
    }
}

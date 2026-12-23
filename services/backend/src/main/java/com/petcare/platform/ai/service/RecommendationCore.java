package com.petcare.platform.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.ai.domain.RecommendationTracking;
import com.petcare.platform.ai.domain.RecommendationTracking.Ranking;
import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.ai.service.RecommendationTrackingService.Generation;
import com.petcare.platform.ai.service.RecommendationTrackingService.Plan;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;
import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.FAMILIAR_SERVICE;

/** The caller owns the transaction boundaries, replay and final offer order. */
@Component
@RequiredArgsConstructor
class RecommendationCore {
    private final RecommendationService services;
    private final RecommendationClient engine;
    private final RecommendationRouting routing;
    private final ObjectMapper json;
    private final MeterRegistry meters;

    record Prepared(RecommendationRequestIdentity identity, RecommendationService.Catalog catalog, Ranking ranking) {}

    Prepared prepare(RecommendationRequestIdentity identity, Request request) {
        var catalog = services.catalog(identity.customerId(), request);
        var input = identity.input();
        var ranking = routing.select(identity.customerId(), input.petId(), input.priority(),
                !catalog.history().isEmpty(), identity.mixed());
        return new Prepared(identity, catalog, ranking);
    }

    Generation generate(Prepared prepared) {
        var input = prepared.identity.input();
        var ranking = prepared.ranking;
        boolean paused = ranking.rankingMode() == FEATURE_DISABLED && ranking.controlVersion() > 0;
        var history = paused ? java.util.Set.<java.util.UUID>of() : prepared.catalog.history();
        var payload = new EngineRequest(input.serviceIds(), prepared.catalog.services(), history,
                input.budget(), input.maxDurationMinutes(), ranking.modelVersion().dbValue(), true,
                RecommendationRouting.weights(ranking));
        var timer = Timer.start(meters);
        EngineResponse result;
        List<Plan> plans;
        boolean success = false;
        try {
            result = engine.recommend(payload);
            plans = RecommendationValidator.validate(payload, ranking.weights(), result);
            success = true;
        } finally {
            timer.stop(meters.timer(RecommendationMonitoring.ENGINE_TIMER, "result", success ? "ok" : "error"));
        }
        String message = result.message();
        if (paused) message += " Đang tạm dừng cá nhân hóa gợi ý dịch vụ cho bé.";
        if (ranking.rankingMode() == EXPLICIT_PRIORITY) {
            String focus = switch (ranking.priority()) {
                case LOW_PRICE -> "giá thấp";
                case SHORT_DURATION -> "thời lượng ngắn";
                case FAMILIAR_SERVICE -> "dịch vụ bé từng dùng";
            };
            message += " Chỉ lần này, PetCare ưu tiên " + focus + ". Sở thích đã lưu của bé vẫn giữ nguyên.";
        } else if (ranking.rankingMode() == COLD_START && ranking.priority() == FAMILIAR_SERVICE)
            message += " Bé chưa có lịch sử dịch vụ để ưu tiên. PetCare dùng tiêu chí mặc định.";
        else if (ranking.rankingMode() == ADAPTIVE && ranking.priority() == FAMILIAR_SERVICE)
            message += " Bé chưa có lịch sử sử dụng dịch vụ. Gợi ý này dùng sở thích đã học.";
        return new Generation(prepared.identity, ranking, prepared.catalog.needs(), result.baselinePrice(),
                result.baselineDurationMinutes(), result.candidateCount(), result.diagnostics().minPrice(),
                result.diagnostics().minDurationMinutes(), plans, message);
    }

    Response response(RecommendationTracking.Request r, List<RecommendationTracking.Option> rows, String petName) {
        var c = r.candidates();
        var options = rows.stream().map(this::option).toList();
        var ranking = r.ranking();
        return new Response(ranking.modelVersion().dbValue(), r.petId(), petName,
                json.convertValue(r.engineSnapshot().get("needs"), new TypeReference<List<Item>>() {}),
                c.baselinePrice(), c.baselineDuration(), c.budget(), c.maxDurationMinutes(), c.candidateCount(),
                options, r.message(), r.recommendationId(), ranking.rankingMode(),
                ranking.rankingMode() == EXPLICIT_PRIORITY, r.generatedAt());
    }

    private Option option(RecommendationTracking.Option o) {
        return new Option(o.serviceIds(), json.convertValue(o.itemsSnapshot(), new TypeReference<List<Item>>() {}),
                o.totalPrice(), o.durationMinutes(), o.savings(), o.scores().score(),
                json.convertValue(o.scores().componentScores(), Scores.class),
                o.reasons(), o.extraServices(), o.optionId());
    }
}

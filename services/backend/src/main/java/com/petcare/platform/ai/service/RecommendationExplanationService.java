package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.dto.Recommendation.EngineWeights;
import com.petcare.platform.ai.dto.Recommendation.Scores;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.pet.repository.PetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;

import static com.petcare.platform.ai.domain.RecommendationTracking.ModelVersion.ADAPTIVE_V2;
import static java.math.MathContext.DECIMAL128;
import static java.math.RoundingMode.HALF_UP;
import static org.springframework.http.HttpStatus.NOT_FOUND;

/** Read only the original, validated offer. Never regenerate a plan from a live profile or catalog. */
@Service
@RequiredArgsConstructor
public class RecommendationExplanationService {
    private final RecommendationTrackingRepository tracking;
    private final PetRepository pets;

    public record Explanation(UUID recommendationId, String modelVersion, RankingMode rankingMode, String basis,
                              EngineWeights weights, List<String> needs, BigDecimal budget, int maxDurationMinutes,
                              List<ExplainedPlan> options, List<Comparison> comparisons) {}
    public record ExplainedPlan(UUID optionId, int rank, String name, List<String> components, List<String> extras,
                                BigDecimal totalPrice, int durationMinutes, BigDecimal budgetLeft, int minutesLeft,
                                BigDecimal score, Scores contributions) {}
    // Signed deltas are always for the higher-ranked plan minus the other plan.
    public record Comparison(UUID higherId, UUID lowerId, BigDecimal priceDelta, int minutesDelta,
                             BigDecimal scoreDelta, BigDecimal pricePoints, BigDecimal durationPoints,
                             BigDecimal historyPoints, String reason) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Explanation explain(UUID customer, UUID id) {
        var request = tracking.findById(customer, id)
                .filter(r -> r.ranking().rankingMode() != RankingMode.MIXED_V1)
                .orElseThrow(RecommendationExplanationService::missing);
        if (pets.findByIdAndActiveTrue(request.petId()).filter(p -> customer.equals(p.getOwnerId())).isEmpty())
            throw missing();
        var offered = tracking.findOffered(customer, id);
        if (offered.isEmpty()) throw missing();

        var snapshot = request.engineSnapshot();
        var limits = request.candidates();
        var ranking = request.ranking();
        var plans = new ArrayList<ExplainedPlan>();
        var comparisons = new ArrayList<Comparison>();
        var explained = new ArrayList<Option>();
        for (var option : offered) {
            var names = names(option.itemsSnapshot(), option.serviceIds());
            if (names.isEmpty()) continue;
            var original = snapshot.path("recommendations").path(option.exposure().generatedRank() - 1);
            var components = original.path("items").equals(option.itemsSnapshot())
                    ? components(original.path("components")) : List.<String>of();
            plans.add(new ExplainedPlan(option.optionId(), option.exposure().offeredRank(), String.join(" + ", names),
                    components, option.extraServices(), option.totalPrice(), option.durationMinutes(),
                    limits.budget() == null ? null : limits.budget().subtract(option.totalPrice()),
                    limits.maxDurationMinutes() - option.durationMinutes(), option.scores().score(), parts(option)));
            explained.add(option);
        }
        for (int i = 0; i < explained.size(); i++) {
            for (int j = i + 1; j < explained.size(); j++) {
                var a = explained.get(i);
                var b = explained.get(j);
                comparisons.add(a.exposure().generatedRank() < b.exposure().generatedRank()
                        ? compare(ranking, a, b) : compare(ranking, b, a));
            }
        }
        return new Explanation(id, ranking.modelVersion().dbValue(), ranking.rankingMode(), basis(ranking),
                RecommendationRouting.weights(ranking), names(snapshot.path("needs"), limits.serviceIds()),
                limits.budget(), limits.maxDurationMinutes(), plans, comparisons);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(NOT_FOUND, "RECOMMENDATION_NOT_FOUND");
    }

    private static List<String> names(JsonNode items, List<UUID> ids) {
        if (!items.isArray() || items.size() != ids.size()) return List.of();
        var expected = new HashSet<String>();
        ids.forEach(id -> expected.add(id.toString()));
        var result = new ArrayList<String>();
        for (var item : items) {
            var name = item.path("name");
            if (!expected.remove(item.path("id").asText()) || !name.isTextual() || name.asText().isBlank())
                return List.of();
            result.add(name.asText());
        }
        return result;
    }

    private static List<String> components(JsonNode array) {
        var result = new ArrayList<String>();
        if (array.isArray()) for (var item : array) {
            if (!item.isTextual() || item.asText().isBlank()) return List.of();
            result.add(item.asText());
        }
        return result;
    }

    static String basis(Ranking ranking) {
        return switch (ranking.rankingMode()) {
            case FEATURE_DISABLED -> ranking.controlVersion() > 0
                    ? "Lúc gợi ý, bạn đã tạm dừng cá nhân hóa. PetCare dùng mức mặc định và bỏ qua lịch sử dịch vụ."
                    : "PetCare dùng tiêu chí mặc định để so sánh các phương án.";
            case COLD_START -> "PetCare dùng tiêu chí mặc định để đánh giá chi phí, thời lượng và mức độ quen thuộc của dịch vụ.";
            case INVALID_PROFILE -> "Lần này, PetCare dùng tiêu chí mặc định để đánh giá các phương án phù hợp với yêu cầu.";
            case ADAPTIVE -> ranking.profileRevision() > 0
                    ? "PetCare đã điều chỉnh mức ảnh hưởng của từng tiêu chí theo phản hồi trước đây cho bé."
                    : "PetCare so sánh các phương án theo mức ảnh hưởng của từng tiêu chí trong lần gợi ý này.";
            case EXPLICIT_PRIORITY -> "Trong lần tìm này, bạn ưu tiên " + switch (ranking.priority()) {
                case LOW_PRICE -> "giá thấp.";
                case SHORT_DURATION -> "thời gian thực hiện ngắn.";
                case FAMILIAR_SERVICE -> "dịch vụ bé từng sử dụng.";
            };
            case MIXED_V1 -> throw missing();
        };
    }

    private static Scores parts(Option o) {
        var c = o.scores().componentScores();
        for (var key : List.of("needs", "price", "duration", "history"))
            if (!c.path(key).isNumber()) return null;
        return new Scores(c.get("needs").decimalValue(), c.get("price").decimalValue(),
                c.get("duration").decimalValue(), c.get("history").decimalValue());
    }

    private record Points(BigDecimal price, BigDecimal duration, BigDecimal history) {}

    private static Points points(Ranking ranking, Option o) {
        var c = parts(o);
        if (c == null) return null;
        // V1 ranks the sum of individually rounded components. Its diagnostic raw score is irrelevant.
        if (ranking.modelVersion() != ADAPTIVE_V2) return new Points(c.price(), c.duration(), c.history());
        var w = ranking.weights();
        var s = o.scores();
        return new Points(contribution(w.wPrice(), s.featurePrice()), contribution(w.wDuration(), s.featureDuration()),
                contribution(w.wHistory(), s.featureHistory()));
    }

    private static BigDecimal contribution(BigDecimal weight, BigDecimal feature) {
        return weight.multiply(feature, DECIMAL128).multiply(BigDecimal.valueOf(60), DECIMAL128);
    }

    static Comparison compare(Ranking ranking, Option higher, Option lower) {
        var money = higher.totalPrice().subtract(lower.totalPrice());
        int minutes = higher.durationMinutes() - lower.durationMinutes();
        var shown = higher.scores().score().subtract(lower.scores().score());
        // The stored V2 ordering key already includes saturation at one.
        int order = ranking.modelVersion() == ADAPTIVE_V2
                ? higher.scores().rawScore().compareTo(lower.scores().rawScore()) : shown.signum();
        var a = points(ranking, higher);
        var b = points(ranking, lower);
        BigDecimal price = null, time = null, history = null;
        var advantages = new ArrayList<String>();
        if (a != null && b != null) {
            price = a.price.subtract(b.price);
            time = a.duration.subtract(b.duration);
            history = a.history.subtract(b.history);
            if (price.signum() > 0) advantages.add("giá");
            if (time.signum() > 0) advantages.add("thời gian thực hiện");
            if (history.signum() > 0) advantages.add("dịch vụ quen thuộc");
        }
        String reason = null;
        if (order == 0) {
            if (money.signum() < 0) reason = "Hai phương án bằng điểm nên mức giá thấp hơn được ưu tiên.";
            else if (money.signum() == 0 && minutes < 0)
                reason = "Hai phương án bằng điểm và bằng giá nên thời lượng ngắn hơn được ưu tiên.";
            else if (money.signum() == 0 && minutes == 0)
                reason = "Điểm, giá và thời lượng đều bằng nhau. Thứ tự lúc này chỉ theo quy tắc sắp xếp cố định.";
        } else if (order > 0) {
            if (shown.signum() == 0)
                reason = "Điểm hiển thị bằng nhau sau khi làm tròn. Điểm trước khi làm tròn quyết định thứ tự.";
            else if (!advantages.isEmpty())
                reason = "Lợi thế về " + String.join(" và ", advantages) + " giúp "
                        + String.join(" + ", names(higher.itemsSnapshot(), higher.serviceIds())) + " xếp trên.";
        }
        return new Comparison(higher.optionId(), lower.optionId(), money, minutes, shown,
                display(price), display(time), display(history), reason);
    }

    private static BigDecimal display(BigDecimal points) {
        return points == null ? null : points.setScale(2, HALF_UP);
    }
}

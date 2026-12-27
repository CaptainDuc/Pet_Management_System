package com.petcare.platform.ai.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

public final class RecommendationTracking {
    private static final BigDecimal MAX_MONEY = new BigDecimal("9999999999999.99");
    private static final BigDecimal MAX_BUDGET = BigDecimal.valueOf(1_000_000_000);

    private RecommendationTracking() {}

    public enum Source { DIRECT, CHAT_RULE, CHAT_AGENT }

    public enum ModelVersion {
        KNOWLEDGE_BASED_V1("knowledge-based-v1"), ADAPTIVE_V2("adaptive-v2");

        private final String dbValue;

        ModelVersion(String dbValue) { this.dbValue = dbValue; }

        public String dbValue() { return dbValue; }

        public static ModelVersion fromDbValue(String value) {
            for (var version : values()) {
                if (version.dbValue.equals(value)) return version;
            }
            throw new IllegalArgumentException("Unknown service model version");
        }
    }

    public enum RankingMode {
        COLD_START(ModelVersion.KNOWLEDGE_BASED_V1),
        ADAPTIVE(ModelVersion.ADAPTIVE_V2),
        EXPLICIT_PRIORITY(ModelVersion.ADAPTIVE_V2),
        FEATURE_DISABLED(ModelVersion.KNOWLEDGE_BASED_V1),
        MIXED_V1(ModelVersion.KNOWLEDGE_BASED_V1),
        INVALID_PROFILE(ModelVersion.KNOWLEDGE_BASED_V1);

        private final ModelVersion version;

        RankingMode(ModelVersion version) { this.version = version; }
    }

    public record RequestHash(byte[] bytes) {
        public RequestHash {
            if (requireNonNull(bytes, "bytes").length != 32)
                throw new IllegalArgumentException("Expected a 32-byte request hash");
            bytes = bytes.clone();
        }

        @Override public byte[] bytes() { return bytes.clone(); }

        @Override public boolean equals(Object other) {
            return other instanceof RequestHash hash && Arrays.equals(bytes, hash.bytes);
        }

        @Override public int hashCode() { return Arrays.hashCode(bytes); }
        @Override public String toString() { return "RequestHash[redacted]"; }
    }

    public record Ranking(ModelVersion modelVersion, RankingMode rankingMode, Criterion priority,
                          Weights weights, long profileRevision, long controlVersion) {
        public Ranking(ModelVersion version, RankingMode mode, Criterion priority, Weights weights, long revision) {
            this(version, mode, priority, weights, revision, 0);
        }

        public Ranking {
            requireNonNull(modelVersion, "modelVersion");
            requireNonNull(rankingMode, "rankingMode");
            requireNonNull(weights, "weights");
            if (rankingMode.version != modelVersion) throw new IllegalArgumentException("Incompatible ranking mode");
            if (rankingMode == RankingMode.EXPLICIT_PRIORITY && priority == null)
                throw new IllegalArgumentException("Missing explicit priority");
            if (profileRevision < 0) throw new IllegalArgumentException("Negative profileRevision");
        }

        @Override public String toString() { return "Ranking[mode=" + rankingMode + "]"; }
    }

    public record CandidateSummary(List<UUID> serviceIds, BigDecimal budget, int maxDurationMinutes,
                                   BigDecimal baselinePrice, int baselineDuration, int candidateCount,
                                   BigDecimal minPrice, Integer minDuration) {
        public CandidateSummary {
            serviceIds = services(serviceIds);
            if (budget != null) amount(budget, MAX_BUDGET, "budget");
            range(maxDurationMinutes, 15, 210, "maxDurationMinutes");
            amount(baselinePrice, MAX_MONEY, "baselinePrice");
            range(baselineDuration, 1, Short.MAX_VALUE, "baselineDuration");
            if (candidateCount < 0) throw new IllegalArgumentException("Negative candidateCount");
            if (candidateCount == 0) {
                if (minPrice != null || minDuration != null)
                    throw new IllegalArgumentException("Unexpected minima without candidates");
            } else {
                amount(minPrice, budget == null ? MAX_MONEY : budget, "minPrice");
                range(requireNonNull(minDuration, "minDuration"), 1, maxDurationMinutes, "minDuration");
            }
        }

        @Override public String toString() { return "CandidateSummary[count=" + candidateCount + "]"; }
    }

    public record Request(UUID recommendationId, UUID customerId, UUID petId, UUID conversationId,
                          String requestKey, int callNo, RequestHash requestHash, Source source,
                          Ranking ranking, CandidateSummary candidates, JsonNode engineSnapshot,
                          String message, Instant generatedAt) {
        public Request {
            requireNonNull(recommendationId, "recommendationId");
            requireNonNull(customerId, "customerId");
            requireNonNull(petId, "petId");
            requireNonNull(requestHash, "requestHash");
            requireNonNull(source, "source");
            requireNonNull(ranking, "ranking");
            requireNonNull(candidates, "candidates");
            requireNonNull(message, "message");
            requireNonNull(generatedAt, "generatedAt");
            if (requireNonNull(requestKey, "requestKey").isBlank()
                    || requestKey.codePointCount(0, requestKey.length()) > 100)
                throw new IllegalArgumentException("Invalid requestKey");
            range(callNo, 0, Short.MAX_VALUE, "callNo");
            engineSnapshot = objectSnapshot(engineSnapshot, "engineSnapshot");
        }

        @Override public JsonNode engineSnapshot() { return engineSnapshot.deepCopy(); }
        @Override public String toString() { return "Request[source=" + source + "]"; }
    }

    public record Exposure(int generatedRank, Integer offeredRank, Instant displayedAt, Instant selectedAt) {
        public Exposure {
            range(generatedRank, 1, 3, "generatedRank");
            if (offeredRank != null) range(offeredRank, 1, 3, "offeredRank");
            // A legacy client may select an offered option without reporting a display.
            if (offeredRank == null && (displayedAt != null || selectedAt != null))
                throw new IllegalArgumentException("Unoffered option cannot be displayed or selected");
        }

        @Override public String toString() { return "Exposure[generatedRank=" + generatedRank + "]"; }
    }

    public record Scores(BigDecimal featurePrice, BigDecimal featureDuration, BigDecimal featureHistory,
                         BigDecimal rawScore, BigDecimal score, JsonNode componentScores) {
        public Scores {
            unitInterval(featurePrice, "featurePrice");
            unitInterval(featureDuration, "featureDuration");
            unitInterval(featureHistory, "featureHistory");
            unitInterval(rawScore, "rawScore");
            amount(score, BigDecimal.valueOf(100), "score");
            componentScores = objectSnapshot(componentScores, "componentScores");
        }

        @Override public JsonNode componentScores() { return componentScores.deepCopy(); }
        @Override public String toString() { return "Scores[redacted]"; }
    }

    public record Option(UUID optionId, UUID recommendationId, UUID planId, List<UUID> serviceIds,
                         JsonNode itemsSnapshot, Exposure exposure, BigDecimal totalPrice,
                         int durationMinutes, BigDecimal savings, Scores scores,
                         List<String> reasons, List<String> extraServices) {
        public Option {
            requireNonNull(optionId, "optionId");
            requireNonNull(recommendationId, "recommendationId");
            requireNonNull(planId, "planId");
            requireNonNull(exposure, "exposure");
            requireNonNull(scores, "scores");
            serviceIds = services(serviceIds);
            if (!requireNonNull(itemsSnapshot, "itemsSnapshot").isArray() || itemsSnapshot.size() != serviceIds.size())
                throw new IllegalArgumentException("Expected one item per service");
            for (var item : itemsSnapshot) {
                if (!item.isObject()) throw new IllegalArgumentException("Expected item object");
            }
            itemsSnapshot = copyJson(itemsSnapshot);
            amount(totalPrice, MAX_MONEY, "totalPrice");
            range(durationMinutes, 1, 210, "durationMinutes");
            amount(savings, MAX_MONEY, "savings");
            reasons = List.copyOf(reasons);
            if (reasons.isEmpty()) throw new IllegalArgumentException("Missing option reasons");
            extraServices = List.copyOf(extraServices);
        }

        @Override public JsonNode itemsSnapshot() { return itemsSnapshot.deepCopy(); }
        @Override public String toString() { return "Option[" + exposure + "]"; }
    }

    private static List<UUID> services(List<UUID> ids) {
        var copy = List.copyOf(ids);
        range(copy.size(), 1, 6, "serviceIds size");
        if (new HashSet<>(copy).size() != copy.size()) throw new IllegalArgumentException("Duplicate service ID");
        return copy;
    }

    private static void range(int value, int min, int max, String field) {
        if (value < min || value > max) throw new IllegalArgumentException("Invalid " + field);
    }

    private static void unitInterval(BigDecimal value, String field) {
        if (requireNonNull(value, field).signum() < 0 || value.compareTo(BigDecimal.ONE) > 0)
            throw new IllegalArgumentException(field + " outside [0,1]");
    }

    private static void amount(BigDecimal value, BigDecimal max, String field) {
        if (requireNonNull(value, field).signum() < 0 || value.compareTo(max) > 0
                || value.stripTrailingZeros().scale() > 2)
            throw new IllegalArgumentException("Invalid " + field);
    }

    private static JsonNode objectSnapshot(JsonNode node, String field) {
        if (!requireNonNull(node, field).isObject()) throw new IllegalArgumentException("Expected object for " + field);
        return copyJson(node);
    }

    private static JsonNode copyJson(JsonNode node) {
        validateJson(node);
        return node.deepCopy();
    }

    private static void validateJson(JsonNode node) {
        // Jackson's deepCopy shares value nodes, including mutable POJO and binary payloads.
        if (node.isPojo() || node.isBinary() || node.isMissingNode()
                || ((node.isFloat() || node.isDouble()) && !Double.isFinite(node.doubleValue())))
            throw new IllegalArgumentException("Expected a plain JSON value");
        node.forEach(RecommendationTracking::validateJson);
    }
}

package com.petcare.platform.ai.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.LOW_PRICE;
import static com.petcare.platform.ai.domain.RecommendationTracking.ModelVersion.*;
import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;
import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static org.assertj.core.api.Assertions.*;

class RecommendationTrackingTest {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final UUID REQUEST = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID PET = UUID.randomUUID();
    private static final UUID SERVICE = UUID.randomUUID();
    private static final UUID OPTION = UUID.randomUUID();
    private static final UUID PLAN = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-17T10:55:03.123456Z");

    private static CandidateSummary summary(List<UUID> ids, int count, BigDecimal price, Integer minutes) {
        return new CandidateSummary(ids, null, 210, ZERO, 60, count, price, minutes);
    }

    private static Request request(String key, int callNo, RequestHash hash, JsonNode snapshot) {
        return new Request(REQUEST, CUSTOMER, PET, null, key, callNo, hash, Source.DIRECT,
                new Ranking(KNOWLEDGE_BASED_V1, COLD_START, null, Weights.defaults(), 0),
                summary(List.of(SERVICE), 0, null, null), snapshot, "private message", NOW);
    }

    private static Option option(List<UUID> ids, JsonNode items, List<String> reasons, List<String> extras,
                                 BigDecimal price, int minutes, BigDecimal savings) {
        return new Option(OPTION, REQUEST, PLAN, ids, items, new Exposure(1, 1, null, NOW),
                price, minutes, savings, new Scores(ONE, ONE, ZERO, ONE, BigDecimal.valueOf(100), JSON.objectNode()),
                reasons, extras);
    }

    @Test
    void modelVersionsRequireExactDatabaseValues() {
        assertThat(KNOWLEDGE_BASED_V1.dbValue()).isEqualTo("knowledge-based-v1");
        assertThat(ADAPTIVE_V2.dbValue()).isEqualTo("adaptive-v2");
        for (var version : ModelVersion.values()) {
            assertThat(ModelVersion.fromDbValue(version.dbValue())).isSameAs(version);
            assertThatIllegalArgumentException().isThrownBy(() -> ModelVersion.fromDbValue(version.name()));
        }
        assertThatIllegalArgumentException().isThrownBy(() -> ModelVersion.fromDbValue("products-v1"));
        assertThatIllegalArgumentException().isThrownBy(() -> ModelVersion.fromDbValue("adaptive-v2 "));
        assertThat(Source.values()).extracting(Enum::name).containsExactly("DIRECT", "CHAT_RULE", "CHAT_AGENT");
    }

    @ParameterizedTest
    @CsvSource({"COLD_START,knowledge-based-v1", "FEATURE_DISABLED,knowledge-based-v1", "MIXED_V1,knowledge-based-v1",
            "INVALID_PROFILE,knowledge-based-v1", "ADAPTIVE,adaptive-v2", "EXPLICIT_PRIORITY,adaptive-v2"})
    void enforcesAllModelAndModePairs(RankingMode mode, String dbValue) {
        var model = ModelVersion.fromDbValue(dbValue);
        var wrong = model == ADAPTIVE_V2 ? KNOWLEDGE_BASED_V1 : ADAPTIVE_V2;
        var priority = mode == EXPLICIT_PRIORITY ? LOW_PRICE : null;
        var ranking = new Ranking(model, mode, priority, Weights.defaults(), 0);
        assertThat(ranking.priority()).isEqualTo(priority);
        assertThatIllegalArgumentException().isThrownBy(() -> new Ranking(wrong, mode, priority, Weights.defaults(), 0));
    }

    @Test
    void explicitPriorityIsRequiredAndRequestRevisionCannotBeNegative() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Ranking(ADAPTIVE_V2, EXPLICIT_PRIORITY, null, Weights.defaults(), 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Ranking(ADAPTIVE_V2, ADAPTIVE, null, Weights.defaults(), -1));
        assertThatNullPointerException().isThrownBy(() -> new Ranking(ADAPTIVE_V2, ADAPTIVE, null, null, 1));
    }

    @Test
    void hashAndEnclosingRequestHaveStableContentEquality() {
        var bytes = new byte[32];
        var hash = new RequestHash(bytes);
        var row = request("private key", 0, hash, JSON.objectNode());
        var same = request("private key", 0, new RequestHash(bytes), JSON.objectNode());
        int original = row.hashCode();
        bytes[0] = 1;
        row.requestHash().bytes()[1] = 2;
        assertThat(row.requestHash().bytes()).containsExactly(new byte[32]);
        assertThat(hash).isNotEqualTo(new RequestHash(bytes));
        assertThat(row).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(row.hashCode()).isEqualTo(original);
        assertThat(hash.toString()).doesNotContain(Arrays.toString(bytes), "[B@");
        assertThatIllegalArgumentException().isThrownBy(() -> new RequestHash(new byte[31]));
        assertThatIllegalArgumentException().isThrownBy(() -> new RequestHash(new byte[33]));
    }

    @Test
    void validatesRequestIdentityAndAllowsEmptyResultWithNullableFields() {
        var key = "🐈".repeat(100);
        var hash = new RequestHash(new byte[32]);
        var row = request(key, Short.MAX_VALUE, hash, JSON.objectNode());
        assertThat(row.conversationId()).isNull();
        assertThat(row.candidates().budget()).isNull();
        assertThat(row.candidates().minPrice()).isNull();
        assertThat(row.candidates().minDuration()).isNull();
        assertThat(row.ranking().priority()).isNull();
        assertThat(row.generatedAt()).isEqualTo(NOW);
        assertThatIllegalArgumentException().isThrownBy(() -> request(" ", 0, hash, JSON.objectNode()));
        assertThatIllegalArgumentException().isThrownBy(() -> request(key + "x", 0, hash, JSON.objectNode()));
        assertThatIllegalArgumentException().isThrownBy(() -> request(key, -1, hash, JSON.objectNode()));
        assertThatIllegalArgumentException().isThrownBy(() -> request(key, 32768, hash, JSON.objectNode()));
        assertThatNullPointerException().isThrownBy(() -> request(key, 0, null, JSON.objectNode()));
    }

    @Test
    void candidateMinimaMustMatchCountAndFitBudgetAndTime() {
        var ids = List.of(SERVICE);
        var free = new CandidateSummary(ids, ZERO, 15, ONE, 240, 1, ZERO, 15);
        assertThat(free.minPrice()).isEqualByComparingTo(ZERO);
        assertThatIllegalArgumentException().isThrownBy(() -> summary(ids, -1, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> summary(ids, 0, ZERO, null));
        assertThatIllegalArgumentException().isThrownBy(() -> summary(ids, 0, null, 1));
        assertThatNullPointerException().isThrownBy(() -> summary(ids, 1, null, 1));
        assertThatNullPointerException().isThrownBy(() -> summary(ids, 1, ZERO, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new CandidateSummary(ids, ZERO, 15, ONE, 60, 1, ONE, 15));
        assertThatIllegalArgumentException().isThrownBy(() -> new CandidateSummary(ids, ONE, 15, ONE, 60, 1, ZERO, 16));
        assertThatIllegalArgumentException().isThrownBy(() -> new CandidateSummary(ids, ONE, 14, ONE, 60, 0, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new CandidateSummary(ids, ONE, 211, ONE, 60, 0, null, null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CandidateSummary(ids, new BigDecimal("1000000000.01"), 210, ONE, 60, 0, null, null));
    }

    @Test
    void serviceArraysRequireOneToSixDistinctIdsInOriginalOrder() {
        var ids = new ArrayList<>(Stream.generate(UUID::randomUUID).limit(6).toList());
        var row = summary(ids, 1, ZERO, 1);
        assertThat(row.serviceIds()).containsExactlyElementsOf(ids);
        ids.clear();
        assertThat(row.serviceIds()).hasSize(6);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> row.serviceIds().clear());
        assertThatIllegalArgumentException().isThrownBy(() -> summary(List.of(), 0, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> summary(List.of(SERVICE, SERVICE), 0, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> summary(Stream.generate(UUID::randomUUID).limit(7).toList(), 0, null, null));
        assertThatNullPointerException().isThrownBy(() -> summary(Arrays.asList(SERVICE, null), 0, null, null));
    }

    @Test
    void generatedOfferedAndLegacySelectionsStayDistinct() {
        assertThat(new Exposure(3, null, null, null).offeredRank()).isNull();
        assertThat(new Exposure(3, 1, NOW, null).selectedAt()).isNull();
        var legacy = new Exposure(1, 2, null, NOW);
        assertThat(legacy.displayedAt()).isNull();
        assertThat(legacy.selectedAt()).isEqualTo(NOW);
        assertThatIllegalArgumentException().isThrownBy(() -> new Exposure(1, null, NOW, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new Exposure(1, null, null, NOW));
        for (int invalid : new int[]{0, 4}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new Exposure(invalid, null, null, null));
            assertThatIllegalArgumentException().isThrownBy(() -> new Exposure(1, invalid, null, null));
        }
    }

    @Test
    void snapshotsAreCopiedOnInputAndOutputAndOmittedFromDiagnostics() {
        var snapshot = JSON.objectNode();
        snapshot.putObject("nested").put("sensitive", "private data");
        var row = request("private key", 0, new RequestHash(new byte[32]), snapshot);
        var scores = new Scores(ONE, ZERO, ONE, ZERO, BigDecimal.TEN, snapshot);
        ((ObjectNode) snapshot.get("nested")).removeAll();
        ((ObjectNode) row.engineSnapshot().get("nested")).removeAll();
        ((ObjectNode) scores.componentScores().get("nested")).removeAll();
        assertThat(row.engineSnapshot().at("/nested/sensitive").asText()).isEqualTo("private data");
        assertThat(scores.componentScores().at("/nested/sensitive").asText()).isEqualTo("private data");
        assertThat(row.toString()).doesNotContain("private", CUSTOMER.toString(), PET.toString(), REQUEST.toString());
        assertThat(scores.toString()).doesNotContain("private");
    }

    @Test
    void optionDefensivelyCopiesAllListsAndNestedItems() {
        var ids = new ArrayList<>(List.of(SERVICE));
        var items = JSON.arrayNode().add(JSON.objectNode().put("name", "private service"));
        var reasons = new ArrayList<>(List.of("private explanation"));
        var extras = new ArrayList<>(List.of("private extra"));
        var row = option(ids, items, reasons, extras, ZERO, 210, ZERO);
        ids.clear();
        items.removeAll();
        extras.clear();
        reasons.clear();
        ((ObjectNode) row.itemsSnapshot().get(0)).removeAll();
        ((ArrayNode) row.itemsSnapshot()).removeAll();
        assertThat(row.itemsSnapshot().at("/0/name").asText()).isEqualTo("private service");
        assertThat(row.serviceIds()).containsExactly(SERVICE);
        assertThat(row.reasons()).containsExactly("private explanation");
        assertThat(row.extraServices()).containsExactly("private extra");
        for (var list : List.of(row.serviceIds(), row.reasons(), row.extraServices())) {
            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(list::clear);
        }
        assertThat(row.toString()).doesNotContain("private", PLAN.toString(), OPTION.toString());
    }

    @Test
    void rejectsMalformedSnapshotsAndMutableEmbeddedPayloads() {
        var hash = new RequestHash(new byte[32]);
        assertThatIllegalArgumentException().isThrownBy(() -> request("r", 0, hash, JSON.arrayNode()));
        assertThatIllegalArgumentException().isThrownBy(() -> request("r", 0, hash, JSON.objectNode().put("blob", new byte[2])));
        assertThatIllegalArgumentException().isThrownBy(() -> request("r", 0, hash, JSON.objectNode().putPOJO("object", new ArrayList<>())));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scores(ZERO, ZERO, ZERO, ZERO, ZERO, JSON.nullNode()));
        for (var node : List.of(JSON.objectNode(), JSON.arrayNode(), JSON.arrayNode().addNull(),
                JSON.arrayNode().add(JSON.objectNode()).add(JSON.objectNode()))) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    option(List.of(SERVICE), node, List.of("text"), List.of(), ZERO, 60, ZERO));
        }
    }

    @Test
    void optionRequiresValidDurationReasonsAndExtras() {
        var ids = List.of(SERVICE);
        var items = JSON.arrayNode().add(JSON.objectNode());
        var reasons = List.of("text");
        var withNull = Arrays.asList("text", null);
        assertThat(option(ids, items, reasons, List.of(), ZERO, 1, ZERO).extraServices()).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> option(ids, items, List.of(), List.of(), ZERO, 1, ZERO));
        assertThatNullPointerException().isThrownBy(() -> option(ids, items, withNull, List.of(), ZERO, 1, ZERO));
        assertThatNullPointerException().isThrownBy(() -> option(ids, items, reasons, withNull, ZERO, 1, ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> option(ids, items, reasons, List.of(), ZERO, 211, ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> option(ids, items, reasons, List.of(), ZERO, 0, ZERO));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "10000000000000", "1.001"})
    void moneyMustFitNumeric15Scale2WithoutRounding(String invalid) {
        var ids = List.of(SERVICE);
        var items = JSON.arrayNode().add(JSON.objectNode());
        var value = new BigDecimal(invalid);
        assertThatIllegalArgumentException().isThrownBy(() -> option(ids, items, List.of("a"), List.of(), value, 60, ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> option(ids, items, List.of("a"), List.of(), ONE, 60, value));
    }

    @Test
    void onlyApiScoreIsLimitedToTwoDecimalPlaces() {
        var precise = new BigDecimal("0.123456789012345678901234567890123456");
        var json = JSON.objectNode();
        var scores = new Scores(precise, precise, precise, precise, new BigDecimal("99.990"), json);
        assertThat(scores.rawScore()).isEqualTo(precise);
        assertThat(scores.featurePrice()).isEqualTo(precise);
        assertThat(scores.score()).isEqualByComparingTo("99.99");
        for (var invalid : List.of(precise.negate(), ONE.add(precise))) {
            assertThatIllegalArgumentException().isThrownBy(() -> new Scores(invalid, ONE, ONE, ONE, ZERO, json));
            assertThatIllegalArgumentException().isThrownBy(() -> new Scores(ONE, invalid, ONE, ONE, ZERO, json));
            assertThatIllegalArgumentException().isThrownBy(() -> new Scores(ONE, ONE, invalid, ONE, ZERO, json));
            assertThatIllegalArgumentException().isThrownBy(() -> new Scores(ONE, ONE, ONE, invalid, ZERO, json));
        }
        for (var invalid : List.of("-0.01", "100.01", "10.123")) {
            assertThatIllegalArgumentException().isThrownBy(() -> new Scores(ONE, ONE, ONE, ONE, new BigDecimal(invalid), json));
        }
    }
}

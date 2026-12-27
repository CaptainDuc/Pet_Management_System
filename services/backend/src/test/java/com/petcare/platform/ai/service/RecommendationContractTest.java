package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.Ranking;
import com.petcare.platform.ai.dto.Recommendation.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.*;
import java.util.*;

import static com.petcare.platform.ai.domain.RecommendationTracking.ModelVersion.*;
import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;
import static org.assertj.core.api.Assertions.*;

class RecommendationContractTest {
    private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static final UUID A = new UUID(0, 1), B = new UUID(Long.MIN_VALUE, 2), EXTRA = new UUID(0, 5);
    private static final Ranking V1 = new Ranking(KNOWLEDGE_BASED_V1, COLD_START, null, Weights.defaults(), 0);
    private static final Ranking V2 = adaptive("0.525", "0.325", "0.15");
    private static LocalRecommendationEngine python;
    private static HttpClient http;

    @BeforeAll static void start() throws Exception {
        python = new LocalRecommendationEngine();
        http = HttpClient.newHttpClient();
    }

    @AfterAll static void stop() throws Exception {
        if (http != null) http.close();
        if (python != null) python.close();
    }

    private static Ranking adaptive(String price, String duration, String history) {
        return new Ranking(ADAPTIVE_V2, ADAPTIVE, null,
                new Weights(new BigDecimal(price), new BigDecimal(duration), new BigDecimal(history)), 1);
    }

    private CatalogItem service(UUID id, String name, String price, int minutes) {
        return new CatalogItem(id, name, new BigDecimal(price), minutes,
                id.equals(A) || id.equals(EXTRA) ? Set.of() : Set.of(A, EXTRA), Set.of());
    }

    private EngineRequest pair(Ranking ranking, String first, String second, int t1, int t2) {
        return request(ranking, List.of(service(B, "B", second, t2), service(A, "A", first, t1),
                service(EXTRA, "Extra", "12", 15)), Set.of());
    }

    private EngineRequest request(Ranking ranking, List<CatalogItem> services, Set<UUID> history) {
        return new EngineRequest(List.of(A), services, history, BigDecimal.valueOf(300000), 90,
                ranking.modelVersion().dbValue(), true, RecommendationRouting.weights(ranking));
    }

    private ObjectNode wire(EngineRequest request) throws Exception {
        var response = http.send(HttpRequest.newBuilder(URI.create(python.url + "/recommend"))
                .header("X-Internal-Key", python.key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(request))).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        return (ObjectNode) JSON.readTree(response.body());
    }

    private List<RecommendationTrackingService.Plan> verified(EngineRequest request, Ranking ranking) {
        var result = new RecommendationClient(python.url, python.key).recommend(request);
        return RecommendationValidator.validate(request, ranking.weights(), result);
    }

    @Test void v1UsesRoundedComponentsEvenWhenDiagnosticConversionDiffersByACent() {
        var rows = verified(pair(V1, "100000", "120000", 30, 31), V1);
        var scores = rows.getLast().scores();
        assertThat(scores.score()).isEqualByComparingTo("83.69");
        assertThat(scores.rawScore().multiply(BigDecimal.valueOf(60)).add(BigDecimal.valueOf(40))
                .setScale(2, RoundingMode.HALF_UP)).isEqualByComparingTo("83.68");
    }

    @Test void v2ComponentsAndScoreRoundSeparatelyAndRawIsClampedOnlyAtOne() {
        var tiny = adaptive("0.000075", "0.000075", "0.99985");
        var scores = verified(pair(tiny, "0", "10", 30, 31), tiny).getFirst().scores();
        assertThat(scores.featurePrice()).isEqualByComparingTo("1");
        assertThat(scores.score()).isEqualByComparingTo("40.01");
        assertThat(scores.componentScores().get("price").decimalValue()).isZero();
        assertThat(scores.componentScores().get("duration").decimalValue()).isZero();
        var boundary = adaptive("0.500000001", "0.5", "0");
        assertThat(verified(pair(boundary, "100000.01", "120000.02", 30, 31), boundary)
                .getFirst().scores().rawScore()).isEqualByComparingTo("1");
    }

    @Test void uuidOrderingUsesUnsignedTextAndOnlyBreaksRealTies() {
        var tie = pair(V2, "10", "10", 30, 30);
        assertThat(B.compareTo(A)).isNegative();
        assertThat(verified(tie, V2).getFirst().items().getFirst().id()).isEqualTo(A);
        var precise = adaptive("0", "0." + "9".repeat(33), "1e-33");
        var rows = verified(request(precise, tie.catalog(), Set.of(B)), precise);
        assertThat(rows.getFirst().items().getFirst().id()).isEqualTo(B);
        assertThat(rows.getFirst().scores().score()).isEqualByComparingTo(rows.getLast().scores().score());
        assertThat(rows.getFirst().scores().rawScore()).isGreaterThan(rows.getLast().scores().rawScore());
    }

    @Test void bothMinimaCanBeOutsideTopThree() {
        var c = new UUID(0, 3);
        var d = new UUID(0, 4);
        var e = new UUID(0, 6);
        var familiar = adaptive("0.2", "0.1", "0.7");
        var request = request(familiar, List.of(service(A, "A", "100000", 60), service(B, "B", "110000", 60),
                service(c, "C", "120000", 60), service(d, "D", "200000", 30), service(e, "E", "150000", 90),
                service(EXTRA, "Extra", "1", 15)), Set.of(B, c, e));
        assertThat(verified(request, familiar)).extracting(p -> p.items().getFirst().id()).containsExactly(B, c, e);
    }

    @Test void expandedCoverageSavingsAndHistoryUseActualComboId() {
        var basic = new UUID(0, 11);
        var step = new UUID(0, 12);
        var req = new EngineRequest(List.of(A, basic), List.of(service(A, "A", "120000.51", 60),
                new CatalogItem(basic, "Basic", BigDecimal.TEN, 45, Set.of(), Set.of()),
                new CatalogItem(step, "Step", BigDecimal.ONE, 15, Set.of(), Set.of(basic)),
                new CatalogItem(B, "B", new BigDecimal("100000.01"), 30, Set.of(A, step, EXTRA), Set.of(basic)),
                service(EXTRA, "Extra", "5000", 15)), Set.of(B), null, 90, "adaptive-v2", true,
                RecommendationRouting.weights(V2));
        var row = verified(req, V2).getFirst();
        assertThat(row.savings()).isEqualByComparingTo("20010.50");
        assertThat(row.extraServices()).containsExactly("Extra");
        assertThat(row.scores().featureHistory()).isEqualByComparingTo("1");
    }

    @Test @Timeout(15)
    void realReadTimeoutReturns503WithoutFallback() throws Exception {
        try (var silent = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            var client = new RecommendationClient("http://127.0.0.1:" + silent.getLocalPort(), python.key);
            assertThatThrownBy(() -> client.recommend(pair(V2, "100000", "140000", 60, 30)))
                    .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                        assertThat(ex.getStatusCode().value()).isEqualTo(503);
                        assertThat(ex.getMessage()).doesNotContain(python.key);
                    });
        }
    }

    enum Invalid {
        MODEL, WRONG_LIST, BOTH_LISTS, NO_DIAGNOSTICS, NO_FEATURES, RAW, FEATURE, NAN, DECIMAL_AS_NUMBER, SCORE,
        COMPONENT, MISSING_COMPONENT, PRICE, DURATION, SAVINGS, BASELINE, MINIMUM, COUNT, TOP_SIZE, DUPLICATE, COVERAGE,
        EXTRA, REASON, ORDER, TIME_LIMIT, BUDGET, SCORE_AS_STRING, MISSING_MINIMUM
    }

    @ParameterizedTest @EnumSource(Invalid.class)
    void rejectTamperingWithRealPythonResponse(Invalid invalid) throws Exception {
        var req = pair(V2, "100000", "140000", 60, 30);
        var wire = wire(req);
        var list = (ArrayNode) wire.get("options");
        var best = (ObjectNode) list.get(0);
        switch (invalid) {
            case MODEL -> wire.put("modelVersion", "knowledge-based-v1");
            case WRONG_LIST -> wire.set("recommendations", wire.remove("options"));
            case BOTH_LISTS -> wire.putNull("recommendations");
            case NO_DIAGNOSTICS -> wire.remove("diagnostics");
            case NO_FEATURES -> best.remove("features");
            case RAW -> best.put("rawScore", "0.7000000000000000000000000000000001");
            case FEATURE -> ((ObjectNode)best.get("features")).put("price", "0.7142857142857143");
            case NAN -> best.put("rawScore", "NaN");
            case DECIMAL_AS_NUMBER -> best.put("rawScore", new BigDecimal("0.7"));
            case SCORE -> best.put("score", new BigDecimal("82.000000000000000001"));
            case SCORE_AS_STRING -> best.put("score", "82.00");
            case MISSING_MINIMUM -> ((ObjectNode)wire.get("diagnostics")).remove("minDurationMinutes");
            case COMPONENT -> ((ObjectNode) best.get("scores")).put("duration", 20);
            case MISSING_COMPONENT -> ((ObjectNode) best.get("scores")).remove("history");
            case PRICE -> best.put("totalPrice", 139999);
            case DURATION -> best.put("durationMinutes", 31);
            case SAVINGS -> best.put("savings", 1);
            case BASELINE -> wire.put("baselinePrice", 140000);
            case MINIMUM -> ((ObjectNode) wire.get("diagnostics")).put("minDurationMinutes", 29);
            case COUNT -> wire.put("candidateCount", 5);
            case TOP_SIZE -> list.remove(1);
            case DUPLICATE -> list.set(1, best);
            case COVERAGE -> best.putArray("serviceIds").add(EXTRA.toString());
            case EXTRA -> best.putArray("extraServices").add("Spoof");
            case REASON -> best.putArray("reasons").add("Spoof");
            case ORDER -> list.add(list.remove(0));
            case TIME_LIMIT, BUDGET -> req = new EngineRequest(req.serviceIds(), req.catalog(), req.historyServiceIds(),
                    invalid == Invalid.BUDGET ? BigDecimal.valueOf(139999) : req.budget(),
                    invalid == Invalid.TIME_LIMIT ? 29 : req.maxDurationMinutes(), req.modelVersion(), true, req.weights());
        }
        rejected(req, V2, wire);
    }

    @ParameterizedTest @ValueSource(strings = {"adaptive-v2", "products-v1", "unknown"})
    void v1RejectsOtherVersions(String model) throws Exception {
        var req = pair(V1, "100000", "140000", 60, 30);
        var data = wire(req);
        rejected(req, V1, data.put("modelVersion", model));
    }

    private void rejected(EngineRequest request, Ranking ranking, ObjectNode wire) {
        assertThatThrownBy(() -> RecommendationValidator.validate(request, ranking.weights(),
                RecommendationClient.decode(request, JSON.writeValueAsBytes(wire))))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(503));
    }
}

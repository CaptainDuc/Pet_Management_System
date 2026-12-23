package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.dto.Recommendation.EngineRequest;
import com.petcare.platform.ai.repository.RecommendationPreferenceRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.integration.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

class DirectRecommendationIntegrationTest extends IntegrationTestBase {
    private static final String PATH = "/api/v1/ai/recommendations";
    private static LocalRecommendationEngine python;

    @DynamicPropertySource
    static void engine(DynamicPropertyRegistry registry) throws IOException {
        python = new LocalRecommendationEngine();
        registry.add("app.ai.recommendation-url", () -> python.url);
        registry.add("app.internal.api-key", () -> python.key);
        registry.add("app.ai.recommendation.adaptive-enabled", () -> true);
    }

    @AfterAll static void stopEngine() throws IOException {
        if (python != null) python.close();
    }

    @Autowired RecommendationTrackingRepository requests;
    @SpyBean RecommendationPreferenceRepository profiles;
    @Autowired PlatformTransactionManager manager;
    @Autowired Flyway flyway;
    @Autowired RecommendationTrackingService tracking;
    @Autowired RecommendationFeedbackService feedback;
    @SpyBean RecommendationProperties properties;
    @SpyBean RecommendationClient engine;
    private TestUser customer;
    private UUID pet, a, b, extra;

    @BeforeEach void setup() {
        customer = newUser("CUSTOMER");
        pet = createPet(customer.token());
        a = service("A", 100000, 60);
        b = service("B", 140000, 30);
        extra = service("Extra", 50000, 15);
        jdbc.update("INSERT INTO service_components VALUES (?, ?), (?, ?)", b, a, b, extra);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return call.callRealMethod();
        }).when(engine).recommend(any());
    }

    @AfterEach void removeSyntheticCatalog() {
        // IntegrationTestBase retains the service catalog across test classes in its shared container.
        if (b != null) jdbc.update("DELETE FROM service_components WHERE combo_service_id=?", b);
        if (a != null) jdbc.update("DELETE FROM services WHERE id IN (?, ?, ?)", a, b, extra);
    }

    private UUID service(String name, int price, int minutes) {
        return jdbc.queryForObject("INSERT INTO services(name,base_price,duration_minutes) VALUES (?,?,?) RETURNING id",
                UUID.class, name, price, minutes);
    }

    private Map<String, Object> request(String id) {
        var body = new HashMap<String, Object>();
        body.put("petId", pet);
        body.put("serviceIds", List.of(a));
        body.put("budget", 300000);
        body.put("maxDurationMinutes", 90);
        if (id != null) body.put("requestId", id);
        return body;
    }

    private JsonNode post(String path, String token, Object body, int status) {
        var response = send(POST, path, token, body);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(status);
        assertThat(response.getBody()).doesNotContain(python.key, "requestHash", "engineSnapshot", "profileRevision",
                "rawScore", "weights", "stackTrace", "java.lang.", "features");
        var envelope = json(response);
        assertThat(envelope.path("status").asInt()).isEqualTo(status);
        assertThat(envelope.path("success").asBoolean()).isEqualTo(status < 300);
        return envelope.path(status < 300 ? "data" : "message");
    }

    private JsonNode recommend(String id) {
        return post(PATH, customer.token(), request(id), 200);
    }

    private UUID id(JsonNode data) { return UUID.fromString(data.get("recommendationId").asText()); }
    private UUID option(JsonNode data, int index) {
        return UUID.fromString(data.path("recommendations").get(index).path("optionId").asText());
    }
    private String path(JsonNode data, String operation) { return PATH + "/" + id(data) + "/" + operation; }

    private JsonNode explanation(JsonNode data, String token, int status) {
        var response = send(GET, path(data, "explanation"), token, null);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(status);
        assertThat(response.getBody()).doesNotContain("engineSnapshot", "customerId", "petId", "serviceIds",
                "rawScore", "historyServiceIds", "requestKey", python.key);
        return json(response).path("data");
    }

    @Test void openApiDescribesServicePlansAndBothFeedbackOutcomes() {
        var doc = json(rest.getForEntity("/api-docs", String.class));
        var paths = doc.path("paths");
        var base = PATH + "/{recommendationId}";
        assertThat(paths.path(base + "/explanation").has("get")).isTrue();
        var schemas = doc.at("/components/schemas");
        var optionRef = schemas.at("/Explanation/properties/options/items/$ref").asText();
        assertThat(optionRef).startsWith("#/components/schemas/");
        var plan = doc.at(optionRef.substring(1)).path("properties");
        assertThat(plan.has("variantIds")).isFalse();
        for (var field : List.of("optionId", "rank", "components", "contributions"))
            assertThat(plan.has(field)).as(field).isTrue();
        var responses = paths.path(base + "/feedback").at("/post/responses");
        for (var status : List.of("200", "201"))
            assertThat(responses.path(status).at("/content/application~1json/schema/$ref").asText())
                    .isEqualTo("#/components/schemas/ApiResponseFeedbackResponse");
        assertThat(schemas.at("/FeedbackResponse/properties/learningSummary/$ref").asText())
                .isEqualTo("#/components/schemas/LearningSummary");
    }

    @Test void openApiSeparatesBookingChatFromDirectRecommendations() {
        var doc = json(rest.getForEntity("/api-docs", String.class));
        var chat = doc.path("paths").path("/api/v1/ai/booking-chat").path("post");
        var direct = doc.path("paths").path(PATH).path("post");
        var request = "/requestBody/content/application~1json/schema";
        var response = "/responses/200/content/application~1json/schema";
        assertThat(properties(doc, chat.at(request)).has("action")).isTrue();
        assertThat(properties(doc, direct.at(request)).has("priority")).isTrue();

        var result = properties(doc, properties(doc, chat.at(response)).path("data"));
        assertThat(properties(doc, result.at("/slots/items")).has("staffName")).isTrue();
        var choice = properties(doc, result.at("/choices/items"));
        assertThat(choice.has("optionId")).isTrue();
        var availability = properties(doc, choice.path("availability"));
        for (var field : List.of("date", "earliest", "staffName", "staffCount"))
            assertThat(availability.has(field)).as(field).isTrue();
        var recommendations = properties(doc, properties(doc, direct.at(response)).path("data"));
        assertThat(properties(doc, recommendations.at("/recommendations/items")).has("optionId")).isTrue();
    }

    private static JsonNode properties(JsonNode doc, JsonNode schema) {
        var ref = schema.path("$ref").asText();
        assertThat(ref).startsWith("#/components/schemas/");
        return doc.at(ref.substring(1)).path("properties");
    }

    @Test void onlyTheOfferedSnapshotIsExplained() {
        var first = recommend("explain");
        var before = requests.findOptions(customer.id(), id(first));
        var cold = explanation(first, customer.token(), 200);
        assertThat(cold.path("basis").asText()).contains("mặc định").doesNotContain("phản hồi");
        assertThat(cold.at("/options/1/components")).extracting(node -> node.asText()).containsExactlyInAnyOrder("A", "Extra");
        assertThat(cold.at("/options/1/budgetLeft").asInt()).isEqualTo(160000);
        assertThat(cold.at("/options/0/minutesLeft").asInt()).isEqualTo(30);
        assertThat(requests.findOptions(customer.id(), id(first))).isEqualTo(before);
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
        event(first, 1, "SELECTED", 200);
        submit(first, 1, 201, "SHORT_DURATION");
        var second = recommend("explain-again");
        var adaptive = explanation(second, customer.token(), 200);
        assertThat(adaptive.at("/comparisons/0/reason").asText()).contains("thời gian");
        event(second, 0, "SELECTED", 200);
        submit(second, 0, 201, "LOW_PRICE");
        jdbc.update("UPDATE services SET name='Changed', base_price=170000 WHERE id=?", b);
        assertThat(explanation(first, customer.token(), 200)).isEqualTo(cold);
        assertThat(explanation(second, customer.token(), 200)).isEqualTo(adaptive);
        verify(engine, times(2)).recommend(any());
        jdbc.update("UPDATE recommendation_options SET offered_rank=null WHERE id=?", option(first, 0));
        var partial = explanation(first, customer.token(), 200);
        assertThat(partial.path("options")).hasSize(1);
        assertThat(partial.path("comparisons")).isEmpty();
        assertThat(partial.toString()).doesNotContain(option(first, 0).toString(), option(second, 1).toString());
        jdbc.update("UPDATE recommendation_requests SET engine_snapshot='{}' WHERE id=?", id(first));
        var old = explanation(first, customer.token(), 200);
        assertThat(old.path("needs")).isEmpty();
        assertThat(old.at("/options/0/components")).isEmpty();
        assertThat(old.at("/options/0/name").asText()).isEqualTo("B");
    }

    @Test void concurrentSummariesBelongToTheActualTransactions() throws Exception {
        var first = recommend("first");
        var second = recommend("second");
        event(first, 0, "SELECTED", 200);
        event(second, 1, "SELECTED", 200);
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> { start.await(10, SECONDS); return submit(first, 0, 201, "LOW_PRICE"); });
            var two = pool.submit(() -> { start.await(10, SECONDS); return submit(second, 1, 201, "LOW_PRICE", "SHORT_DURATION"); });
            var results = List.of(one.get(20, SECONDS), two.get(20, SECONDS));
            assertThat(results).extracting(r -> r.path("feedbackCount").asInt()).containsExactlyInAnyOrder(1, 2);
            for (var result : results) {
                var stored = jdbc.queryForMap("SELECT * FROM recommendation_feedback WHERE recommendation_id=?", id(result));
                var summary = result.path("learningSummary");
                assertThat(summary.path("petName").asText()).isEqualTo("Mimi");
                assertThat(summary.path("currentRevision").asLong()).isEqualTo(stored.get("profile_revision"));
                for (var criterion : List.of("price", "duration", "history"))
                    for (var phase : List.of("before", "after"))
                        assertThat((BigDecimal) stored.get(phase + "_" + criterion))
                                .isEqualByComparingTo(summary.path(criterion).path(phase).asText());
            }
        }
        assertThat(submit(first, 0, 200, "LOW_PRICE").has("learningSummary")).isFalse();
    }

    @Test void oneFreeOptionWithoutBudgetAndAnUnexposedRequest() {
        jdbc.update("UPDATE services SET base_price=0 WHERE id=?", a);
        var body = request("free");
        body.remove("budget");
        body.remove("maxDurationMinutes");
        body.put("serviceIds", List.of(a, extra));
        var data = post(PATH, customer.token(), body, 200);
        var result = explanation(data, customer.token(), 200);
        assertThat(result.hasNonNull("budget")).isFalse();
        assertThat(result.at("/options/0").hasNonNull("budgetLeft")).isFalse();
        assertThat(result.path("maxDurationMinutes").asInt()).isEqualTo(210);
        body.put("serviceIds", List.of(a));
        body.put("requestId", "zero");
        body.put("budget", 0);
        var free = post(PATH, customer.token(), body, 200);
        var single = explanation(free, customer.token(), 200);
        assertThat(single.path("options")).hasSize(1);
        assertThat(single.at("/options/0/totalPrice").decimalValue()).isZero();
        assertThat(single.at("/options/0/contributions/price").decimalValue()).isEqualByComparingTo("35");
        assertThat(single.path("comparisons")).isEmpty();
        jdbc.update("UPDATE recommendation_options SET offered_rank=null WHERE recommendation_id=?", id(free));
        explanation(free, customer.token(), 404);
    }

    private JsonNode event(JsonNode data, int index, String type, int status) {
        return post(path(data, "events"), customer.token(),
                Map.of("eventType", type, "optionId", option(data, index)), status);
    }

    private JsonNode submit(JsonNode data, int index, int status, String... reasons) {
        return post(path(data, "feedback"), customer.token(),
                Map.of("optionId", option(data, index), "reasons", reasons), status);
    }

    private void verifyRank(JsonNode data, String mode, String version, UUID first, String firstScore, String nextScore) {
        assertThat(data.get("rankingMode").asText()).isEqualTo(mode);
        assertThat(data.get("modelVersion").asText()).isEqualTo(version);
        assertThat(data.get("priorityApplied").booleanValue()).isFalse();
        assertThat(data.get("candidateCount").asInt()).isEqualTo(2);
        assertThat(data.get("recommendations")).hasSize(2);
        assertThat(data.at("/recommendations/0/serviceIds/0").asText()).isEqualTo(first.toString());
        assertThat(data.at("/recommendations/1/serviceIds/0").asText()).isEqualTo((first.equals(a) ? b : a).toString());
        assertThat(data.at("/recommendations/0/score").decimalValue()).isEqualByComparingTo(firstScore);
        assertThat(data.at("/recommendations/1/score").decimalValue()).isEqualByComparingTo(nextScore);
    }

    @Test void preferenceLifecycleIsPrivateAndRejectsStaleUpdates() {
        String url = PATH + "/preferences/" + pet;
        var user = customer.token();
        var other = newUser("CUSTOMER").token();
        var pause = Map.of("action","PAUSE","version",0,"feedbackCount",1);
        assertThat(send(GET, url, null, null).getStatusCode().value()).isEqualTo(401);
        assertThat(send(GET, url, newUser("STAFF").token(), null).getStatusCode().value()).isEqualTo(403);
        assertThat(send(GET, url, other, null).getStatusCode().value()).isEqualTo(404);
        assertThat(send(POST, url, other, pause).getStatusCode().value()).isEqualTo(404);
        var cold = json(send(GET, url, user, null)).path("data");
        assertThat(cold.at("/weights/price").asDouble()).isEqualTo(58.33);
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
        var first = recommend("learn");
        event(first, 1, "SELECTED", 200);
        submit(first, 1, 201, "SHORT_DURATION");
        var pending = recommend("pending");
        event(pending, 0, "SELECTED", 200);
        var paused = json(send(POST, url, user, pause)).path("data");
        assertThat(paused.path("paused").asBoolean()).isTrue();
        assertThat(paused.at("/history/0/after/duration").asDouble()).isEqualTo(32.50);
        assertThat(send(POST, url, user, pause).getStatusCode().value()).isEqualTo(409);
        var pausedOffer = recommend("paused");
        assertThat(pausedOffer.path("rankingMode").asText()).isEqualTo("FEATURE_DISABLED");
        assertThat(event(pausedOffer, 0, "SELECTED", 200).path("feedbackEligible").asBoolean()).isFalse();
        submit(pending, 0, 422, "LOW_PRICE");
        var resume = Map.of("action","RESUME","version",1,"feedbackCount",1);
        assertThat(send(POST, url, user, resume).getStatusCode().value()).isEqualTo(200);
        var active = recommend("resumed");
        assertThat(active.path("rankingMode").asText()).isEqualTo("ADAPTIVE");
        submit(pending, 0, 422, "LOW_PRICE");
        var reset = Map.of("action","RESET","version",2,"feedbackCount",1);
        var defaults = json(send(POST, url, user, reset)).path("data");
        assertThat(defaults.path("weights")).isEqualTo(cold.path("weights"));
        assertThat(defaults.path("resetRevision").asLong()).isEqualTo(1);
        assertThat(defaults.path("history")).hasSize(1);
        assertThat(event(active, 0, "SELECTED", 200).path("feedbackEligible").asBoolean()).isFalse();
        submit(active, 0, 422, "LOW_PRICE");
        submit(first, 1, 200, "SHORT_DURATION");
        var fresh = recommend("after-reset");
        assertThat(fresh.path("rankingMode").asText()).isEqualTo("COLD_START");
        event(fresh, 0, "SELECTED", 200);
        var learned = submit(fresh, 0, 201, "LOW_PRICE");
        assertThat(learned.path("feedbackCount").asLong()).isEqualTo(2);
        assertThat(learned.at("/learningSummary/price/beforePercent").asDouble()).isEqualTo(58.33);
        var page = json(send(GET, url + "?before=2", user, null)).path("data");
        assertThat(page.path("history")).hasSize(1);
        assertThat(page.at("/history/0/revision").asLong()).isEqualTo(1);
        jdbc.update("update pets set is_active=false where id=?",pet);
        assertThat(send(GET, url, user, null).getStatusCode().value()).isEqualTo(404);
        assertThat(send(POST, url, user, pause).getStatusCode().value()).isEqualTo(404);
    }

    @Test void operationsCountRequestsOnceAndNeverExposeCustomerData() {
        var url = "/api/v1/ai/operations";
        var owner = newUser("OWNER").token();
        var admin = newUser("ADMIN").token();
        assertThat(send(GET, url, null, null).getStatusCode().value()).isEqualTo(401);
        for (var token : List.of(customer.token(), newUser("STAFF").token()))
            assertThat(send(GET, url, token, null).getStatusCode().value()).isEqualTo(403);
        assertThat(send(GET, url + "?days=90", owner, null).getStatusCode().value()).isEqualTo(400);
        assertThat(json(send(GET, url, owner, null)).at("/data/daily")).isEmpty();

        var first = recommend("one");
        event(first, 0, "DISPLAYED", 200);
        event(first, 1, "DISPLAYED", 200);
        event(first, 0, "SELECTED", 200);
        submit(first, 0, 201, "SHORT_DURATION");
        recommend("two");
        recommend("two");
        var budget = request("no-match");
        budget.put("budget", 1);
        post(PATH, customer.token(), budget, 200);
        for (var token : List.of(admin, owner)) {
            var response = send(GET, url + "?days=30", token, null);
            assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
            assertThat(response.getBody()).doesNotContain(customer.id().toString(), pet.toString(), "customerId",
                    "serviceIds", "engineSnapshot", "messageText", "requestKey", python.key);
            var result = json(response).path("data");
            assertThat(result.path("daily")).hasSize(1);
            var row = result.at("/daily/0");
            assertThat(row.path("requests").asInt()).isEqualTo(3);
            assertThat(row.path("offered").asInt()).isEqualTo(2);
            for (var field : List.of("selected", "firstSelected", "displayed", "feedback", "noCandidates"))
                assertThat(row.path(field).asInt()).as(field).isEqualTo(1);
            assertThat(row.path("adaptive").asInt()).isEqualTo(2);
            assertThat(result.at("/recommendationEngine/calls").asLong()).isGreaterThanOrEqualTo(3);
            assertThat(result.at("/backendHttp/calls").isNumber()).isTrue();
        }
        jdbc.update("update recommendation_requests set generated_at=now()-interval '10 days' where id=?", id(first));
        assertThat(json(send(GET, url, owner, null)).at("/data/daily/0/requests").asInt()).isEqualTo(2);
        assertThat(json(send(GET, url + "?days=30", owner, null)).at("/data/daily")).hasSize(2);
    }

    @Test void realFeedbackReversesRankAndRetriesDoNotLearnAgain() {
        assertThat(AopUtils.isAopProxy(tracking) && AopUtils.isAopProxy(feedback)).isTrue();
        assertThat(manager).isInstanceOf(JpaTransactionManager.class);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("49");
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
        var first = recommend("one");
        verifyRank(first, "COLD_START", "knowledge-based-v1", a, "82.50", "80");
        var offered = requests.findOffered(customer.id(), id(first));
        assertThat(offered).hasSize(2);
        for (int i = 0; i < 2; i++) {
            var o = offered.get(i);
            assertThat(o.optionId()).isEqualTo(option(first, i));
            assertThat(o.exposure().generatedRank()).isEqualTo(i + 1);
            assertThat(o.exposure().offeredRank()).isEqualTo(i + 1);
            assertThat(o.exposure().displayedAt()).isNull();
            assertThat(o.exposure().selectedAt()).isNull();
        }
        var displayed = event(first, 1, "DISPLAYED", 200);
        assertThat(displayed.get("duplicate").booleanValue()).isFalse();
        assertThat(displayed.has("feedbackEligible")).isFalse();
        var again = event(first, 1, "DISPLAYED", 200);
        assertThat(again.get("duplicate").booleanValue()).isTrue();
        assertThat(again.get("recordedAt")).isEqualTo(displayed.get("recordedAt"));
        var selected = event(first, 1, "SELECTED", 200);
        assertThat(selected.get("feedbackEligible").booleanValue()).isTrue();
        assertThat(Instant.parse(selected.get("feedbackDeadline").asText()))
                .isEqualTo(Instant.parse(selected.get("recordedAt").asText()).plusSeconds(86400));
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
        var before = requests.findById(customer.id(), id(first)).orElseThrow();
        var selectedOptions = requests.findOptions(customer.id(), id(first));
        var result = submit(first, 1, 201, "SHORT_DURATION");
        assertThat(result.get("preferenceUpdated").booleanValue()).isTrue();
        assertThat(result.get("duplicate").booleanValue()).isFalse();
        assertThat(result.get("feedbackCount").asLong()).isOne();
        var learned = profiles.findByCustomerAndPet(customer.id(), pet).orElseThrow();
        assertThat(learned.feedbackCount()).isOne();
        var w = learned.weights();
        assertThat(w).isEqualTo(new Weights(new BigDecimal("0.525"), new BigDecimal("0.325"), new BigDecimal("0.15")));
        var second = recommend("two");
        verifyRank(second, "ADAPTIVE", "adaptive-v2", b, "82", "81.25");
        var saved = requests.findById(customer.id(), id(second)).orElseThrow();
        assertThat(saved.ranking().profileRevision()).isOne();
        assertThat(saved.ranking().priority()).isNull();
        assertThat(saved.ranking().weights()).isEqualTo(w);
        var rows = requests.findOffered(customer.id(), id(second));
        assertThat(rows.getFirst().scores().rawScore()).isEqualByComparingTo("0.7");
        assertThat(rows.getLast().scores().rawScore()).isEqualByComparingTo("0.6875");
        System.out.printf("DIRECT PostgreSQL count=%d price=%s duration=%s history=%s V1 A=%s B=%s V2 B=%s A=%s raw=%s,%s%n",
                learned.feedbackCount(), w.wPrice(), w.wDuration(), w.wHistory(), offered.getFirst().scores().score(),
                offered.getLast().scores().score(), rows.getFirst().scores().score(), rows.getLast().scores().score(),
                rows.getFirst().scores().rawScore(), rows.getLast().scores().rawScore());

        var duplicate = submit(first, 1, 200, "SHORT_DURATION");
        assertThat(duplicate.get("duplicate").booleanValue()).isTrue();
        assertThat(duplicate.get("preferenceUpdated").booleanValue()).isFalse();
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).contains(learned);
        var retry = event(first, 1, "SELECTED", 200);
        assertThat(retry.get("duplicate").booleanValue()).isTrue();
        assertThat(retry.get("feedbackEligible").booleanValue()).isFalse();
        assertThat(retry.get("recordedAt")).isEqualTo(selected.get("recordedAt"));
        assertThat(recommend("one")).isEqualTo(first);
        verify(engine, times(2)).recommend(any());
        assertThat(requests.findOptions(customer.id(), id(first))).isEqualTo(selectedOptions);
        assertThat(requests.findById(customer.id(), id(first))).contains(before);
        var sibling = createPet(customer.token());
        var another = request("sibling");
        another.put("petId", sibling);
        verifyRank(post(PATH, customer.token(), another, 200), "COLD_START", "knowledge-based-v1", a, "82.50", "80");
        assertThat(profiles.findByCustomerAndPet(customer.id(), sibling)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_feedback", Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bookings", Long.class)).isZero();
        assertThat(jdbc.queryForList("SELECT * FROM booking_payment_receipts")).isEmpty();
        assertThat(jdbc.queryForList("SELECT * FROM booking_payment_refunds")).isEmpty();
    }

    @Test void prioritiesAreTemporaryAndDisabledFlagPreservesProfileAndFeedbackRetry() {
        var body = request("cold");
        body.put("priority", "SHORT_DURATION");
        var first = post(PATH, customer.token(), body, 200);
        assertThat(first.path("priorityApplied").asBoolean()).isTrue();
        assertThat(first.path("rankingMode").asText()).isEqualTo("EXPLICIT_PRIORITY");
        assertThat(first.at("/recommendations/0/serviceIds/0").asText()).isEqualTo(b.toString());
        assertThat(explanation(first, customer.token(), 200).path("basis").asText()).contains("Trong lần tìm này");
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
        verifyRank(recommend("no-priority"), "COLD_START", "knowledge-based-v1", a, "82.50", "80");
        assertThat(requests.findById(customer.id(), id(first)).orElseThrow().ranking().priority().name())
                .isEqualTo("SHORT_DURATION");
        event(first, 1, "SELECTED", 200);
        var learned = submit(first, 1, 201, "SHORT_DURATION", "LOW_PRICE", "SHORT_DURATION");
        assertThat(learned.get("reasons").toString()).isEqualTo("[\"LOW_PRICE\",\"SHORT_DURATION\"]");
        var profile = profiles.findByCustomerAndPet(customer.id(), pet);
        for (String priority : List.of("LOW_PRICE", "SHORT_DURATION", "FAMILIAR_SERVICE")) {
            var input = request(priority);
            input.put("priority", priority);
            var data = post(PATH, customer.token(), input, 200);
            boolean familiar = priority.equals("FAMILIAR_SERVICE");
            assertThat(explanation(data, customer.token(), 200).path("basis").asText())
                    .contains(familiar ? "phản hồi" : "Trong lần tìm này");
            assertThat(data.get("priorityApplied").booleanValue()).isEqualTo(!familiar);
            assertThat(data.get("rankingMode").asText()).isEqualTo(familiar ? "ADAPTIVE" : "EXPLICIT_PRIORITY");
            var ranking = requests.findById(customer.id(), id(data)).orElseThrow().ranking();
            assertThat(ranking.profileRevision()).isOne();
            assertThat(ranking.priority().name()).isEqualTo(priority);
            if (familiar) assertThat(ranking.weights()).isEqualTo(profile.orElseThrow().weights());
            else {
                assertThat(data.at("/recommendations/0/serviceIds/0").asText())
                        .isEqualTo((priority.equals("LOW_PRICE") ? a : b).toString());
                assertThat(ranking.weights()).isEqualTo(PreferenceCalculator.feedbackVector(List.of(ranking.priority())));
            }
        }
        doReturn(false).when(properties).adaptiveEnabled();
        var off = recommend("off");
        assertThat(explanation(off, customer.token(), 200).path("basis").asText()).doesNotContain("học", "phản hồi");
        verifyRank(off, "FEATURE_DISABLED", "knowledge-based-v1", a, "82.50", "80");
        assertThat(event(off, 0, "SELECTED", 200).get("feedbackEligible").booleanValue()).isFalse();
        assertThat(submit(off, 0, 409, "LOW_PRICE").asText()).isEqualTo("ADAPTIVE_DISABLED");
        assertThat(submit(first, 1, 200, "LOW_PRICE", "SHORT_DURATION").get("duplicate").booleanValue()).isTrue();
        assertThat(submit(first, 1, 409, "SHORT_DURATION").asText()).isEqualTo("FEEDBACK_CONFLICT");
        doReturn(true).when(properties).adaptiveEnabled();
        assertThat(submit(off, 0, 422, "LOW_PRICE").asText()).isEqualTo("FEEDBACK_NOT_ELIGIBLE");
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEqualTo(profile);
    }

    @Test void noCandidatesLegacyPrecisionAndRequestConflicts() {
        var old = recommend(null);
        assertThat(old.get("recommendationId")).isNotNull();
        assertThat(id(recommend(null))).isNotEqualTo(id(old));
        var shortBudget = request(null);
        shortBudget.put("budget", new BigDecimal("99999.9999999999999999999"));
        var legacy = post(PATH, customer.token(), shortBudget, 200);
        assertThat(legacy.get("candidateCount").asInt()).isZero();
        assertThat(legacy.has("recommendationId")).isFalse();
        shortBudget.put("requestId", "precise");
        post(PATH, customer.token(), shortBudget, 400);
        shortBudget.put("budget", new BigDecimal("99999.99000"));
        var empty = post(PATH, customer.token(), shortBudget, 200);
        assertThat(empty.get("recommendations")).isEmpty();
        explanation(empty, customer.token(), 404);
        assertThat(requests.findById(customer.id(), id(empty)).orElseThrow().candidates().minPrice()).isNull();
        assertThat(requests.findOptions(customer.id(), id(empty))).isEmpty();
        post(PATH, customer.token(), request("precise"), 409);
        post(PATH, customer.token(), request("x".repeat(81)), 400);
        post(PATH, customer.token(), request("  "), 400);
        var invalid = request("bad");
        for (Object priority : List.of("UNKNOWN", 0, "1")) {
            invalid.put("priority", priority);
            post(PATH, customer.token(), invalid, 400);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_requests", Integer.class)).isEqualTo(3);
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
    }

    @Test void scopeAndStrictInputAreEnforcedByAuthenticatedHttp() throws Exception {
        var stranger = newUser("CUSTOMER");
        var admin = newUser("ADMIN");
        var data = recommend("private");
        explanation(data, null, 401);
        explanation(data, admin.token(), 403);
        explanation(data, stranger.token(), 404);
        var id = option(data, 0);
        var interaction = Map.of("optionId", id, "eventType", "SELECTED");
        var rating = Map.of("optionId", id, "reasons", List.of("LOW_PRICE"));
        var events = path(data, "events");
        var ratings = path(data, "feedback");
        for (var entry : Map.<String, Object>of(PATH, request("new"), events, interaction, ratings, rating).entrySet()) {
            var unauthenticated = post(entry.getKey(), null, entry.getValue(), 401);
            var forbidden = post(entry.getKey(), admin.token(), entry.getValue(), 403);
            if (!entry.getKey().equals(PATH)) {
                assertThat(unauthenticated.asText()).isEqualTo("UNAUTHORIZED");
                assertThat(forbidden.asText()).isEqualTo("ACCESS_DENIED");
            }
            post(entry.getKey(), stranger.token(), entry.getValue(), 404);
        }
        for (String control : List.of("weights", "alpha", "beforeWeights", "afterWeights", "customerId", "petId",
                "score", "modelVersion", "profileRevision", "timestamp", "other")) {
            var bad = new HashMap<String, Object>(rating);
            bad.put(control, "spoof");
            assertThat(post(ratings, customer.token(), bad, 400).asText()).isEqualTo("INVALID_FEEDBACK");
            var event = new HashMap<String, Object>(interaction);
            event.put(control, "spoof");
            assertThat(post(events, customer.token(), event, 400).asText()).isEqualTo("INVALID_EVENT");
        }
        for (var reasons : List.of(List.of(), List.of("OTHER"), List.of(0), List.of("0"), "LOW_PRICE"))
            assertThat(post(ratings, customer.token(), Map.of("optionId", id, "reasons", reasons), 400).asText())
                    .isEqualTo("INVALID_FEEDBACK");
        for (Object type : List.of(0, "GENERATED", "OFFERED"))
            post(events, customer.token(), Map.of("optionId", id, "eventType", type), 400);
        post(events, customer.token(), """
                {"optionId":"%s","eventType":"DISPLAYED","eventType":"SELECTED"}
                """.formatted(id), 400);
        post(ratings, customer.token(), MAPPER.writeValueAsString(rating) + " {}", 400);
        var forged = request("forged");
        forged.put("customerId", stranger.id());
        post(PATH, customer.token(), forged, 400);
        assertThat(requests.findSelected(customer.id(), id(data))).isEmpty();
        var noKey = HttpRequest.newBuilder(URI.create(python.url + "/recommend")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        assertThat(HttpClient.newHttpClient().send(noKey, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);
        event(data, 0, "SELECTED", 200);
        post("/api/v1/ai/booking-chat", customer.token(), Map.of("requestId", "chat", "action", "FEEDBACK",
                "recommendationId", id(data), "optionId", id, "reasons", List.of("LOW_PRICE")), 400);
        var agent = HttpRequest.newBuilder(URI.create(rest.getRootUri() + ratings))
                .header("Content-Type", "application/json").header("X-Internal-Key", python.key)
                .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(rating))).build();
        assertThat(HttpClient.newHttpClient().send(agent, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_feedback", Integer.class)).isZero();
        jdbc.update("UPDATE pets SET is_active=false WHERE id=?", pet);
        explanation(data, customer.token(), 404);
        post(PATH, customer.token(), request("private"), 404);
        post(events, customer.token(), interaction, 404);
        post(ratings, customer.token(), rating, 404);
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
    }

    @Test void selectionAndFeedbackRespectOfferScopeSourceAndDeadline() {
        var one = recommend("one");
        var two = recommend("two");
        var other = option(two, 0);
        post(path(one, "events"), customer.token(), Map.of("optionId", other, "eventType", "DISPLAYED"), 404);
        post(path(one, "feedback"), customer.token(), Map.of("optionId", other, "reasons", List.of("LOW_PRICE")), 404);
        assertThat(submit(one, 0, 409, "LOW_PRICE").asText()).isEqualTo("OPTION_NOT_SELECTED");
        event(one, 1, "SELECTED", 200);
        event(one, 0, "SELECTED", 409);
        jdbc.update("UPDATE recommendation_options SET selected_at=now()-interval '24 hours' WHERE id=?", option(one, 1));
        assertThat(event(one, 1, "SELECTED", 200).get("feedbackEligible").booleanValue()).isFalse();
        assertThat(submit(one, 1, 410, "LOW_PRICE").asText()).isEqualTo("FEEDBACK_EXPIRED");
        jdbc.update("UPDATE recommendation_options SET offered_rank=null WHERE id=?", other);
        event(two, 0, "SELECTED", 422);
        event(two, 0, "DISPLAYED", 422);
        for (var source : List.of("CHAT_RULE", "CHAT_AGENT")) {
            jdbc.update("UPDATE recommendation_requests SET source=? WHERE id=?", source, id(two));
            event(two, 1, "SELECTED", 409);
        }
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
    }

    @Test void concurrentCallersReadTheSamePersistedOfferEvenWhenTheirInputsToPythonDiffer() throws Exception {
        var both = new CyclicBarrier(2);
        var sent = new CountDownLatch(1);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            sent.countDown();
            both.await(15, SECONDS);
            return call.callRealMethod();
        }).when(engine).recommend(any(EngineRequest.class));
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> recommend("race"));
            assertThat(sent.await(15, SECONDS)).isTrue();
            jdbc.update("UPDATE services SET name='New A', base_price=110000 WHERE id=?", a);
            var second = workers.submit(() -> recommend("race"));
            var data = first.get(20, SECONDS);
            assertThat(second.get(20, SECONDS)).isEqualTo(data);
            assertThat(requests.findOffered(customer.id(), id(data))).hasSize(2);
            jdbc.update("UPDATE services SET is_active=false WHERE id=?", a);
            assertThat(recommend("race")).isEqualTo(data);
            verify(engine, times(2)).recommend(any());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_requests", Integer.class)).isOne();
        }
    }

    @Test void deactivationWhileWaitingForPythonPreventsSaving() {
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            jdbc.update("UPDATE pets SET is_active=false WHERE id=?", pet);
            return call.callRealMethod();
        }).when(engine).recommend(any());
        post(PATH, customer.token(), request("deactivated"), 404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_requests", Long.class)).isZero();
    }

    @Test void feedbackDatabaseErrorDoesNotChangeTheSelectionOrProfile() {
        var data = recommend("feedback");
        event(data, 1, "SELECTED", 200);
        // Set up the spy behind the MANDATORY interceptor. The HTTP call still crosses the real proxy.
        RecommendationPreferenceRepository target = AopTestUtils.getUltimateTargetObject(profiles);
        doAnswer(call -> {
            call.callRealMethod();
            throw new org.springframework.dao.DataAccessResourceFailureException("offline");
        }).when(target).updateWeights(eq(customer.id()), eq(pet), eq(0L), any());
        assertThat(submit(data, 1, 503, "LOW_PRICE").asText()).isEqualTo("FEEDBACK_UNAVAILABLE");
        assertThat(requests.findSelected(customer.id(), id(data)).orElseThrow().optionId()).isEqualTo(option(data, 1));
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_feedback", Long.class)).isZero();
    }

    @Test void corruptResultOrDatabaseFailureNeverCreatesTracking() {
        var owner = newUser("OWNER").token();
        var url = "/api/v1/ai/operations";
        var before = json(send(GET, url, owner, null)).path("data");
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("unavailable"))
                .when(profiles).findByCustomerAndPet(customer.id(), pet);
        post(PATH, customer.token(), request("db"), 503);
        doCallRealMethod().when(profiles).findByCustomerAndPet(customer.id(), pet);
        doReturn(null).when(engine).recommend(any());
        post(PATH, customer.token(), request("missing"), 503);
        doThrow(RecommendationClient.unavailable()).when(engine).recommend(any());
        post(PATH, customer.token(), request("timeout"), 503);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_requests", Long.class)).isZero();
        var after = json(send(GET, url, owner, null)).path("data");
        assertThat(after.path("daily")).isEmpty();
        // The database failure happened before calling the engine.
        for (var field : List.of("/recommendationEngine/calls", "/recommendationEngine/errors"))
            assertThat(after.at(field).asLong() - before.at(field).asLong()).as(field).isEqualTo(2);
        assertThat(after.at("/backendHttp/errors").asLong() - before.at("/backendHttp/errors").asLong())
                .isGreaterThanOrEqualTo(3);
    }

    @Test void existingZeroRevisionAndUnrepresentableProfileAreDistinct() {
        jdbc.update("INSERT INTO recommendation_preferences(customer_id,pet_id) VALUES(?,?)", customer.id(), pet);
        verifyRank(recommend("start"), "COLD_START", "knowledge-based-v1", a, "82.50", "80");
        jdbc.update("""
                UPDATE recommendation_preferences SET feedback_count=1, w_price=1, w_duration=0, w_history=1e-1000
                WHERE customer_id=? AND pet_id=?
                """, customer.id(), pet);
        var invalid = recommend("invalid");
        assertThat(explanation(invalid, customer.token(), 200).path("basis").asText()).contains("mặc định");
        verifyRank(invalid, "INVALID_PROFILE", "knowledge-based-v1", a, "82.50", "80");
        assertThat(event(invalid, 1, "SELECTED", 200).path("feedbackEligible").asBoolean()).isFalse();
        assertThat(submit(invalid, 1, 422, "LOW_PRICE").asText()).isEqualTo("FEEDBACK_NOT_ELIGIBLE");
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet).orElseThrow().weights().wHistory())
                .isEqualByComparingTo("1E-1000");
    }
}

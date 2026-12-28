package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.repository.RecommendationPreferenceRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.integration.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpMethod.*;

class ChatRecommendationIntegrationTest extends IntegrationTestBase {
    private static final String CHAT = "/api/v1/ai/booking-chat";
    private static final String DIRECT = "/api/v1/ai/recommendations";
    private static final String RULE = "Gợi ý dưỡng mượt, 300k, 90 phút";
    private static final String AGENT = "So sánh dưỡng mượt, 300k, 90 phút";
    private static LocalRecommendationEngine engineServer, agentServer;

    @DynamicPropertySource
    static void localServers(DynamicPropertyRegistry registry) throws IOException {
        engineServer = new LocalRecommendationEngine();
        // Run /step, context filtering and tool parsing over HTTP. Replace only the paid provider.
        agentServer = new LocalRecommendationEngine("agent", """
                import main, json
                main.PROVIDERS = ('groq',)
                main.GROQ_KEY = 'local-fixture'
                def offline(*args, **kwargs):
                    raise AssertionError('No provider transport allowed')
                main.urlopen = offline
                def model(payload, **kwargs):
                    messages = payload['messages']
                    context = json.loads(messages[0]['content'].split('CONTEXT:\\n')[-1])
                    if messages[-1]['role'] == 'tool':
                        result = json.loads(messages[-1]['content'])
                        assert set(result) == {'recommendations', 'message'}
                        for row in result['recommendations']:
                            assert set(row) == {'serviceIds','totalPrice','durationMinutes','names','reasons'}
                            assert all(ref.startswith('s') for ref in row['serviceIds'])
                        return {'choices':[{'message':{'content':'Bạn xem các phương án bên dưới nhé.'}}]}
                    service = next(s[0] for s in context['catalog'] if s[1] == 'Dưỡng mượt')
                    args = {'serviceIds':[service], 'budget':300000, 'maxDurationMinutes':90}
                    call = {'id':'suggest','function':{'name':'recommend_services','arguments':json.dumps(args)}}
                    return {'choices':[{'message':{'tool_calls':[call]}}]}
                main.ask_model = model
                """, engineServer.key);
        registry.add("app.ai.agent-enabled", () -> true);
        registry.add("app.ai.agent-url", () -> agentServer.url);
        registry.add("app.ai.recommendation-url", () -> engineServer.url);
        registry.add("app.internal.api-key", () -> engineServer.key);
        registry.add("app.ai.recommendation.adaptive-enabled", () -> true);
    }

    @AfterAll static void stop() throws IOException {
        if (agentServer != null) agentServer.close();
        if (engineServer != null) engineServer.close();
    }

    @Autowired RecommendationTrackingRepository requests;
    @Autowired RecommendationPreferenceRepository profiles;
    @Autowired PlatformTransactionManager manager;
    @Autowired Flyway flyway;
    @SpyBean RecommendationTrackingService tracking;
    @SpyBean RecommendationProperties properties;
    @SpyBean AgentClient agent;
    @SpyBean RecommendationClient engine;

    private TestUser customer;
    private UUID pet, a, b, extra;

    @BeforeEach void setup() {
        customer = newUser("CUSTOMER");
        pet = createPet(customer.token());
        a = service("Dưỡng mượt", 100000, 60);
        b = service("Gói siêu tốc", 140000, 30);
        extra = service("Ủ mềm", 50000, 15);
        jdbc.update("INSERT INTO service_components VALUES (?, ?), (?, ?)", b, a, b, extra);
    }

    private UUID service(String name, int price, int minutes) {
        return jdbc.queryForObject("INSERT INTO services(name,base_price,duration_minutes) VALUES (?,?,?) RETURNING id",
                UUID.class, name, price, minutes);
    }

    @AfterEach void removeTestCatalog() {
        if (b != null) jdbc.update("DELETE FROM service_components WHERE combo_service_id=?", b);
        if (a != null) jdbc.update("DELETE FROM services WHERE id IN (?, ?, ?)", a, b, extra);
    }

    private ObjectNode body(JsonNode last, String action, String text) {
        var body = MAPPER.createObjectNode().put("action", action).put("requestId", UUID.randomUUID().toString());
        if (last != null) body.put("conversationId", last.get("conversationId").asText()).put("revision", last.get("revision").asLong());
        if (text != null) body.put("message", text);
        return body;
    }

    private ObjectNode plan(JsonNode last, int index) {
        return body(last, "PLAN", null).set("choiceId", last.path("choices").get(index).get("id"));
    }

    private JsonNode post(String path, Object body, int status) {
        var response = send(POST, path, customer.token(), body);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(status);
        assertThat(response.getBody()).doesNotContain(engineServer.key, "requestHash", "profileRevision", "weights",
                "engineSnapshot", "rawScore", "planComponents", "usedRequestIds", "java.lang.");
        return json(response).path("data");
    }

    private JsonNode turn(Object body) { return post(CHAT, body, 200); }
    private JsonNode message(String text) { return turn(body(null, "MESSAGE", text)); }
    private JsonNode start() { return turn(body(null, "START", null)); }
    private JsonNode get(JsonNode session) {
        var response = send(GET, CHAT + "/" + session.path("conversationId").asText(), customer.token(), null);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return json(response).path("data");
    }

    private UUID uuid(JsonNode object, String field) { return UUID.fromString(object.path(field).asText()); }
    private UUID conversation(JsonNode reply) { return uuid(reply, "conversationId"); }
    private JsonNode card(JsonNode offer, int i) { return offer.path("choices").get(i); }
    private UUID rec(JsonNode card) { return uuid(card, "recommendationId"); }
    private UUID option(JsonNode card) { return uuid(card, "optionId"); }
    private Request request(JsonNode offer) { return requests.findById(customer.id(), rec(card(offer, 0))).orElseThrow(); }
    private List<Option> rows(JsonNode offer) { return requests.findOffered(customer.id(), rec(card(offer, 0))); }
    private JsonNode feedback(JsonNode card, String reason, int status) {
        return post(DIRECT + "/" + rec(card) + "/feedback", Map.of("optionId", option(card), "reasons", List.of(reason)), status);
    }

    private void ranks(JsonNode reply, Source source, RankingMode mode, UUID first, String score1, String score2) {
        var request = request(reply);
        assertThat(request.source()).isEqualTo(source);
        assertThat(request.conversationId()).isEqualTo(conversation(reply));
        assertThat(request.ranking().rankingMode()).isEqualTo(mode);
        assertThat(request.ranking().priority()).isNull();
        assertThat(request.requestKey()).startsWith(source.name() + ":").hasSizeLessThanOrEqualTo(100);
        assertThat(request.requestHash().bytes()).hasSize(32);
        assertThat(request.candidates().budget()).isEqualByComparingTo("300000");
        assertThat(request.candidates().maxDurationMinutes()).isEqualTo(90);
        assertThat(reply.path("choices")).hasSize(2);
        var options = rows(reply);
        assertThat(options).hasSize(2);
        for (int i = 0; i < 2; i++) {
            var choice = card(reply, i);
            var row = options.get(i);
            assertThat(choice.get("action").asText()).isEqualTo("PLAN");
            assertThat(choice.get("rank").asInt()).isEqualTo(i + 1);
            assertThat(choice.path("feedbackEligible").asBoolean()).isFalse();
            assertThat(choice.path("modelVersion").asText()).isEqualTo(mode == RankingMode.ADAPTIVE
                    ? "adaptive-v2" : "knowledge-based-v1");
            assertThat(choice.has("personalizationReason")).isEqualTo(mode == RankingMode.ADAPTIVE);
            assertThat(row.recommendationId()).isEqualTo(rec(choice));
            assertThat(row.optionId()).isEqualTo(option(choice)).isNotEqualTo(row.planId());
            assertThat(row.planId()).isEqualTo(uuid(choice, "id"));
            assertThat(row.serviceIds()).containsExactly(i == 0 ? first : first.equals(a) ? b : a);
            assertThat(row.scores().score()).isEqualByComparingTo(i == 0 ? score1 : score2);
            assertThat(row.exposure()).isEqualTo(new Exposure(i + 1, i + 1, null, null));
        }
    }

    @Test void explicitExclusionPrecedesAgentAndRemovesTheContainingBundle() {
        // This normally reaches the Agent. The explicit constraint must be enforced first.
        var reply = message("So sánh dưỡng mượt, không sử dụng dịch vụ ủ mềm, 300k, 90 phút");
        assertThat(reply.path("choices")).hasSize(1);
        assertThat(request(reply).source()).isEqualTo(Source.CHAT_RULE);
        assertThat(rows(reply).get(0).serviceIds()).containsExactly(a);
        assertThat(rows(reply).get(0).exposure().selectedAt()).isNull();
        verifyNoInteractions(agent);
    }

    @Test void chatLearnsOnceAcrossRuleRealAgentAndDirectAndOnlyForOnePet() {
        assertThat(manager).isInstanceOf(JpaTransactionManager.class);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("53");
        var initial = body(null, "MESSAGE", RULE);
        var cold = turn(initial);
        ranks(cold, Source.CHAT_RULE, RankingMode.COLD_START, a, "82.50", "80");
        verifyNoInteractions(agent);
        var choice = card(cold, 1);
        var mobile = plan(cold, 1);
        var next = turn(mobile);
        assertThat(next.path("stage").asText()).isEqualTo("DATE");
        assertThat(next.path("answer").asText()).contains("ngày");
        var selected = rows(cold).get(1).exposure();
        assertThat(selected.selectedAt()).isNotNull();
        assertThat(selected.displayedAt()).isNull();
        var prompt = next.path("feedbackPrompt");
        assertThat(prompt.get("feedbackEligible").asBoolean()).isTrue();
        assertThat(rec(prompt)).isEqualTo(rec(choice));
        assertThat(option(prompt)).isEqualTo(option(choice));
        assertThat(Instant.parse(prompt.path("feedbackDeadline").asText())).isEqualTo(selected.selectedAt().plusSeconds(86400));
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
        assertThat(turn(mobile)).isEqualTo(next);
        assertThat(start().path("pendingFeedback").get(0)).isEqualTo(prompt);
        assertThat(feedback(choice, "SHORT_DURATION", 201).path("feedbackCount").asLong()).isOne();
        var learned = profiles.findByCustomerAndPet(customer.id(), pet).orElseThrow();
        assertThat(learned.feedbackCount()).isOne();
        assertThat(learned.weights().wPrice()).isEqualByComparingTo("0.525");
        assertThat(learned.weights().wDuration()).isEqualByComparingTo("0.325");
        assertThat(learned.weights().wHistory()).isEqualByComparingTo("0.15");
        assertThat(feedback(choice, "SHORT_DURATION", 200).path("duplicate").asBoolean()).isTrue();
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).contains(learned);
        assertThat(turn(mobile).has("feedbackPrompt")).isFalse();
        assertThat(get(next).has("feedbackPrompt")).isFalse();
        assertThat(start().has("pendingFeedback")).isFalse();
        assertThat(rows(cold).get(1).exposure()).isEqualTo(selected);
        var adaptive = message(RULE);
        ranks(adaptive, Source.CHAT_RULE, RankingMode.ADAPTIVE, b, "82", "81.25");
        assertThat(request(adaptive).ranking().weights()).isEqualTo(learned.weights());
        var agentTurn = body(null, "MESSAGE", AGENT);
        var suggested = turn(agentTurn);
        ranks(suggested, Source.CHAT_AGENT, RankingMode.ADAPTIVE, b, "82", "81.25");
        assertThat(request(suggested).ranking().profileRevision()).isOne();
        assertThat(turn(agentTurn)).isEqualTo(suggested);
        verify(agent, times(2)).step(anyList(), anyMap(), anyLong());
        verify(engine, times(3)).recommend(any());

        var direct = post(DIRECT, Map.of("petId", pet, "serviceIds", List.of(a), "budget", 300000,
                "maxDurationMinutes", 90, "requestId", initial.get("requestId").asText()), 200);
        assertThat(direct.at("/recommendations/0/serviceIds/0").asText()).isEqualTo(b.toString());
        assertThat(direct.at("/recommendations/0/score").decimalValue()).isEqualByComparingTo("82");
        var directId = rec(direct);
        var optionId = option(direct.at("/recommendations/1"));
        post(DIRECT + "/" + directId + "/events", Map.of("eventType", "SELECTED", "optionId", optionId), 200);
        assertThat(start().has("pendingFeedback")).isFalse();
        post(DIRECT + "/" + directId + "/feedback", Map.of("optionId", optionId, "reasons", List.of("LOW_PRICE")), 201);
        var afterDirect = message(RULE);
        assertThat(request(afterDirect).ranking().profileRevision()).isEqualTo(2);
        assertThat(rows(afterDirect).getFirst().serviceIds()).containsExactly(a);
        var sibling = idOf(send(POST, "/api/v1/pets", customer.token(),
                Map.of("name", "Bông", "species", "Cat", "gender", "FEMALE")));
        var other = message(RULE + " cho Bông");
        ranks(other, Source.CHAT_RULE, RankingMode.COLD_START, a, "82.50", "80.00");
        assertThat(request(other).petId()).isEqualTo(sibling);
        for (String table : List.of("bookings", "booking_payment_receipts", "booking_payment_refunds"))
            assertThat(jdbc.queryForList("SELECT * FROM " + table)).isEmpty();
    }

    private void assertNoLearning() {
        assertThat(jdbc.queryForList("SELECT * FROM recommendation_feedback")).isEmpty();
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet)).isEmpty();
    }

    private void profile() {
        jdbc.update("""
                INSERT INTO recommendation_preferences(customer_id,pet_id,w_price,w_duration,w_history,feedback_count)
                VALUES(?,?,0.525,0.325,0.15,1)
                """, customer.id(), pet);
    }

    @Test void rulePriorityIsEphemeralAndHistoryMustBeCompleted() {
        profile();
        var old = message(RULE);
        var cheap = turn(body(old, "MESSAGE", "Ưu tiên giá rẻ"));
        assertThat(request(cheap).source()).isEqualTo(Source.CHAT_RULE);
        assertThat(request(cheap).ranking().rankingMode()).isEqualTo(RankingMode.EXPLICIT_PRIORITY);
        assertThat(rows(cheap).getFirst().serviceIds()).containsExactly(a);
        assertThat(card(cheap, 0).path("personalizationReason").asText()).contains("tiết kiệm");
        assertThat(card(cheap, 1).has("personalizationReason")).isFalse();
        var quick = turn(body(cheap, "MESSAGE", "Không cần rẻ nhất, tôi muốn nhanh."));
        assertThat(request(quick).ranking().rankingMode()).isEqualTo(RankingMode.EXPLICIT_PRIORITY);
        assertThat(rows(quick).getFirst().serviceIds()).containsExactly(b);
        assertThat(card(quick, 0).path("personalizationReason").asText()).contains("làm nhanh");
        var familiar = turn(body(quick, "MESSAGE", "Ưu tiên dịch vụ đã từng sử dụng"));
        assertThat(request(familiar).ranking().rankingMode()).isEqualTo(RankingMode.ADAPTIVE);
        assertThat(familiar.path("answer").asText()).contains("chưa có lịch sử");
        assertThat(familiar.path("choices").toString()).doesNotContain("từng sử dụng");
        var again = turn(body(familiar, "MESSAGE", "Gợi ý lại"));
        assertThat(request(again).ranking().priority()).isNull();
        verifyNoInteractions(agent);
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet).orElseThrow().feedbackCount()).isOne();
        assertThat(jdbc.queryForList("SELECT * FROM recommendation_feedback")).isEmpty();
    }

    @Test void onlyCompletedHistoryCanContributeToFamiliarServiceReason() {
        profile();
        var booking = UUID.randomUUID();
        jdbc.update("INSERT INTO bookings(id,customer_id,pet_id) VALUES(?,?,?)", booking, customer.id(), pet);
        try {
            jdbc.update("""
                    INSERT INTO booking_items(booking_id,service_id,status,unit_price,completed_at)
                    VALUES(?,?,'COMPLETED',0,now()), (?,?,'IN_PROGRESS',0,null)
                    """, booking, a, booking, b);
            var offer = turn(body(message(RULE), "MESSAGE", "Ưu tiên dịch vụ đã từng sử dụng"));
            assertThat(request(offer).ranking().rankingMode()).isEqualTo(RankingMode.EXPLICIT_PRIORITY);
            assertThat(rows(offer).getFirst().serviceIds()).containsExactly(a);
            assertThat(card(offer, 0).path("personalizationReason").asText()).contains("từng sử dụng");
            assertThat(card(offer, 1).has("personalizationReason")).isFalse();
        } finally {
            jdbc.update("DELETE FROM booking_items WHERE booking_id=?", booking);
            jdbc.update("DELETE FROM bookings WHERE id=?", booking);
        }
    }

    @Test void noCandidatesFlagOffAndInvalidProfileRetainV1WithoutLearning() {
        var empty = message("Gợi ý dưỡng mượt, 20k, 90 phút");
        assertThat(empty.path("choices")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT candidate_count FROM recommendation_requests WHERE conversation_id=?",
                Integer.class, conversation(empty))).isZero();
        assertThat(jdbc.queryForList("SELECT * FROM recommendation_options")).isEmpty();
        assertNoLearning();
        profile();
        doReturn(false).when(properties).adaptiveEnabled();
        var disabled = message(RULE);
        ranks(disabled, Source.CHAT_RULE, RankingMode.FEATURE_DISABLED, a, "82.50", "80");
        assertThat(turn(plan(disabled, 0)).has("feedbackPrompt")).isFalse();
        feedback(card(disabled, 0), "LOW_PRICE", 409);
        doReturn(true).when(properties).adaptiveEnabled();
        jdbc.update("UPDATE recommendation_preferences SET w_price=1, w_duration=0, w_history=1e-1000 WHERE pet_id=?", pet);
        var bad = message(RULE);
        ranks(bad, Source.CHAT_RULE, RankingMode.INVALID_PROFILE, a, "82.50", "80");
        assertThat(turn(plan(bad, 1)).has("feedbackPrompt")).isFalse();
        assertThat(start().has("pendingFeedback")).isFalse();
    }

    @Test void mixedWithAndWithoutProductsAlwaysUsesV1AndOnlyFinalCardsAreOffered() {
        profile();
        var mixed = message("Gợi ý dưỡng mượt và mua thức ăn, 300k, 90 phút");
        assertThat(request(mixed).ranking().rankingMode()).isEqualTo(RankingMode.MIXED_V1);
        assertThat(card(mixed, 0).path("variantIds")).isNotEmpty();
        assertThat(card(mixed, 0).path("modelVersion").asText()).isEqualTo("knowledge-based-v1");
        assertThat(turn(plan(mixed, 0)).has("feedbackPrompt")).isFalse();
        feedback(card(mixed, 0), "LOW_PRICE", 422);
        var noProduct = message("Gợi ý dưỡng mượt và mua thức ăn, 100k, 90 phút");
        assertThat(request(noProduct).ranking().rankingMode()).isEqualTo(RankingMode.MIXED_V1);
        assertThat(card(noProduct, 0).path("variantIds")).isEmpty();
        assertThat(turn(plan(noProduct, 0)).has("feedbackPrompt")).isFalse();
        assertThat(start().has("pendingFeedback")).isFalse();
        var products = message("Gợi ý thức ăn, 300k");
        assertThat(card(products, 0).path("action").asText()).isEqualTo("PRODUCT");
        assertThat(card(products, 0).has("recommendationId")).isFalse();
        assertThat(jdbc.queryForList("SELECT * FROM recommendation_requests")).hasSize(2);
        assertThat(jdbc.queryForList("SELECT * FROM product_orders")).isEmpty();
    }

    @Test void mixedCardsWithInsufficientRemainingProductBudgetAreGeneratedButNotOffered() {
        profile();
        var reply = message("Gợi ý dưỡng mượt và mua pate, 150k, 90 phút");
        assertThat(request(reply).ranking().rankingMode()).isEqualTo(RankingMode.MIXED_V1);
        assertThat(reply.path("choices")).hasSize(1);
        assertThat(card(reply, 0).path("variantIds")).isNotEmpty();
        var options = requests.findOptions(customer.id(), request(reply).recommendationId());
        assertThat(options).hasSize(2);
        assertThat(options.get(0).exposure().offeredRank()).isOne();
        assertThat(options.get(1).exposure().offeredRank()).isNull();
        post(DIRECT + "/" + request(reply).recommendationId() + "/events",
                Map.of("eventType", "DISPLAYED", "optionId", options.get(1).optionId()), 422);
    }

    @Test void lateAgentRoundHoldsNoPetOrPreferenceLockAndNoSpeculativeTracking() {
        profile();
        doReturn(tools(List.of(args(a)))).doAnswer(call -> {
            assertThat(jdbc.queryForList("SELECT id FROM recommendation_requests")).isEmpty();
            try (var pool = Executors.newSingleThreadExecutor()) {
                pool.submit(() -> {
                    assertThat(jdbc.queryForObject("SELECT id FROM pets WHERE id=? FOR UPDATE NOWAIT", UUID.class, pet)).isEqualTo(pet);
                    assertThat(jdbc.queryForObject("SELECT pet_id FROM recommendation_preferences WHERE pet_id=? FOR UPDATE NOWAIT",
                            UUID.class, pet)).isEqualTo(pet);
                    jdbc.update("UPDATE pets SET is_active=false WHERE id=?", pet);
                }).get(5, TimeUnit.SECONDS);
            }
            return answer();
        }).when(agent).step(anyList(), anyMap(), anyLong());
        post(CHAT, body(null, "MESSAGE", AGENT), 409);
        assertThat(jdbc.queryForList("SELECT * FROM booking_chat_sessions")).isEmpty();
        assertThat(jdbc.queryForList("SELECT * FROM recommendation_requests")).isEmpty();
    }

    private List<JsonNode> concurrent(Object body) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var ready = new CyclicBarrier(2);
            Callable<JsonNode> task = () -> { ready.await(5, TimeUnit.SECONDS); return turn(body); };
            var one = pool.submit(task);
            var two = pool.submit(task);
            return List.of(one.get(30, TimeUnit.SECONDS), two.get(30, TimeUnit.SECONDS));
        }
    }

    @Test void simultaneousOpenAndPlanReplayWithoutDoubleGenerationOrExtendedSelection() throws Exception {
        var open = body(null, "MESSAGE", RULE).put("requestId", "m".repeat(80));
        var replies = concurrent(open);
        var offer = replies.getFirst();
        assertThat(replies.getLast()).isEqualTo(offer);
        assertThat(turn(open)).isEqualTo(offer);
        post(CHAT, open.deepCopy().put("message", AGENT), 409);
        assertThat(jdbc.queryForList("SELECT * FROM booking_chat_sessions")).hasSize(1);
        assertThat(jdbc.queryForList("SELECT * FROM recommendation_requests")).hasSize(1);
        var request = plan(offer, 1);
        var pair = concurrent(request);
        assertThat(pair.getLast()).isEqualTo(pair.getFirst());
        assertThat(pair.getFirst().get("revision").asInt()).isEqualTo(2);
        assertThat(turn(request)).isEqualTo(pair.getFirst());
        post(CHAT, open, 409);
        post(CHAT, plan(offer, 0), 409);
        post(CHAT, plan(offer, 0).put("revision", 2), 409);
        post(CHAT, request.deepCopy().put("choiceId", card(offer, 0).get("id").asText()), 409);
        assertThat(get(offer)).isEqualTo(pair.getFirst());
        assertThat(rows(offer).get(0).exposure().selectedAt()).isNull();
        assertThat(rows(offer).get(1).exposure().selectedAt()).isNotNull();
        verify(engine, times(1)).recommend(any());
        verifyNoInteractions(agent);
        assertNoLearning();
    }

    @Test void startAndNonInitialRetryCheckContentAndRevisionBeforeRunningTools() {
        var initial = body(null, "START", null);
        var opened = turn(initial);
        assertThat(turn(initial)).isEqualTo(opened);
        post(CHAT, initial.deepCopy().put("action", "MESSAGE").put("message", RULE), 409);
        var question = body(opened, "MESSAGE", AGENT);
        var answer = turn(question);
        assertThat(turn(question)).isEqualTo(answer);
        post(CHAT, question.deepCopy().put("message", RULE), 409);
        post(CHAT, initial, 409);
        var next = turn(plan(answer, 0));
        post(CHAT, question, 409);
        post(CHAT, body(next, "MESSAGE", RULE).put("requestId", question.get("requestId").asText()), 409);
        assertThat(get(opened)).isEqualTo(next);
        verify(agent, times(2)).step(anyList(), anyMap(), anyLong());
        verify(engine).recommend(any());
    }

    @Test void planChecksServerIdsOwnershipCatalogAndOnlyTheCurrentConversation() {
        var offer = message(RULE);
        var card = card(offer, 0);
        var request = plan(offer, 0).put("recommendationId", rec(card).toString()).put("optionId", option(card).toString());
        post(CHAT, request.deepCopy().put("choiceId", UUID.randomUUID().toString()), 409);
        post(CHAT, request.deepCopy().put("revision", 0), 409);
        post(CHAT, request.deepCopy().put("optionId", option(card(offer, 1)).toString()), 409);
        post(CHAT, request.deepCopy().put("recommendationId", UUID.randomUUID().toString()), 409);
        post(CHAT, request.deepCopy().put("conversationId", UUID.randomUUID().toString()), 404);
        var stranger = newUser("CUSTOMER");
        assertThat(send(POST, CHAT, stranger.token(), request).getStatusCode().value()).isEqualTo(404);
        var other = message(RULE);
        assertThat(uuid(card(other, 0), "id")).isEqualTo(uuid(card, "id"));
        post(CHAT, request.deepCopy().put("conversationId", conversation(other).toString()), 409);
        post(DIRECT + "/" + rec(card) + "/events", Map.of("eventType", "SELECTED", "optionId", option(card)), 409);
        jdbc.update("UPDATE services SET base_price=110000 WHERE id=?", a);
        post(CHAT, request, 409);
        jdbc.update("UPDATE services SET base_price=100000,is_active=false WHERE id=?", a);
        post(CHAT, request, 409);
        jdbc.update("UPDATE services SET is_active=true WHERE id=?", a);
        jdbc.update("UPDATE pets SET is_active=false WHERE id=?", pet);
        post(CHAT, request, 409);
        jdbc.update("UPDATE pets SET is_active=true WHERE id=?", pet);
        assertThat(get(offer)).isEqualTo(offer);
        assertThat(requests.findSelected(customer.id(), rec(card))).isEmpty();
        var selected = turn(request);
        assertThat(selected.has("feedbackPrompt")).isTrue();
        assertThat(requests.findSelected(customer.id(), rec(card)).orElseThrow().optionId()).isEqualTo(option(card));
        assertNoLearning();
    }

    @Test void legacySessionWithNoMetadataContinuesButPartialMetadataFailsClosed() throws Exception {
        var offer = message(RULE);
        var plan = plan(offer, 1);
        var session = conversation(offer);
        var last = (ObjectNode) offer.deepCopy();
        ((ObjectNode) card(last, 1)).remove("optionId");
        jdbc.update("UPDATE booking_chat_sessions SET last_response=? WHERE id=?", last.toString(), session);
        post(CHAT, plan, 409);
        var state = (ObjectNode) MAPPER.readTree(jdbc.queryForObject(
                "SELECT state FROM booking_chat_sessions WHERE id=?", String.class, session));
        state.remove(List.of("planComponents", "offeredOptions", "usedRequestIds"));
        var rec = (ObjectNode) state.path("recommendations");
        rec.remove(List.of("recommendationId", "rankingMode", "priorityApplied", "generatedAt"));
        rec.path("recommendations").forEach(item -> ((ObjectNode) item).remove("optionId"));
        last.path("choices").forEach(c -> ((ObjectNode) c).remove(List.of("recommendationId", "optionId", "modelVersion",
                "rank", "feedbackEligible", "personalizationReason")));
        // A genuine pre-tracking session has no associated request rows.
        UUID legacy = UUID.randomUUID();
        last.put("conversationId", legacy.toString());
        plan.put("conversationId", legacy.toString());
        jdbc.update("""
                INSERT INTO booking_chat_sessions(id,customer_id,revision,state,last_response,expires_at)
                VALUES(?,?,1,?,?,now()+interval '1 day')
                """, legacy, customer.id(), state.toString(), last.toString());
        assertThat(get(last).path("choices")).hasSize(2);
        var reply = turn(plan);
        assertThat(reply.path("stage").asText()).isEqualTo("DATE");
        assertThat(reply.has("feedbackPrompt")).isFalse();
        assertThat(jdbc.queryForList("SELECT * FROM recommendation_requests WHERE conversation_id=?", legacy)).isEmpty();
        assertThat(requests.findSelected(customer.id(), request(offer).recommendationId())).isEmpty();
        assertNoLearning();
    }

    @Test void rollbackAfterActualSelectionRestoresChatAndOptions() {
        var offer = message(RULE);
        var target = (RecommendationTrackingService) AopTestUtils.getUltimateTargetObject(tracking);
        doAnswer(call -> {
            var interaction = (RecommendationTrackingService.Interaction) call.callRealMethod();
            assertThat(interaction.recordedAt()).isNotNull();
            throw ChatPlan.changed();
        }).when(target).recordChatSelection(any());
        var request = plan(offer, 0);
        post(CHAT, request, 409);
        assertThat(get(offer)).isEqualTo(offer);
        assertThat(rows(offer)).allMatch(o -> o.exposure().selectedAt() == null);
        doCallRealMethod().when(target).recordChatSelection(any());
        assertThat(turn(request).has("feedbackPrompt")).isTrue();
        assertNoLearning();
    }

    @Test void pendingRequiresActiveOwnerOpenWindowAndCurrentFlagOnReplayAndRestore() {
        var offer = message(RULE);
        var request = plan(offer, 0);
        var selected = turn(request);
        var opening = body(null, "START", null);
        var restore = turn(opening);
        assertThat(restore.path("pendingFeedback").get(0)).isEqualTo(selected.get("feedbackPrompt"));
        var other = newUser("CUSTOMER");
        var foreign = send(POST, CHAT, other.token(), opening);
        assertThat(json(foreign).path("data").has("pendingFeedback")).isFalse();
        assertThat(send(GET, CHAT + "/" + conversation(selected), other.token(), null).getStatusCode().value()).isEqualTo(404);
        doReturn(false).when(properties).adaptiveEnabled();
        assertThat(turn(request).has("feedbackPrompt")).isFalse();
        assertThat(turn(opening).has("pendingFeedback")).isFalse();
        doReturn(true).when(properties).adaptiveEnabled();
        jdbc.update("UPDATE pets SET is_active=false WHERE id=?", pet);
        assertThat(get(selected).has("feedbackPrompt")).isFalse();
        assertThat(start().has("pendingFeedback")).isFalse();
        jdbc.update("UPDATE pets SET is_active=true WHERE id=?", pet);
        assertThat(turn(request)).isEqualTo(selected);
        jdbc.update("UPDATE recommendation_options SET selected_at=now()-interval '24 hours' WHERE id=?", option(card(offer, 0)));
        assertThat(turn(request).has("feedbackPrompt")).isFalse();
        assertThat(get(restore).has("pendingFeedback")).isFalse();
        assertThat(turn(opening).has("pendingFeedback")).isFalse();
        feedback(card(offer, 0), "LOW_PRICE", 410);
        assertNoLearning();
    }

    @Test void feedbackIsOptionalAndRestoreReturnsAtMostFivePendingChoices() {
        for (int i = 0; i < 6; i++) {
            var selected = turn(plan(message(RULE), 1));
            var continued = turn(body(selected, "EDIT_SERVICES", null));
            assertThat(continued.path("stage").asText()).isEqualTo("SERVICE");
            assertThat(continued.has("feedbackPrompt")).isFalse();
            assertThat(get(continued).path("pendingFeedback")).hasSize(Math.min(5, i + 1));
        }
        assertThat(start().path("pendingFeedback")).hasSize(5);
        assertNoLearning();
    }

    private JsonNode tools(List<Map<String, Object>> arguments) {
        var reply = MAPPER.createObjectNode().put("role", "assistant");
        var calls = reply.putArray("tool_calls");
        arguments.forEach(args -> calls.addObject().put("id", UUID.randomUUID().toString()).put("type", "function")
                .putObject("function").put("name", "recommend_services").put("arguments", MAPPER.valueToTree(args).toString()));
        return reply;
    }

    private JsonNode answer() {
        return MAPPER.createObjectNode().put("role", "assistant").put("content", "Giá bịa 999.999 đ, được 500 điểm.");
    }

    private Map<String, Object> args(UUID id) {
        return new HashMap<>(Map.of("serviceIds", List.of(id), "budget", 300000, "maxDurationMinutes", 90));
    }

    @Test void multipleCallsPreserveGeneratedOptionsAndUseOnlyScopedOfferedIds() {
        profile();
        var first = args(a);
        first.put("priority", "LOW_PRICE"); // No user evidence in AGENT.
        doReturn(tools(List.of(first, args(extra), args(a)))).doAnswer(call -> {
            List<Map<String, Object>> messages = call.getArgument(0);
            var results = messages.stream().filter(m -> "tool".equals(m.get("role"))).toList();
            assertThat(results).hasSize(3);
            for (var tool : results) {
                var result = MAPPER.readTree((String) tool.get("content"));
                assertThat(result.at("/recommendations/0/names")).isNotEmpty();
                assertThat(result.at("/recommendations/0/serviceIds/0").asText()).startsWith("s");
                assertThat(result.at("/recommendations/0/reasons")).isNotEmpty();
                assertThat(result.at("/recommendations/0/totalPrice").asInt()).isPositive();
            }
            assertThat(results.toString() + call.getArgument(1).toString()).doesNotContain(
                    customer.id().toString(), pet.toString(), a.toString(), b.toString(), extra.toString(), engineServer.key,
                    "customerId", "recommendationId", "optionId", "profileRevision", "weights", "feedback", "requestHash",
                    "beforeWeights", "afterWeights", "engineSnapshot", "score", "rankingMode", "modelVersion", "payment");
            return answer();
        }).when(agent).step(anyList(), anyMap(), anyLong());
        var open = body(null, "MESSAGE", AGENT);
        var offer = turn(open);
        assertThat(turn(open)).isEqualTo(offer);
        assertThat(offer.path("answer").asText()).doesNotContain("999.999", "500 điểm");
        var latest = request(offer);
        assertThat(latest.callNo()).isEqualTo(2);
        var zero = requests.findByKey(customer.id(), latest.requestKey(), 0).orElseThrow();
        var one = requests.findByKey(customer.id(), latest.requestKey(), 1).orElseThrow();
        assertThat(zero.ranking().rankingMode()).isEqualTo(RankingMode.ADAPTIVE);
        assertThat(zero.ranking().priority()).isNull();
        assertThat(requests.findOptions(customer.id(), zero.recommendationId())).hasSize(2);
        assertThat(requests.findOffered(customer.id(), zero.recommendationId())).isEmpty();
        assertThat(requests.findOffered(customer.id(), one.recommendationId())).hasSize(1);
        assertThat(offer.path("choices")).hasSize(3);
        assertThat(offer.path("choices")).extracting(c -> c.get("id").asText()).doesNotHaveDuplicates();
        assertThat(rec(card(offer, 2))).isEqualTo(one.recommendationId());
        assertThat(card(offer, 2).get("rank").asInt()).isOne();
        assertThat(rec(turn(plan(offer, 2)).get("feedbackPrompt"))).isEqualTo(one.recommendationId());
        assertThat(requests.findSelected(customer.id(), latest.recommendationId())).isEmpty();
        verify(engine, times(3)).recommend(any());
        verify(agent, times(2)).step(anyList(), anyMap(), anyLong());
    }

    @Test void protectedArgumentsCannotEnterServiceToolOrTriggerLearning() {
        var bad = new ArrayList<Map<String,Object>>();
        for (String key : List.of("customerId","weights","feedback","profileRevision","alpha","optionId",
                "recommendationId","rankingMode","modelVersion","timestamp","score","planId")) {
            var args = args(a);
            args.put(key, "invented");
            bad.add(args);
        }
        doReturn(tools(bad.subList(0, 3)), tools(bad.subList(3, 6)), tools(bad.subList(6, 9)),
                tools(bad.subList(9, 12)), answer()).when(agent).step(anyList(), anyMap(), anyLong());
        assertThat(message(AGENT).path("choices")).isEmpty();
        verify(engine, never()).recommend(any());
        assertThat(jdbc.queryForList("SELECT * FROM recommendation_requests")).isEmpty();
        assertNoLearning();
    }

    @Test void agentHonorsOnlyGroundedPriorityAndKeepsMixedOnV1EvenWhenServiceToolRunsFirst() {
        profile();
        var args = args(a);
        args.put("priority", "LOW_PRICE");
        var call = tools(List.of(args));
        doReturn(call, answer(), call, answer(), call, answer()).when(agent).step(anyList(), anyMap(), anyLong());
        var cheap = message(AGENT + ", ưu tiên giá rẻ");
        assertThat(request(cheap).ranking().rankingMode()).isEqualTo(RankingMode.EXPLICIT_PRIORITY);
        assertThat(rows(cheap).getFirst().serviceIds()).containsExactly(a);
        var fast = message(AGENT + ", không cần rẻ nhất, tôi muốn nhanh");
        assertThat(request(fast).ranking().priority().name()).isEqualTo("SHORT_DURATION");
        assertThat(rows(fast).getFirst().serviceIds()).containsExactly(b);
        var mixed = message(AGENT + " và mua thức ăn");
        assertThat(request(mixed).source()).isEqualTo(Source.CHAT_AGENT);
        assertThat(request(mixed).ranking().rankingMode()).isEqualTo(RankingMode.MIXED_V1);
        assertThat(turn(plan(mixed, 0)).has("feedbackPrompt")).isFalse();
        assertThat(profiles.findByCustomerAndPet(customer.id(), pet).orElseThrow().feedbackCount()).isOne();
    }
}

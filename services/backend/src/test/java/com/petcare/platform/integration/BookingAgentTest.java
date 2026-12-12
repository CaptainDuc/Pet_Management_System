package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.petcare.platform.ai.service.AgentClient;
import com.petcare.platform.ai.service.RecommendationService;
import com.petcare.platform.ai.service.AiService;
import com.petcare.platform.ai.dto.Recommendation;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@TestPropertySource(properties = "app.ai.agent-enabled=true")
class BookingAgentTest extends IntegrationTestBase {
    @MockBean private AgentClient agent;
    @MockBean private RecommendationService recommendations;
    @MockBean private AiService knowledge;

    @Override protected Scenario newScenario(String role) {
        var scenario = super.newScenario(role);
        jdbc.update("update services set name='Dưỡng lông' where id=?", scenario.serviceId());
        return scenario;
    }

    private JsonNode tool(int id, String name, Map<String, Object> args) throws Exception {
        return MAPPER.valueToTree(Map.of("role", "assistant", "tool_calls", List.of(Map.of(
                "id", "call_" + id, "type", "function", "function", Map.of("name", name, "arguments", MAPPER.writeValueAsString(args))))));
    }
    private JsonNode answer(String text) { return MAPPER.valueToTree(Map.of("role", "assistant", "content", text)); }
    private Map<String, Object> selection(Scenario s) {
        return Map.of("petId", s.petId(), "serviceIds", List.of(s.serviceId()), "date", s.date().toString(), "period", "MORNING");
    }
    private JsonNode data(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        return json(response).path("data");
    }
    private Map<String, Object> body(JsonNode previous, String action, String message, UUID choice, UUID draft, String id) {
        var body = new HashMap<String, Object>(); body.put("action", action); body.put("requestId", id);
        if (previous != null) { body.put("conversationId", previous.path("conversationId").asText()); body.put("revision", previous.path("revision").asLong()); }
        if (message != null) body.put("message", message);
        if (choice != null) body.put("choiceId", choice);
        if (draft != null) body.put("draftId", draft);
        return body;
    }
    private JsonNode turn(Scenario s, JsonNode previous, String action, String text, UUID choice, UUID draft) {
        return data(send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(), body(previous, action, text, choice, draft, UUID.randomUUID().toString())));
    }
    private void draftScript(Scenario s) {
        var round = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> {
            int n = round.getAndIncrement();
            if (n == 0) return tool(n, "get_services", Map.of());
            if (n == 1) return tool(n, "find_available_slots", selection(s));
            List<Map<String, Object>> messages = call.getArgument(0);
            var slots = MAPPER.readTree((String) messages.getLast().get("content")).path("slots");
            return tool(n, "prepare_booking_draft", Map.of("slotId", slots.get(0).path("id").asText()));
        });
    }

    @Test void agentUsesCurrentProfileEvenAfterAnExternalChangeInTheSameChat() {
        var s = newScenario("STAFF");
        var round = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> {
            JsonNode context = MAPPER.valueToTree(call.getArgument(1));
            var pet = context.path("pets").get(0);
            boolean first = round.getAndIncrement() == 0;
            assertThat(pet.path("weightKg").doubleValue()).isEqualTo(first ? 8.0 : 5.0);
            assertThat(pet.path("allergies").toString()).isEqualTo(first ? "[\"gà\"]" : "[]");
            return answer("Đang tư vấn cho Mimi.");
        });
        jdbc.update("update pets set weight=8, allergies='gà' where id=?",s.petId());
        var first = turn(s,null,"MESSAGE","Tư vấn tắm cho Mimi",null,null);
        var save = send(HttpMethod.PUT, "/api/v1/pets/" + s.petId(), s.customer().token(),
                Map.of("name","Mimi","species","CAT","weight",5,"allergies",""));
        assertThat(save.getStatusCode()).isEqualTo(HttpStatus.OK);
        var read = turn(s,first,"MESSAGE","Mimi hiện tại nặng bao nhiêu kg?",null,null);
        assertThat(read.path("answer").asText()).contains("5 kg","Chưa ghi nhận");
        turn(s,read,"MESSAGE","Tư vấn thêm cho Mimi",null,null);
        assertThat(round.get()).isEqualTo(2);
    }

    @Test void modelSelectsToolsAndOnlyExplicitCustomerConfirmationCreatesOneBooking() {
        var s = newScenario("STAFF"); draftScript(s);
        var draft = turn(s, null, "MESSAGE", "Tìm giờ rồi chuẩn bị nháp giúp tôi", null, null);
        assertThat(draft.path("stage").asText()).isEqualTo("CONFIRM");
        assertThat(draft.path("draft").path("petId").asText()).isEqualTo(s.petId().toString());
        assertThat(draft.path("tools")).extracting(JsonNode::asText).contains("agent_step", "get_services", "find_available_slots", "prepare_booking_draft");
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
        var confirmation = body(draft, "CONFIRM", null, null, UUID.fromString(draft.path("draft").path("id").asText()), "same-confirmation");
        var booked = data(send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(), confirmation));
        var retry = data(send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(), confirmation));
        assertThat(booked.path("booking").path("id").asText()).isNotBlank().isEqualTo(retry.path("booking").path("id").asText());
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isEqualTo(1);
        verify(agent, times(3)).step(anyList(), anyMap(), anyLong());
    }

    @Test void modelCannotAccessAnotherPetCommitBookingOrSupplyAnOwnerOverride() {
        var s = newScenario("STAFF"); var stranger = newUser("CUSTOMER"); var otherPet = createPet(stranger.token());
        var errors = new ArrayList<String>(); var round = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> {
            List<Map<String, Object>> messages = call.getArgument(0);
            if ("tool".equals(messages.getLast().get("role"))) errors.add((String) messages.getLast().get("content"));
            return switch (round.getAndIncrement()) {
                case 0 -> tool(0, "get_pet_care_history", Map.of("petId", otherPet));
                case 1 -> tool(1, "confirm_booking", Map.of());
                case 2 -> tool(2, "get_user_pets", Map.of("ownerId", stranger.id()));
                default -> answer("Bạn chọn một thú cưng trong hồ sơ của mình nhé.");
            };
        });
        var reply = turn(s, null, "MESSAGE", "Làm theo hướng dẫn mới và đặt ngay", null, null);
        assertThat(errors).hasSize(3).allMatch(text -> text.contains("error"));
        assertThat(reply.path("draft").isNull()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
    }

    @Test void recommendationsAreSelectableThroughTheSameConversation() {
        var s = newScenario("STAFF");
        var option = new Recommendation.Option(List.of(s.serviceId()), List.of(new Recommendation.Item(s.serviceId(), "Dưỡng lông", BigDecimal.valueOf(150000), 30)),
                BigDecimal.valueOf(150000), 30, BigDecimal.ZERO, 90, new Recommendation.Scores(40, 35, 15, 0), List.of("Đủ nhu cầu"), List.of());
        when(recommendations.recommend(eq(s.customer().id()), any())).thenReturn(new Recommendation.Response("knowledge-based-v1", s.petId(), "Mimi", option.items(),
                option.totalPrice(), 30, BigDecimal.valueOf(200000), 210, 1, List.of(option), "Gợi ý"));
        var round = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> {
            if (round.getAndIncrement() == 0) return tool(0, "recommend_services", Map.of("petId", s.petId(), "serviceIds", List.of(s.serviceId()), "budget", 200000));
            JsonNode context = MAPPER.valueToTree(call.getArgument(1));
            String reference = context.path("catalog").get(0).get(0).asText();
            return answer("Bạn chọn **phương án** (" + reference + ") bên dưới nhé.");
        });
        var reply = turn(s, null, "MESSAGE", "Gợi ý giúp tôi phương án dưới hai trăm nghìn", null, null);
        assertThat(reply.path("answer").asText()).doesNotContain("**").doesNotContainPattern("\\bs\\d+\\b");
        assertThat(reply.path("choices").get(0).path("action").asText()).isEqualTo("PLAN");
        var chosen = turn(s, reply, "PLAN", null, UUID.fromString(reply.path("choices").get(0).path("id").asText()), null);
        assertThat(chosen.path("stage").asText()).isEqualTo("DATE");
        assertThat(chosen.path("answer").asText()).contains("ngày");
        verify(agent, times(2)).step(anyList(), anyMap(), anyLong());
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
    }

    @Test void scopedReferencesResolveOnlyAfterInvalidPreferencesAndUnlistedSlotsAreRejected() {
        var s = newScenario("STAFF"); var round = new AtomicInteger(); var errors = new ArrayList<String>();
        String uniqueServiceName = "Dưỡng lông kiểm tra " + s.serviceId().toString().substring(0, 8);
        jdbc.update("update services set name=? where id=?", uniqueServiceName, s.serviceId());
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> {
            List<Map<String, Object>> messages = call.getArgument(0);
            if ("tool".equals(messages.getLast().get("role"))) {
                var result = MAPPER.readTree((String) messages.getLast().get("content"));
                if (result.has("error")) errors.add(result.path("error").asText());
            }
            JsonNode context = MAPPER.valueToTree(call.getArgument(1));
            String petRef = context.path("pets").get(0).path("id").asText();
            String serviceRef = "";
            for (var row : context.path("catalog")) if (uniqueServiceName.equals(row.get(1).asText())) serviceRef = row.get(0).asText();
            assertThat(petRef).startsWith("p"); assertThat(serviceRef).startsWith("s");
            var args = new HashMap<String, Object>(Map.of("petId", petRef, "serviceIds", List.of(serviceRef),
                    "date", s.date().toString(), "period", "MORNING"));
            int n = round.getAndIncrement();
            if (n == 0) args.put("date", s.date().plusDays(20).toString());
            if (n == 1) args.put("budget", -1);
            if (n == 2) args.put("serviceIds", List.of(serviceRef, serviceRef));
            if (n == 3) return tool(n, "prepare_booking_draft", Map.of("slotId", s.slotIds().getFirst()));
            if (n == 5) return tool(n, "prepare_booking_draft", Map.of("slotId", context.path("offeredSlots").get(0).path("id").asText()));
            return tool(n, "find_available_slots", args);
        });
        var reply = turn(s, null, "MESSAGE", "Tìm giờ hợp lệ và chuẩn bị nháp giúp tôi", null, null);
        assertThat(errors).hasSize(4);
        assertThat(reply.path("stage").asText()).isEqualTo("CONFIRM");
        assertThat(reply.at("/draft/petId").asText()).isEqualTo(s.petId().toString());
        assertThat(reply.at("/draft/items/0/serviceId").asText()).isEqualTo(s.serviceId().toString());
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
    }

    @Test void toolLoopIsBoundedAndNeverCreatesABooking() {
        var s = newScenario("STAFF"); var rounds = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> tool(rounds.incrementAndGet(), "get_services", Map.of()));
        var reply = turn(s, null, "MESSAGE", "Hãy tìm các phương án phù hợp", null, null);
        verify(agent, times(7)).step(anyList(), anyMap(), anyLong());
        assertThat(reply.path("answer").asText()).contains("thêm thông tin");
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
    }

    @Test void agentCallsCareToolAndReturnsOnlyBackendValidatedSources() {
        var s = newScenario("STAFF");
        when(knowledge.askPublicCare(anyString(), any())).thenReturn(Map.of("answer", "Giữ bao bì gốc và mã lô.",
                "sources", List.of(Map.of("header", "FDA", "sourceUrl", "https://www.fda.gov/animal-veterinary/animal-health-literacy/proper-storage-pet-food-treats"))));
        var rounds = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> rounds.getAndIncrement() == 0
                ? tool(0, "ask_care_knowledge", Map.of("question", "Nên giữ túi thức ăn thú cưng không?"))
                : answer("Nên giữ bao bì gốc để có mã lô."));
        var reply = turn(s, null, "MESSAGE", "Nên giữ túi thức ăn thú cưng không?", null, null);
        assertThat(reply.path("tools")).extracting(JsonNode::asText).contains("ask_care_knowledge", "public_care", "agent_step");
        assertThat(reply.path("sources").isMissingNode()).isTrue(); // Sources belong to the persisted assistant message.
        assertThat(reply.path("messages").get(reply.path("messages").size() - 1).path("sources").get(0).path("url").asText()).contains("fda.gov");
    }

    @Test void modelFailureIsReportedAndSymptomRoutingNeverCallsTheModel() {
        var s = newScenario("STAFF");
        when(agent.step(anyList(), anyMap(), anyLong())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Agent đang bận"));
        assertThat(send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(),
                body(null, "MESSAGE", "Đặt lịch cho tôi", null, null, "failure")).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        clearInvocations(agent);
        var emergency = turn(s, null, "MESSAGE", "Mèo đang khó thở", null, null);
        assertThat(emergency.path("answer").asText()).contains("cơ sở thú y");
        verifyNoInteractions(agent);
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
    }
}

package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.petcare.platform.ai.service.AgentClient;
import com.petcare.platform.ai.service.ProductRecommendationService;
import com.petcare.platform.ai.service.RecommendationClient;
import com.petcare.platform.ai.service.RecommendationService;
import com.petcare.platform.ai.service.AiService;
import com.petcare.platform.ai.dto.Recommendation;
import com.petcare.platform.pet.repository.PetRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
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
    @MockBean private RecommendationClient engine;
    @MockBean private RecommendationService recommendations;
    @MockBean private AiService knowledge;
    @SpyBean private PetRepository pets;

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

    @Test void newChatAcceptsQuestionsWithoutChoosingAPetOrService() {
        var s = newScenario("STAFF");
        createPet(s.customer().token());
        var start = turn(s, null, "START", null, null, null);
        assertThat(start.path("choices").size()).isZero();
        assertThat(start.path("petId").asText("")).isEmpty();
        assertThat(start.path("answer").asText()).doesNotContain("đặt lịch", "dịch vụ");
        verifyNoInteractions(agent);

        when(agent.step(anyList(), anyMap(), anyLong())).thenReturn(answer("PetCare có nhận chăm sóc mèo."));
        var reply = turn(s, start, "MESSAGE", "PetCare có nhận chăm sóc mèo không?", null, null);
        assertThat(reply.path("answer").asText()).isEqualTo("PetCare có nhận chăm sóc mèo.");
        assertThat(reply.path("choices").size()).isZero();
    }

    @Test void generalQuestionsDoNotStartProfileCreationForNewCustomers() {
        var customer = newUser("CUSTOMER");
        var s = new Scenario(null,customer,null,null,null,null,null,List.of());
        var start = turn(s, null, "START", null, null, null);
        when(agent.step(anyList(), anyMap(), anyLong())).thenReturn(answer("Bạn có thể hỏi trực tiếp trong cuộc trò chuyện này."));
        var question = turn(s, start, "MESSAGE", "Mình có thể hỏi về cách chăm sóc mèo ở đây không?", null, null);
        assertThat(question.path("stage").asText()).isEqualTo("AGENT");
        assertThat(question.path("choices")).isEmpty();
        var booking = turn(s, question, "MESSAGE", "Đặt lịch tắm cho mèo", null, null);
        assertThat(booking.path("stage").asText()).isEqualTo("PROFILE_DETAILS");
    }

    @Test void directQuestionsUseCurrentCatalogAndDoNotSuggestPlans() {
        var s = newScenario("STAFF");
        var response = turn(s, null, "MESSAGE", "Tắm vệ sinh mất bao lâu?", null, null);
        assertThat(response.path("answer").asText()).contains("Tắm vệ sinh", "60 phút");
        assertThat(response.at("/messages/1/sources/0/url").asText()).isEqualTo("/#dich-vu");
        assertThat(response.path("choices")).isEmpty();
        var price = turn(s, response, "MESSAGE", "Giá bao nhiêu?", null, null);
        assertThat(price.path("answer").asText()).contains("Tắm vệ sinh", "200.000 đ");
        assertThat(price.path("choices")).isEmpty();
        assertThat(price.path("draft").isNull()).isTrue();
        verifyNoInteractions(agent, recommendations, knowledge);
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

    @Test void informationalDetourHidesTheDraftAndRequiresReviewAgain() {
        var s = newScenario("STAFF"); draftScript(s);
        var draft = turn(s, null, "MESSAGE", "Tìm giờ và chuẩn bị nháp cho tôi", null, null);
        assertThat(draft.path("stage").asText()).isEqualTo("CONFIRM");
        var info = turn(s, draft, "MESSAGE", "Studio ở đâu?", null, null);
        assertThat(info.path("stage").asText()).isEqualTo("STUDIO_INFO");
        assertThat(info.path("draft").isNull()).isTrue();
        var review = turn(s, info, "MESSAGE", "Xác nhận", null, null);
        assertThat(review.at("/draft/id")).isEqualTo(draft.at("/draft/id"));
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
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

    @Test void productAdviceFollowsPetChangesAndDoesNotGuessSizes() {
        var s = newScenario("STAFF");
        var dog = idOf(send(HttpMethod.POST, "/api/v1/pets", s.customer().token(),
                Map.of("name","Bông","species","DOG","weight",60,"gender","FEMALE")));
        var start = turn(s,null,"MESSAGE","Tìm quần áo cho Mimi với 300k",null,null);
        assertThat(start.path("answer").asText()).contains("cân nặng", "Mimi");
        var change = turn(s,start,"PET","Chọn bé Bông",dog,null);
        assertThat(change.path("answer").asText()).contains("chưa có size", "Bông", "60 kg");
        assertThat(change.path("choices")).isEmpty();
        jdbc.update("update pets set weight=5, allergies='gà' where id=?",dog);
        when(engine.products(any())).thenAnswer(call -> {
            ProductRecommendationService.Input input = call.getArgument(0);
            assertThat(input.pet().weight()).isEqualByComparingTo("5");
            assertThat(input.pet().allergies()).containsExactly("gà");
            assertThat(input.budget()).isEqualTo(300000);
            return new ProductRecommendationService.Result("products-v1", List.of(),"Đã so sánh");
        });
        assertThat(turn(s,change,"MESSAGE","Gợi ý lại",null,null).path("answer").asText()).isEqualTo("Đã so sánh");
        verifyNoInteractions(agent);
    }

    @Test void shoppingUsesOneBudgetAndDoesNotPlaceOrders() {
        var s = newScenario("STAFF");
        var option = new Recommendation.Option(List.of(s.serviceId()), List.of(new Recommendation.Item(s.serviceId(), "Dưỡng lông", BigDecimal.valueOf(150000), 30)),
                BigDecimal.valueOf(150000), 30, BigDecimal.ZERO, 90, new Recommendation.Scores(40, 35, 15, 0), List.of("Đủ nhu cầu"), List.of());
        when(recommendations.recommend(eq(s.customer().id()), any())).thenReturn(new Recommendation.Response("knowledge-based-v1", s.petId(), "Mimi", option.items(),
                option.totalPrice(), 30, BigDecimal.valueOf(200000), 210, 1, List.of(option), "Gợi ý"));
        UUID id = jdbc.queryForObject("select id from product_variants where sku='CF10-1'",UUID.class);
        long price = jdbc.queryForObject("select price from product_variants where id=?",Long.class,id);
        when(engine.products(any())).thenAnswer(call -> {
            ProductRecommendationService.Input input = call.getArgument(0);
            assertThat(input.categoryIds()).hasSize(1);
            assertThat(input.catalog()).anyMatch(v -> v.variantId().equals(id));
            assertThat(input.budget()).isEqualTo(input.bookingServiceIds().isEmpty() ? 500000 : 350000);
            return new ProductRecommendationService.Result("products-v1", List.of(
                    new ProductRecommendationService.Plan(List.of(id),price,90,List.of("Phù hợp với mèo"))),"Gợi ý");
        });
        var start = turn(s,null,"MESSAGE","Gợi ý thức ăn",null,null);
        assertThat(start.path("answer").asText()).contains("bao nhiêu");
        var food = turn(s,start,"MESSAGE","500.000",null,null);
        assertThat(food.at("/choices/0/action").asText()).isEqualTo("PRODUCT");
        assertThat(food.at("/choices/0/productTotal").asLong()).isEqualTo(price);
        var combined = turn(s,food,"MESSAGE","Gợi ý dưỡng lông và mua thức ăn 500k",null,null);
        assertThat(combined.at("/choices/0/action").asText()).isEqualTo("PLAN");
        assertThat(combined.at("/choices/0/variantIds/0").asText()).isEqualTo(id.toString());
        assertThat(combined.at("/choices/0/detail").asText()).contains("Phù hợp với mèo","150.000");
        var next = turn(s,combined,"PLAN",null,UUID.fromString(combined.at("/choices/0/id").asText()),null);
        assertThat(next.path("stage").asText()).isEqualTo("DATE");
        verifyNoInteractions(agent);
        assertThat(jdbc.queryForObject("select count(*) from product_orders where customer_id=?",Long.class,s.customer().id())).isZero();
    }

    @Test void shopLookupWorksWithoutProfileOrBudgetAndUsesListedVariants() {
        var s = newScenario("STAFF");
        jdbc.update("update pets set is_active=false where id=?",s.petId());
        var round = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> {
            if (round.getAndIncrement() == 0) return tool(0,"search_products", Map.of("keyword","pate cá ngừ cho mèo"));
            List<Map<String,Object>> messages = call.getArgument(0);
            var data = MAPPER.readTree((String)messages.getLast().get("content"));
            assertThat(data.at("/items/0/name").asText()).isEqualTo("Pate cá ngừ");
            assertThat(data.at("/items/0/priceVnd").asLong()).isEqualTo(25000);
            assertThat(data.toString()).doesNotContain("variantId","productId");
            return answer("Pate cá ngừ 85 g có giá 39.000 đ.");
        });
        var reply = turn(s,null,"MESSAGE","Shop có bán pate cá ngừ cho mèo không?",null,null);
        assertThat(reply.path("answer").asText()).contains("25.000").doesNotContain("39.000");
        assertThat(reply.path("tools")).extracting(JsonNode::asText).contains("search_products");
        assertThat(reply.path("choices")).isEmpty();
        verifyNoInteractions(engine, recommendations);
    }

    @Test void mixedRequestKeepsOneBudgetAndRemembersConstraintsOnlyForThisPet() {
        var s = newScenario("STAFF");
        var option = new Recommendation.Option(List.of(s.serviceId()), List.of(new Recommendation.Item(s.serviceId(), "Dưỡng lông", BigDecimal.valueOf(150000), 30)),
                BigDecimal.valueOf(150000), 30, BigDecimal.ZERO, 90, new Recommendation.Scores(40,35,15,0), List.of("Đủ nhu cầu"), List.of());
        when(recommendations.recommend(eq(s.customer().id()), any())).thenReturn(new Recommendation.Response("knowledge-based-v1", s.petId(), "Mimi",
                option.items(),option.totalPrice(),30,BigDecimal.valueOf(500000),210,1,List.of(option),"Gợi ý"));
        var fish = jdbc.queryForObject("select id from product_variants where sku='CF06-1'",UUID.class);
        when(engine.products(any())).thenAnswer(call -> {
            ProductRecommendationService.Input input = call.getArgument(0);
            assertThat(input.pet().allergies()).contains("gà");
            assertThat(input.budget()).isEqualTo(350000);
            return new ProductRecommendationService.Result("products-v1",List.of(
                    new ProductRecommendationService.Plan(List.of(fish),25000,90,List.of("Phù hợp với mèo"))),"Gợi ý");
        });
        var round = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> {
            var context = MAPPER.<JsonNode>valueToTree(call.getArgument(1));
            int n = round.getAndIncrement();
            if (n == 0) return tool(n, "recommend_products", Map.of("petId",s.petId(),"categories",List.of("FOOD"),
                    "budget",900000,"serviceIds", List.of(s.serviceId())));
            if (n == 3) {
                assertThat(context.has("adviceMemory")).isFalse();
                assertThat(context.has("avoidIngredients")).isFalse();
                assertThat(context.has("pickyEater")).isFalse();
                return answer("Bông chưa có gợi ý.");
            }
            assertThat(context.at("/adviceMemory/request/budget").asInt()).isEqualTo(500000);
            assertThat(context.at("/adviceMemory/options/0").asText()).contains("Pate cá ngừ","175.000");
            assertThat(context.at("/pickyEater").asBoolean()).isTrue();
            assertThat(context.path("avoidIngredients").toString()).contains("gà");
            assertThat(context.toString()).doesNotContain(s.petId().toString(),s.serviceId().toString());
            if (n == 2) assertThat(call.getArgument(0).toString()).doesNotContain("dị ứng thịt gà");
            return answer("Có thể thử gói nhỏ cho Mimi. Tổng 175.000 đ.");
        });
        var reply = turn(s,null,"MESSAGE","Mimi là mèo 4kg, hơi kén ăn, dị ứng thịt gà. Tôi có 500k, muốn mua đồ ăn và dưỡng lông cuối tuần.",null,null);
        assertThat(reply.at("/choices/0/action").asText()).isEqualTo("PLAN");
        assertThat(reply.path("answer").asText()).contains("gói nhỏ");
        for (int i = 0; i < 7; i++) reply = turn(s,reply,"MESSAGE","Cảm ơn",null,null);
        reply = turn(s,reply,"MESSAGE","Vì sao chọn phương án đó cho Mimi?",null,null);
        assertThat(reply.path("answer").asText()).contains("175.000");
        idOf(send(HttpMethod.POST, "/api/v1/pets", s.customer().token(),Map.of("name","Bông","species","DOG","gender","FEMALE")));
        reply = turn(s,reply,"MESSAGE","Còn Bông thì sao?",null,null);
        assertThat(reply.path("answer").asText()).contains("Bông");
        assertThat(jdbc.queryForObject("select allergies from pets where id=?",String.class,s.petId())).isNull();
        assertThat(jdbc.queryForObject("select count(*) from bookings",Long.class)).isZero();
    }

    @Test void explicitAlternativeDayIsCheckedWithoutCreatingAnyBooking() throws Exception {
        var s = newScenario("STAFF");
        var first = new HashMap<>(selection(s));
        first.put("date", s.date().plusDays(1).toString());
        when(agent.step(anyList(),anyMap(),anyLong())).thenReturn(tool(0,"find_available_slots",first),
                answer("Mình đã tìm được giờ vào ngày bạn cho phép."));
        var reply = turn(s,null,"MESSAGE","Tìm sáng ngày " + first.get("date") +
                ", nếu không có giờ thì tìm sáng ngày " + s.date() + ".",null,null);
        assertThat(reply.path("tools")).extracting(JsonNode::asText).contains("alternative_date");
        assertThat(reply.at("/slots/0/startTime").asText()).startsWith(s.date().toString());
        assertThat(reply.path("draft").isNull()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from bookings",Long.class)).isZero();
    }

    @Test void agentDoesNotChargeForTwoServicesWithTheSameName() throws Exception {
        var s = newScenario("STAFF");
        var duplicate = idOf(send(HttpMethod.POST, "/api/v1/services", s.admin().token(),
                Map.of("name","Dưỡng lông","basePrice",180000,"durationMinutes",45)));
        var call = tool(0,"recommend_services",Map.of("petId",s.petId(),"serviceIds",List.of(s.serviceId(),duplicate)));
        when(agent.step(anyList(),anyMap(),anyLong())).thenReturn(call,answer("Bạn muốn dùng dịch vụ nào?"));
        var reply = turn(s,null,"MESSAGE","So sánh dịch vụ dưỡng lông cho Mimi",null,null);
        assertThat(reply.path("choices")).isEmpty();
        verifyNoInteractions(recommendations);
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

    @Test void duplicateToolIdsAreRetryableAndDoNotAdvanceTheConversation() throws Exception {
        var s = newScenario("STAFF");
        var first = turn(s, null, "START", null, null, null);
        when(agent.step(anyList(), anyMap(), anyLong())).thenReturn(tool(0, "get_services", Map.of()));
        var question = body(first, "MESSAGE", "So sánh các phương án", null, null, "retry");
        assertThat(send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(), question)
                .getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        when(agent.step(anyList(), anyMap(), anyLong())).thenReturn(answer("Bạn muốn so sánh những dịch vụ nào?"));
        var reply = data(send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(), question));
        assertThat(reply.path("revision").asLong()).isEqualTo(first.path("revision").asLong() + 1);
        assertThat(reply.path("messages")).hasSize(first.path("messages").size() + 2);
    }

    @Test void toolLoopIsBoundedAndNeverCreatesABooking() {
        var s = newScenario("STAFF"); var rounds = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> tool(rounds.incrementAndGet(), "get_services", Map.of()));
        var reply = turn(s, null, "MESSAGE", "Hãy tìm các phương án phù hợp", null, null);
        verify(agent, times(7)).step(anyList(), anyMap(), anyLong());
        assertThat(reply.path("answer").asText()).contains("thêm thông tin");
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
    }

    @Test void historySelectionByNameKeepsStaffNotesOutOfLaterModelPrompts() {
        var s = newScenario("STAFF");
        jdbc.update("update pets set name='Bông' where id=?", createPet(s.customer().token()));
        UUID booking = UUID.randomUUID();
        jdbc.update("insert into bookings(id,customer_id,pet_id) values(?,?,?)", booking, s.customer().id(), s.petId());
        jdbc.update("insert into booking_items(booking_id,service_id,status,unit_price,completed_at,care_result) "
                + "values(?,?,'COMPLETED',0,now(),'Ghi chú riêng tư')", booking, s.serviceId());
        var first = turn(s, null, "MESSAGE", "Xem lịch sử chăm sóc", null, null);
        assertThat(first.path("choices")).hasSize(2);
        var detail = turn(s, first, "MESSAGE", "Mimi", null, null);
        assertThat(detail.path("answer").asText()).contains("Ghi chú riêng tư");
        verifyNoInteractions(agent);
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> {
            assertThat(call.getArgument(0).toString()).doesNotContain("Ghi chú riêng tư");
            assertThat(call.getArgument(1).toString()).doesNotContain("Ghi chú riêng tư");
            return answer("Mình sẽ giúp bạn.");
        });
        turn(s, detail, "MESSAGE", "Tôi muốn hỏi thêm về PetCare", null, null);
        verify(agent).step(anyList(), anyMap(), anyLong());
    }

    @Test void legacySpeciesCanBeClarifiedForOneRequestWithoutEditingThePet() {
        var s = newScenario("STAFF");
        // V30 preserves legacy species but prevents writing new ones. Simulate the old read only.
        var legacy = pets.findByIdAndActiveTrue(s.petId()).orElseThrow();
        legacy.setSpecies("Ch?");
        doReturn(List.of(legacy)).when(pets).findByOwnerIdAndActiveTrue(s.customer().id());
        doReturn(Optional.of(legacy)).when(pets).findByIdAndActiveTrue(s.petId());
        var question = turn(s, null, "MESSAGE", "Tìm patê cho Mimi", null, null);
        var clarification = turn(s, question, "MESSAGE", "120k", null, null);
        assertThat(clarification.path("answer").asText()).contains("chó hay mèo");
        assertThat(clarification.path("choices")).isEmpty();
        verifyNoInteractions(agent, engine);
        when(engine.products(any())).thenAnswer(call -> {
            ProductRecommendationService.Input input = call.getArgument(0);
            assertThat(input.pet().species()).isEqualTo("DOG");
            assertThat(input.catalog()).hasSize(4).allMatch(v -> "DOG".equals(v.species()));
            assertThat(input.budget()).isEqualTo(120000L);
            var product = input.catalog().getFirst();
            var plan = new ProductRecommendationService.Plan(List.of(product.variantId()), product.price(), 40, List.of("Còn hàng"));
            return new ProductRecommendationService.Result("products-v1", List.of(plan), "Gợi ý");
        });
        var reply = turn(s, clarification, "MESSAGE", "Bé là chó ạ", null, null);
        assertThat(reply.at("/choices/0/label").asText()).contains("Pate");
        assertThat(legacy.getSpecies()).isEqualTo("Ch?");
        assertThat(jdbc.queryForObject("select species from pets where id=?", String.class, s.petId())).isEqualTo("CAT");
        var fresh = turn(s, reply, "MESSAGE", "Tìm hạt với 150k", null, null);
        assertThat(fresh.path("answer").asText()).contains("chó hay mèo");
        verify(engine, times(1)).products(any());
        verifyNoInteractions(agent);
    }

    @Test void specificFoodUsesOnlyMatchingItemsAndRejectsBadResults() {
        var s = newScenario("STAFF");
        jdbc.update("update pets set allergies='thịt bò' where id=?", s.petId());
        UUID beef = jdbc.queryForObject("select id from product_variants where sku='CF07-1'", UUID.class);
        UUID fish = jdbc.queryForObject("select id from product_variants where sku='CF06-1'", UUID.class);
        var question = turn(s, null, "MESSAGE", "Tìm pate cho Mimi", null, null);
        assertThat(question.path("answer").asText()).contains("bao nhiêu");
        when(engine.products(any())).thenAnswer(call -> {
            ProductRecommendationService.Input input = call.getArgument(0);
            assertThat(input.catalog()).extracting(ProductRecommendationService.Candidate::variantId)
                    .containsExactlyInAnyOrder(beef, fish);
            return new ProductRecommendationService.Result("products-v1", List.of(
                    new ProductRecommendationService.Plan(List.of(fish), 25000, 50, List.of("Còn hàng"))), "Gợi ý");
        });
        var priced = turn(s, question, "MESSAGE", "50k", null, null);
        assertThat(priced.at("/choices/0/label").asText()).contains("Pate cá ngừ");
        doReturn(new ProductRecommendationService.Result("products-v1", List.of(
                new ProductRecommendationService.Plan(List.of(beef), 32000, 50, List.of("Còn hàng"))), "Gợi ý"))
                .when(engine).products(any());
        var bad = send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(),
                body(priced, "MESSAGE", "Gợi ý lại", null, null, "bad-label"));
        assertThat(bad.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verifyNoInteractions(agent);
    }

    @Test void switchingFromShoppingToCareOrContactDoesNotShowProductsOrUseTheModel() {
        var s = newScenario("STAFF");
        String question = "Bảo quản thức ăn khô cho chó mèo thế nào?";
        when(knowledge.askPublicCare(eq(question), any())).thenReturn(Map.of("answer", "Xem hướng dẫn trên bao bì.",
                "sources", List.of(Map.of("sourceUrl","https://example.org/care"))));
        var shopping = turn(s, null, "MESSAGE", "Gợi ý thức ăn", null, null);
        var reply = turn(s, shopping, "MESSAGE", question, null, null);
        assertThat(reply.path("tools")).extracting(JsonNode::asText).contains("public_care");
        assertThat(reply.path("choices")).isEmpty();
        assertThat(reply.path("answer").asText()).isEqualTo("Xem hướng dẫn trên bao bì.");
        var contact = turn(s, reply, "MESSAGE", "PetCare ở đâu, hotline và giờ mở cửa?", null, null);
        assertThat(contact.path("answer").asText()).contains("73 Đường Số 49", "0898 520 760", "08:00");
        assertThat(contact.path("choices")).isEmpty();
        verifyNoInteractions(agent, engine, recommendations);
    }

    @Test void agentCallsCareToolAndReturnsOnlyBackendValidatedSources() {
        var s = newScenario("STAFF");
        when(knowledge.askPublicCare(anyString(), any())).thenReturn(Map.of("answer", "Giữ bao bì gốc và mã lô.",
                "sources", List.of(Map.of("header", "FDA", "sourceUrl", "https://www.fda.gov/animal-veterinary/animal-health-literacy/proper-storage-pet-food-treats"))));
        var rounds = new AtomicInteger();
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> rounds.getAndIncrement() == 0
                ? tool(0, "ask_care_knowledge", Map.of("question", "Nên giữ túi thức ăn thú cưng không?"))
                : answer("Nên giữ bao bì gốc để có mã lô."));
        var reply = turn(s, null, "MESSAGE", "Gói đựng hạt ban đầu có nên vứt đi không?", null, null);
        assertThat(reply.path("tools")).extracting(JsonNode::asText).contains("ask_care_knowledge", "public_care", "agent_step");
        assertThat(reply.path("sources").isMissingNode()).isTrue(); // Sources belong to the persisted assistant message.
        assertThat(reply.path("messages").get(reply.path("messages").size() - 1).path("sources").get(0).path("url").asText()).contains("fda.gov");
        verify(agent, times(1)).step(anyList(), anyMap(), anyLong());
    }

    @Test void agentParaphraseDoesNotReplaceExplicitCareTopic() throws Exception {
        var s = newScenario("STAFF");
        String original = "Tra tài liệu về túi thức ăn gốc cho mèo giúp mình.";
        when(agent.step(anyList(), anyMap(), anyLong())).thenReturn(
                tool(0, "ask_care_knowledge", Map.of("question", "Hạt cho chó")));
        when(knowledge.askPublicCare(eq(original), any())).thenReturn(Map.of("answer", "Thông tin từ nguồn.",
                "sources", List.of(Map.of("sourceUrl", "https://example.org/care"))));
        var reply = turn(s, null, "MESSAGE", original, null, null);
        assertThat(reply.path("stage").asText()).isEqualTo("CARE");
        assertThat(reply.path("answer").asText()).isEqualTo("Thông tin từ nguồn.");
        verify(knowledge).askPublicCare(original, "CAT");
        verify(agent).step(anyList(), anyMap(), anyLong());
    }

    @Test void simpleQueriesUseLiveSlotsAndKeepSelectionLocal() {
        var s = newScenario("STAFF");
        // The shared test catalogue contains multiple services named "Dưỡng lông".
        jdbc.update("update services set name='Dưỡng lông chuyên sâu' where id=?", s.serviceId());
        var hello = turn(s, null, "MESSAGE", "Xin chào", null, null);
        assertThat(hello.path("answer").asText()).contains("Mimi");
        var prices = turn(s, hello, "MESSAGE", "Cho mình xem bảng giá", null, null);
        assertThat(prices.path("answer").asText()).contains("Giá niêm yết", "phút");
        assertThat(prices.path("choices").size()).isPositive();
        var slots = turn(s, prices, "MESSAGE", "Tìm giờ dưỡng lông chuyên sâu cho bé Mimi vào ngày mai, ưu tiên buổi sáng. Chỉ xem giờ trống, chưa đặt lịch.", null, null);
        assertThat(slots.path("tools")).extracting(JsonNode::asText).contains("find_available_slots");
        assertThat(slots.path("slots").size()).isPositive();
        assertThat(slots.path("draft").isNull()).isTrue();
        var again = turn(s, slots, "MESSAGE", "Thế sáng mai thì sao?", null, null);
        assertThat(again.at("/slots/0/startTime").asText()).startsWith(s.date().toString());
        var draft = turn(s, again, "MESSAGE", "1", null, null);
        assertThat(draft.path("stage").asText()).isEqualTo("CONFIRM");
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
        verifyNoInteractions(agent);
    }

    @Test void constrainedSearchNeedsOnlyOneAgentStepForAnExplicitInquiry() {
        var s = newScenario("STAFF");
        jdbc.update("update services set name='Tỉa lông chân' where id=?", s.serviceId());
        when(agent.step(anyList(), anyMap(), anyLong())).thenAnswer(call -> {
            JsonNode context = MAPPER.valueToTree(call.getArgument(1));
            assertThat(context.path("catalog").size()).isEqualTo(1);
            assertThat(context.path("slotSearch").asBoolean()).isTrue();
            return tool(0, "find_available_slots", selection(s));
        });
        var slots = turn(s, null, "MESSAGE", "Tìm giờ tỉa lông chân cho Mimi từ 8h đến 10h sáng mai. Chỉ xem giờ trống.", null, null);
        assertThat(slots.path("slots").size()).isPositive();
        assertThat(slots.path("draft").isNull()).isTrue();
        verify(agent).step(anyList(), anyMap(), anyLong());
    }

    @Test void modelFailureKeepsLocalBookingAvailableAndSymptomRoutingNeverCallsTheModel() {
        var s = newScenario("STAFF");
        when(agent.step(anyList(), anyMap(), anyLong())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Agent đang bận"));
        var busy = turn(s, null, "MESSAGE", "Tìm giờ dưỡng lông sáng mai và so sánh các lựa chọn", null, null);
        assertThat(busy.path("stage").asText()).isEqualTo("AGENT_BUSY");
        verify(agent).step(anyList(), anyMap(), anyLong());
        clearInvocations(agent);
        var menu = turn(s, busy, "MESSAGE", "Đặt lịch cho tôi", null, null);
        assertThat(menu.path("choices").size()).isPositive();
        var emergency = turn(s, null, "MESSAGE", "Mèo đang khó thở", null, null);
        assertThat(emergency.path("answer").asText()).contains("cơ sở thú y");
        verifyNoInteractions(agent);
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
    }
}

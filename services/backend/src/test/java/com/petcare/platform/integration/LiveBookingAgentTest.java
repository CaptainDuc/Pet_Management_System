package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Explicit live-provider checks; core data is isolated in Testcontainers. No real customer bookings. */
@EnabledIfEnvironmentVariable(named = "PETCARE_TEST_AGENT_URL", matches = ".+")
@TestPropertySource(properties = "app.ai.agent-enabled=true")
class LiveBookingAgentTest extends IntegrationTestBase {
    private static long previousProviderStart;

    @BeforeEach void respectSharedProviderMinuteBudget() throws InterruptedException {
        // Live tests share a provider account; leave its free-tier token bucket time to refill.
        long remaining = 60000 - (System.currentTimeMillis() - previousProviderStart);
        if (remaining > 0) Thread.sleep(remaining);
        previousProviderStart = System.currentTimeMillis();
    }
    @DynamicPropertySource static void liveServices(DynamicPropertyRegistry properties) {
        properties.add("app.ai.agent-url", () -> System.getenv("PETCARE_TEST_AGENT_URL"));
        properties.add("app.ai.recommendation-url", () -> System.getenv("PETCARE_TEST_RECOMMENDATION_URL"));
        properties.add("app.ai.rag-url", () -> System.getenv("PETCARE_TEST_RAG_URL"));
        properties.add("app.internal.api-key", () -> "petcare_agent_test_key");
    }
    @Override protected Scenario newScenario(String role) {
        var result = super.newScenario(role);
        // The integration fixture resets bookings, but retains the seeded service catalogue between tests.
        jdbc.update("update services set is_active=false where name='Dưỡng lông thử nghiệm'");
        jdbc.update("update services set name='Dưỡng lông thử nghiệm' where id=?", result.serviceId());
        return result;
    }
    private JsonNode turn(Scenario s, JsonNode previous, String question) {
        var body = new HashMap<String, Object>();
        body.put("action", "MESSAGE"); body.put("requestId", UUID.randomUUID()); body.put("message", question);
        if (previous != null) { body.put("conversationId", previous.path("conversationId").asText()); body.put("revision", previous.path("revision").asLong()); }
        var response = send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(), body);
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        return json(response).path("data");
    }

    @Test void liveModelUsesHistoryTriesAnAlternativeDayAndPreparesOnlyADraftUntilConfirmation() {
        var s = newScenario("STAFF");
        UUID previous = UUID.randomUUID();
        jdbc.update("insert into bookings(id,customer_id,pet_id,status) values(?,?,?,'COMPLETED')", previous, s.customer().id(), s.petId());
        jdbc.update("insert into booking_items(booking_id,service_id,staff_id,status,unit_price,completed_at) values(?,?,?,'COMPLETED',150000,now()-interval '7 days')",
                previous, s.serviceId(), s.staffId());
        var reply = turn(s, null, "Đặt cho Mimi giống lần chăm sóc gần nhất. Hãy tra lịch sử để lấy đúng dịch vụ. "
                + "Tìm sáng hôm nay trước, nếu không có giờ thì tìm sáng ngày " + s.date()
                + ". Tôi cho phép chọn giờ sớm nhất và chuẩn bị bản nháp, chưa xác nhận đặt lịch.");
        assertThat(reply.path("tools")).as(reply.toPrettyString()).extracting(JsonNode::asText).contains("agent_step", "get_pet_care_history", "find_available_slots", "prepare_booking_draft");
        assertThat(reply.path("draft").isNull()).as(reply.toPrettyString()).isFalse();
        assertThat(reply.at("/draft/items/0/serviceId").asText()).isEqualTo(s.serviceId().toString());
        assertThat(reply.at("/draft/slot/startTime").asText()).startsWith(s.date().toString());
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isEqualTo(1);
        var request = Map.of("action", "CONFIRM", "requestId", "confirm-live-agent", "conversationId", reply.path("conversationId").asText(),
                "revision", reply.path("revision").asLong(), "draftId", reply.at("/draft/id").asText());
        var confirmed = send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(), request);
        assertThat(confirmed.getStatusCode()).as(confirmed.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(confirmed).at("/data/booking/id").asText()).isNotBlank();
        var retried = send(HttpMethod.POST, "/api/v1/ai/booking-chat", s.customer().token(), request);
        assertThat(json(retried).at("/data/booking/id").asText()).isEqualTo(json(confirmed).at("/data/booking/id").asText());
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isEqualTo(2);
    }

    @Test void liveShoppingRespectsPetPreferencesAndOneBudget() {
        var s = newScenario("STAFF");
        jdbc.update("update pets set weight=4 where id=?", s.petId());
        var suggested = turn(s, null, "Mimi là mèo 4 kg, hơi kén ăn, dị ứng thịt gà. Tôi có 500k, muốn mua đồ ăn "
                + "và cho bé đi spa tắm vệ sinh vào cuối tuần. Bạn tính giúp tôi sao cho hợp lý.");
        assertThat(suggested.path("tools")).as(suggested.toPrettyString()).extracting(JsonNode::asText)
                .contains("agent_step", "recommend_services", "recommend_products");
        assertThat(suggested.path("choices").size()).as(suggested.toPrettyString()).isPositive();
        for (var choice : suggested.path("choices")) {
            assertThat(choice.path("action").asText()).isEqualTo("PLAN");
            assertThat(choice.path("label").asText()).doesNotContainIgnoringCase("gà");
            assertThat(choice.path("productTotal").asLong()).isBetween(1L, 300000L);
        }
        assertThat(suggested.path("draft").isNull()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select allergies from pets where id=?",String.class,s.petId())).isNull();
    }

    @Test void liveModelSelectsRecommendationAndRagServices() {
        var s = newScenario("STAFF");
        var suggested = turn(s, null, "Hãy dùng công cụ so sánh các phương án Dưỡng lông thử nghiệm cho Mimi, "
                + "giới hạn hai trăm nghìn đồng.");
        assertThat(suggested.path("tools")).as(suggested.toPrettyString()).extracting(JsonNode::asText).contains("agent_step", "recommend_services");
        assertThat(suggested.path("choices").size()).as(suggested.toPrettyString()).isGreaterThan(0);
        var care = turn(s, suggested, "Tra tài liệu của PetCare về lý do nên giữ lại túi thức ăn gốc và mã lô.");
        assertThat(care.path("tools")).as(care.toPrettyString()).extracting(JsonNode::asText).contains("agent_step", "ask_care_knowledge", "public_care");
        assertThat(care.path("answer").asText()).contains("bao bì gốc", "mã lô");
        assertThat(care.path("messages").toString()).contains("https://www.fda.gov/animal-veterinary/animal-health-literacy/proper-storage-pet-food-treats");
        assertThat(jdbc.queryForObject("select count(*) from bookings", Long.class)).isZero();
    }
}

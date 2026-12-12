package com.petcare.platform.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "PETCARE_TEST_RAG_URL", matches = ".+")
@TestPropertySource(properties = {
        "AI_RAG_URL=${PETCARE_TEST_RAG_URL}",
        "app.ai.clinical-review-ready=false",
        "app.ai.home-monitoring-approved=false"
})
class LiveCareRagTest extends IntegrationTestBase {
    @Test
    void customerGetsTheFoodStorageAnswerAndItsFdaSource() {
        var customer = newUser("CUSTOMER");
        var response = send(HttpMethod.POST, "/api/v1/ai/tips", customer.token(),
                Map.of("question", "Nên giữ túi thức ăn thú cưng không?"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var result = json(response).path("data");
        assertThat(result.path("mode").asText()).isEqualTo("care");
        assertThat(result.path("answer").asText()).contains("bao bì gốc", "mã lô");
        assertThat(result.at("/sources/0/sourceUrl").asText()).isEqualTo(
                "https://www.fda.gov/animal-veterinary/animal-health-literacy/proper-storage-pet-food-treats");
    }
}

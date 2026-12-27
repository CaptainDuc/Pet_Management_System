package com.petcare.platform.ai.service;

import com.petcare.platform.integration.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.*;

class RecommendationStudyIntegrationTest extends IntegrationTestBase {
    private static final String PATH = "/api/v1/ai/recommendations/study";

    private Map<String,Object> answer(String reason, boolean explained) {
        return Map.of("choice", explained ? 1 : 0, "reason", explained ? reason : "UNSURE",
                "clarity", explained ? 4 : 2, "satisfaction", explained ? 3 : 1);
    }

    @Test void controlledSyntheticPairsNeverAffectLearningOrBookings() {
        var owner = newUser("OWNER").token();
        var summary = PATH + "/summary";
        assertThat(send(GET, PATH, null, null).getStatusCode().value()).isEqualTo(401);
        assertThat(send(GET, PATH, owner, null).getStatusCode().value()).isEqualTo(403);
        assertThat(json(send(GET, summary, owner, null)).path("data").size()).isZero();
        String last = null;
        for (int i=0; i<20; i++) {
            last = newUser("CUSTOMER").token();
            var initial = json(send(GET, PATH, last, null)).path("data");
            assertThat(initial.path("submitted").asBoolean()).isFalse();
            int arm = initial.path("arm").asInt(-1);
            assertThat(arm).isBetween(0, 3);
            var body = Map.of("consent",true,"protocol",1,"arm",arm,
                    "price",answer("PRICE",arm < 2),"time",answer("TIME",arm >= 2));
            if (i == 0) {
                for (var bad : Map.of("arm", (arm+1)%4, "consent", false, "protocol", 0, "customerId", "other",
                        "time", Map.of("choice",3,"clarity",6,"satisfaction",0,"reason","TIME")).entrySet()) {
                    var invalid = new java.util.HashMap<String,Object>(body);
                    invalid.put(bad.getKey(),bad.getValue());
                    assertThat(send(POST, PATH, last, invalid).getStatusCode().value())
                            .isEqualTo(bad.getKey().equals("arm") ? 409 : 400);
                }
            }
            var saved = send(POST, PATH, last, body);
            assertThat(saved.getStatusCode().value()).as(saved.getBody()).isEqualTo(200);
            assertThat(json(saved).at("/data/submitted").asBoolean()).isTrue();
            assertThat(send(POST, PATH, last, body).getStatusCode().value()).isEqualTo(409);
        }
        assertThat(send(GET, summary, last, null).getStatusCode().value()).isEqualTo(403);
        var report = json(send(GET, summary, owner, null)).path("data");
        assertThat(report).hasSize(2);
        assertThat(report.toString()).doesNotContain("customer","petId","submittedAt");
        for (int i=0; i<2; i++) {
            var row = report.get(i);
            assertThat(row.path("participants").asInt()).isEqualTo(20);
            assertThat(row.path("explained").asBoolean()).isEqualTo(i==1);
            assertThat(row.path("understoodPercent").asDouble()).isEqualTo(i*100);
            assertThat(row.path("firstChoicePercent").asDouble()).isEqualTo(i*100);
            assertThat(row.path("declinedPercent").asDouble()).isEqualTo((1-i)*100);
            assertThat(row.path("clarity").asDouble()).isEqualTo(2+i*2);
            assertThat(row.path("satisfaction").asDouble()).isEqualTo(1+i*2);
        }
        assertThat(send(DELETE, PATH, last, null).getStatusCode().value()).isEqualTo(200);
        assertThat(json(send(GET, PATH, last, null)).at("/data/submitted").asBoolean()).isFalse();
        assertThat(json(send(GET, summary, owner, null)).at("/data/0/participants").asInt()).isEqualTo(19);
        for (var table : new String[]{"recommendation_feedback","recommendation_preferences","recommendation_requests","bookings"})
            assertThat(jdbc.queryForObject("select count(*) from " + table,Integer.class)).isZero();
    }
}

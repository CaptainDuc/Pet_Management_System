package com.petcare.platform.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.junit.jupiter.api.AfterAll;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import java.nio.file.Path;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class RecommendationTest extends IntegrationTestBase {
    private static final GenericContainer<?> ENGINE = new GenericContainer<>(new ImageFromDockerfile()
            .withFileFromPath(".", Path.of("../../ai/recommendation").toAbsolutePath().normalize()))
            .withEnv("INTERNAL_API_KEY", "recommendation-test-key")
            .withExposedPorts(8004).waitingFor(Wait.forHttp("/health"));
    static { ENGINE.start(); }

    @DynamicPropertySource
    static void engineProperties(DynamicPropertyRegistry properties) {
        properties.add("app.ai.recommendation-url", () -> "http://" + ENGINE.getHost() + ":" + ENGINE.getMappedPort(8004));
        properties.add("app.internal.api-key", () -> "recommendation-test-key");
    }

    @AfterAll static void stopEngine() { ENGINE.stop(); }

    @Test void recommendationsUseLivePythonServiceRespectOwnershipAndDoNotCreateBookings() throws Exception {
        var direct = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://" + ENGINE.getHost()
                        + ":" + ENGINE.getMappedPort(8004) + "/recommend"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(direct.statusCode()).isEqualTo(401);
        var admin = newUser("ADMIN");
        var customer = newUser("CUSTOMER");
        var stranger = newUser("CUSTOMER");
        var pet = createPet(customer.token());
        var bath = idOf(send(HttpMethod.POST, "/api/v1/services", admin.token(),
                Map.of("name", "Tắm recommendation", "basePrice", 150000, "durationMinutes", 45)));
        var nails = idOf(send(HttpMethod.POST, "/api/v1/services", admin.token(),
                Map.of("name", "Móng recommendation", "basePrice", 50000, "durationMinutes", 15)));
        var category = idOf(send(HttpMethod.POST, "/api/v1/services/categories", admin.token(),
                Map.of("name", "Combo recommendation")));
        var combo = idOf(send(HttpMethod.POST, "/api/v1/services", admin.token(),
                Map.of("name", "Combo recommendation", "categoryId", category, "basePrice", 180000,
                        "durationMinutes", 45, "includedServiceIds", List.of(bath, nails))));
        var body = Map.of("petId", pet, "serviceIds", List.of(bath, nails), "budget", 180000, "maxDurationMinutes", 45);
        String path = "/api/v1/ai/recommendations";
        assertThat(send(HttpMethod.POST, path, null, body).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(send(HttpMethod.GET, path + "/options", null, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(send(HttpMethod.POST, path, admin.token(), body).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(send(HttpMethod.POST, path, stranger.token(), body).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(send(HttpMethod.POST, path, customer.token(), Map.of("petId", pet, "serviceIds", List.of(), "budget", -1))
                .getStatusCode().is4xxClientError()).isTrue();
        assertThat(send(HttpMethod.POST, path, customer.token(), Map.of("petId", pet, "serviceIds", List.of(bath, bath)))
                .getStatusCode().is4xxClientError()).isTrue();

        var response = send(HttpMethod.POST, path, customer.token(), body);
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        var data = json(response).path("data");
        assertThat(data.path("modelVersion").asText()).isEqualTo("knowledge-based-v1");
        assertThat(data.path("recommendations")).hasSize(1);
        var best = data.path("recommendations").get(0);
        assertThat(best.path("serviceIds").get(0).asText()).isEqualTo(combo.toString());
        assertThat(best.path("totalPrice").asInt()).isEqualTo(180000);
        assertThat(best.path("savings").asInt()).isEqualTo(20000);
        assertThat(best.path("durationMinutes").asInt()).isEqualTo(45);
        assertThat(jdbc.queryForObject("select count(*) from bookings where customer_id=?", Long.class, customer.id())).isZero();

        jdbc.update("update services set base_price=190000 where id=?", combo);
        var updated = json(send(HttpMethod.POST, path, customer.token(), body)).path("data");
        assertThat(updated.path("recommendations")).isEmpty();
        assertThat(updated.path("message").asText()).contains("tăng ngân sách");
        jdbc.update("update pets set weight=4,allergies='cá, bò' where id=?",pet);
        var groups = jdbc.queryForList("select id from product_categories where code in ('FOOD','CLOTHING')",UUID.class);
        var shop = Map.of("petId",pet,"budget",128000,"categoryIds",groups);
        assertThat(send(HttpMethod.POST,path+"/products",stranger.token(),shop).getStatusCode().value()).isEqualTo(404);
        var plans = send(HttpMethod.POST,path+"/products",customer.token(),shop);
        assertThat(plans.getStatusCode().value()).as(plans.getBody()).isEqualTo(200);
        assertThat(json(plans).at("/data/recommendations")).hasSize(3);
        assertThat(json(plans).at("/data/recommendations/0/totalPrice").asInt()).isEqualTo(128000);
        assertThat(json(plans).at("/data/recommendations/0/reasons").toString())
                .contains("Size M", "lọc theo nhãn dị ứng").doesNotContain("cá, bò");
        UUID clothing = jdbc.queryForObject("select id from product_categories where code='CLOTHING'",UUID.class);
        UUID hoodie = jdbc.queryForObject("select id from product_variants where sku='CL04-M'",UUID.class);
        jdbc.update("update product_variants set is_available=false where id=?",hoodie);
        try {
            var apparel = send(HttpMethod.POST,path+"/products",customer.token(),
                    Map.of("petId",pet,"budget",139000,"categoryIds",List.of(clothing)));
            assertThat(json(apparel).at("/data/recommendations/0/variantIds/0").asText()).isEqualTo(hoodie.toString());
        } finally {
            jdbc.update("update product_variants set is_available=true where id=?",hoodie);
        }
        ENGINE.stop();
        assertThat(send(HttpMethod.POST, path, customer.token(), body).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}

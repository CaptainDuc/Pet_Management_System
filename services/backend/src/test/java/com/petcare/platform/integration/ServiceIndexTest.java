package com.petcare.platform.integration;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sun.net.httpserver.HttpServer;
import com.petcare.platform.ai.service.AgentClient;
import com.petcare.platform.ai.service.RecommendationClient;
import com.petcare.platform.common.exception.BusinessException;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.http.HttpMethod.*;
import static org.mockito.Mockito.*;

class ServiceIndexTest extends IntegrationTestBase {
    @MockBean AgentClient agent;
    @MockBean RecommendationClient engine;
    private static HttpServer rag;
    private static volatile Map<String,String> documents = Map.of();

    @DynamicPropertySource
    static void ragEndpoint(DynamicPropertyRegistry properties) throws Exception {
        rag = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        rag.createContext("/internal/services/", exchange -> {
            Object response;
            if (exchange.getRequestURI().getPath().endsWith("/sync")) {
                documents = MAPPER.readValue(exchange.getRequestBody(), new TypeReference<Map<String,String>>() {});
                response = Map.of("pending", 0);
            } else {
                var hits = new ArrayList<Map<String,Object>>();
                for (var item : documents.entrySet()) {
                    if (!item.getValue().startsWith("Silky")) continue;
                    try {
                        var hash = MessageDigest.getInstance("SHA-256").digest(item.getValue().getBytes(UTF_8));
                        hits.add(Map.of("id", item.getKey(), "hash", HexFormat.of().formatHex(hash), "score", .88));
                    } catch (java.security.NoSuchAlgorithmException e) { throw new AssertionError(e); }
                }
                response = hits;
            }
            var bytes = MAPPER.writeValueAsBytes(response);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        rag.start();
        properties.add("app.ai.agent-enabled", () -> true);
        properties.add("app.ai.index-queue", () -> "petcare.catalog.index.test");
        properties.add("app.ai.rag-url", () -> "http://127.0.0.1:" + rag.getAddress().getPort());
    }

    @AfterAll static void closeServer() { rag.stop(0); }

    @Test void committedChangesReachRagAndChatThroughRabbit() {
        var admin = newUser("ADMIN").token();
        var customer = newUser("CUSTOMER").token();
        createPet(customer);
        var path = "/api/v1/services";
        var body = Map.of("name", "Silky", "description", "Dưỡng lông mềm mượt", "basePrice", 150000, "durationMinutes", 30);
        var id = idOf(send(POST, path, admin, body)).toString();
        try {
            await().until(() -> documents.containsKey(id));
            var query = Map.of("question", "Bé bị khô xơ");
            assertThat(send(POST, path + "/management/search", customer, query).getStatusCode().value()).isEqualTo(403);
            assertThat(send(POST, path + "/management/search", admin, query).getBody()).contains(id);
            var reply = send(POST, "/api/v1/ai/booking-chat", customer, Map.of("action","MESSAGE",
                    "message","Shop có dịch vụ nào cho bé bị khô xơ?", "requestId",UUID.randomUUID().toString()));
            assertThat(reply.getBody()).contains("Silky","search_services_semantic","Dưỡng lông mềm mượt");
            var tips = send(POST, "/api/v1/ai/tips", customer, Map.of("question","Shop có dịch vụ nào cho bé bị khô xơ?"));
            assertThat(tips.getBody()).contains("Silky", "Dưỡng lông mềm mượt");
            when(engine.recommend(any())).thenThrow(new BusinessException("Engine reached"));
            var recommendation = send(POST, "/api/v1/ai/booking-chat", customer, Map.of("action","MESSAGE",
                    "message","Gợi ý dịch vụ cho bé lông khô xơ dưới 300k", "requestId",UUID.randomUUID().toString()));
            assertThat(recommendation.getBody()).contains("recommend_services", "search_services_semantic");
            verify(engine).recommend(argThat(req -> req.serviceIds().equals(List.of(UUID.fromString(id)))
                    && req.budget().intValueExact() == 300000));
            when(agent.step(anyList(), anyMap(), anyLong())).thenReturn(MAPPER.valueToTree(
                    Map.of("role","assistant","content","Bạn có thể tham khảo Silky.")));
            var chat = send(POST, "/api/v1/ai/booking-chat", customer, Map.of("action","MESSAGE",
                    "message","Muốn làm đẹp và dưỡng lông cho bé", "requestId",UUID.randomUUID().toString()));
            assertThat(chat.getBody()).contains("search_services_semantic", "agent_step");
            verify(agent).step(anyList(), argThat(ctx -> ctx.get("serviceMatches").toString().contains("Silky")), anyLong());
            assertThat(send(PUT, path + "/" + id, admin, Map.of("name","Silky Plus","description","Dưỡng ẩm",
                    "basePrice",170000,"durationMinutes",45)).getStatusCode().value()).isEqualTo(200);
            await().until(() -> documents.getOrDefault(id,"").contains("Dưỡng ẩm"));
            assertThat(send(POST, path + "/management/search", admin, query).getBody()).contains("Silky Plus","170000");
            assertThat(send(DELETE, path + "/" + id, admin, null).getStatusCode().value()).isEqualTo(200);
            assertThat(send(POST, path + "/management/search", admin, query).getBody()).doesNotContain(id);
            await().until(() -> !documents.containsKey(id));
        } finally {
            jdbc.update("update services set is_active=false where id=?", UUID.fromString(id));
        }
    }
}

package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
public class AgentClient {
    private final ObjectMapper json;
    private final URI endpoint;
    private final String key;
    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).build();

    public AgentClient(ObjectMapper json, @Value("${app.ai.agent-url:http://localhost:8001}") String url,
                       @Value("${app.internal.api-key:petcare_internal_dev_key}") String key) {
        this.json = json; this.endpoint = URI.create(url.replaceAll("/$", "") + "/step"); this.key = key;
    }

    public JsonNode step(List<Map<String, Object>> messages, Map<String, Object> context, long deadline) {
        long remaining = (deadline - System.nanoTime()) / 1_000_000;
        if (remaining < 250) throw unavailable();
        try {
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofMillis(Math.min(14000, remaining)))
                    .header("Content-Type", "application/json").header("X-Internal-Key", key)
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("messages", messages, "context", context))))
                    .build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200 || response.body().length() > 100000) throw unavailable();
            JsonNode result = json.readTree(response.body());
            if (result == null || !result.path("assistant").isObject()) throw unavailable();
            return result.get("assistant");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt(); throw unavailable();
        } catch (java.io.IOException | IllegalArgumentException error) { throw unavailable(); }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Trợ lý AI đang bận. Bạn gửi lại yêu cầu hoặc đặt lịch bằng biểu mẫu dịch vụ nhé.");
    }
}

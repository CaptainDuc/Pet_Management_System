package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PublicCareCacheTest {
    @Test void onlySourcedPublicAnswersAreReusedPerSpeciesAndRedisIsOptional() throws Exception {
        var redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        var cache = new HashMap<String, String>();
        when(values.get(anyString())).thenAnswer(call -> cache.get(call.getArgument(0, String.class)));
        doAnswer(call -> cache.put(call.getArgument(0), call.getArgument(1)))
                .when(values).set(anyString(), anyString(), eq(Duration.ofMinutes(10)));
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var json = new ObjectMapper();
        var calls = new AtomicInteger();
        server.createContext("/query", exchange -> {
            int index = calls.incrementAndGet();
            byte[] data = json.writeValueAsBytes(Map.of("answer", "passage " + index,
                    "provider", "groq_catalog_rerank", "sources", index == 1 ? List.of() : List.of(Map.of("sourceUrl", "https://example.org"))));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, data.length);
            try (var out = exchange.getResponseBody()) { out.write(data); }
        });
        server.start();
        try {
            var ai = new AiService("http://127.0.0.1:" + server.getAddress().getPort(), redis, json, mock(ServiceSearch.class));
            String question = "Cách bảo quản thức ăn?";
            ai.askPublicCare(question, "cat");
            assertThat(cache).isEmpty();
            var answer = ai.askPublicCare(question, "cat");
            assertThat(ai.askPublicCare(question, "cat")).isEqualTo(answer);
            assertThat(calls.get()).isEqualTo(2);
            assertThat(ai.askPublicCare(question, "dog")).isNotEqualTo(answer);
            assertThat(cache.toString()).doesNotContain(question);
            when(redis.opsForValue()).thenThrow(new IllegalStateException());
            assertThat(ai.askPublicCare(question, "cat")).containsEntry("answer", "passage 4");
        } finally {
            server.stop(0);
        }
    }
}

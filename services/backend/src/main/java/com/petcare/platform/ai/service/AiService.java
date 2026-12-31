package com.petcare.platform.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Slf4j
@Service
public class AiService {

    private final RestClient restClient;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final ServiceSearch services;

    public AiService(@Value("${app.ai.rag-url:http://localhost:8002}") String ragUrl,
                     StringRedisTemplate redis, ObjectMapper json, ServiceSearch services) {
        this.services = services;
        this.redis = redis;
        this.json = json;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(15_000);
        this.restClient = RestClient.builder()
                .baseUrl(ragUrl)
                .requestFactory(factory)
                .build();
    }

    public Map<String, Object> askApprovedClinicFaq(String question) {
        return callRag(question, "clinic_faq", null);
    }

    public List<ServiceSearch.Match> serviceKnowledge(String question) {
        return services.search(question);
    }

    public Map<String, Object> askPublicCare(String question, String species) {
        // Only public catalogue passages can be shared. Never cache personal chat or live slots.
        String key;
        try {
            var input = (Objects.toString(species, "") + "\n" + question.strip()).getBytes(StandardCharsets.UTF_8);
            key = "petcare:public-care:v1:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                Map<String, Object> entry = json.readValue(cached, new TypeReference<>() {});
                if (cacheable(entry)) return entry;
            }
        } catch (Exception error) {
            log.debug("Public care cache unavailable ({})", error.getClass().getSimpleName());
            return callRag(question, "pet_care", species);
        }
        var result = callRag(question, "pet_care", species);
        if (cacheable(result)) {
            try {
                redis.opsForValue().set(key, json.writeValueAsString(result), Duration.ofMinutes(10));
            } catch (Exception error) {
                log.debug("Cannot cache public care answer ({})", error.getClass().getSimpleName());
            }
        }
        return result;
    }

    private static boolean cacheable(Map<String, Object> value) {
        return value != null && value.get("provider") instanceof String provider
                && List.of("catalog_exact", "catalog_alias", "groq_catalog_rerank").contains(provider)
                && value.get("answer") instanceof String text && !text.isBlank()
                && value.get("sources") instanceof List<?> sources && !sources.isEmpty();
    }

    private Map<String, Object> callRag(String question, String category, String species) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("question", question);
        body.put("role", "customer");
        body.put("category", category);
        if (species != null) {
            String code = species.toLowerCase(Locale.ROOT);
            if (code.equals("dog") || code.equals("cat")) body.put("species", code);
        }

        try {
            Map<String, Object> response = restClient.post()
                    .uri("/query")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});

            if (response == null) {
                throw new IllegalStateException("RAG service returned an empty body");
            }
            return response;
        } catch (Exception error) {
            log.warn("RAG query failed ({})", error.getClass().getSimpleName());
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("answer", "Xin lỗi, hệ thống tư vấn đang bận. Bạn thử lại sau ít phút, "
                    + "hoặc đưa thú cưng đến bác sĩ thú y nếu tình trạng khẩn cấp.");
            fallback.put("status", "error");
            return fallback;
        }
    }
}

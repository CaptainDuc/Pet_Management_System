package com.petcare.platform.ai.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
public class AiService {

    private final RestClient restClient;

    public AiService(@Value("${app.ai.rag-url:http://localhost:8002}") String ragUrl) {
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

    public Map<String, Object> askPublicCare(String question, String species) {
        return callRag(question, "pet_care", species);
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

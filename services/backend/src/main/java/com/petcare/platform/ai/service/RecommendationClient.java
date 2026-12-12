package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.Recommendation.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Component
public class RecommendationClient {
    private final RestClient client;

    public RecommendationClient(@Value("${app.ai.recommendation-url:http://localhost:8004}") String url,
                                @Value("${app.internal.api-key:petcare_internal_dev_key}") String key) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);
        client = RestClient.builder().baseUrl(url).requestFactory(factory)
                .defaultHeader("X-Internal-Key", key).build();
    }

    public EngineResponse recommend(EngineRequest request) {
        return call("/recommend",request,EngineResponse.class);
    }

    public ProductRecommendationService.Result products(ProductRecommendationService.Input request) {
        return call("/recommend-products",request,ProductRecommendationService.Result.class);
    }

    private <T> T call(String path, Object request, Class<T> type) {
        try {
            var response = client.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                    .body(request).retrieve().body(type);
            if (response == null) throw unavailable();
            return response;
        } catch (RestClientException error) {
            log.warn("Recommendation service unavailable ({})", error.getClass().getSimpleName());
            throw unavailable();
        }
    }

    static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Dịch vụ gợi ý đang bận. Bạn vui lòng thử lại sau.");
    }
}

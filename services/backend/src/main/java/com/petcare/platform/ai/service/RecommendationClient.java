package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.petcare.platform.ai.domain.RecommendationTracking.ModelVersion;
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

import java.io.IOException;
import java.math.BigDecimal;

@Slf4j
@Component
public class RecommendationClient {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS,
                    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS).build();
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
        Object body = request;
        if (request.budget() != null && request.budget().stripTrailingZeros().scale() > 2) {
            // FastAPI V1 accepts Decimal strings. Its default JSON parser would round long fractions to a float.
            ObjectNode exact = JSON.valueToTree(request);
            body = exact.put("budget", request.budget().toString());
        }
        return decode(request, call("/recommend", body, byte[].class));
    }

    static EngineResponse decode(EngineRequest request, byte[] response) {
        try {
            var version = ModelVersion.fromDbValue(request.modelVersion());
            var field = version == ModelVersion.ADAPTIVE_V2 ? "options" : "recommendations";
            if (!(JSON.readTree(response) instanceof ObjectNode root)
                    || !request.modelVersion().equals(root.path("modelVersion").textValue())
                    || !root.path(field).isArray() || root.has("plans")) throw unavailable();
            // The other version's field, even when null, remains unknown to the strict reader.
            root.set("plans", root.remove(field));
            var reader = JSON.readerFor(EngineResponse.class);
            if (request.includeDiagnostics()) {
                reader = reader.with(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES);
                for (var plan : root.path("plans")) {
                    decimalString(plan, "rawScore");
                    var features = plan.path("features");
                    decimalString(features, "price");
                    decimalString(features, "duration");
                    decimalString(features, "history");
                }
            }
            return reader.readValue(root);
        } catch (IOException | IllegalArgumentException ex) {
            throw unavailable();
        }
    }

    private static void decimalString(JsonNode parent, String name) {
        String text = parent.path(name).textValue();
        if (text == null || text.length() > 128) throw unavailable();
        ((ObjectNode) parent).put(name, new BigDecimal(text));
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

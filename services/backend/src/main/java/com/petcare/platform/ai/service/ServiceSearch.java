package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.*;
import java.util.stream.Collectors;

@Service
@Slf4j
public class ServiceSearch {
    private final CareServiceRepository services;
    private final RestClient rag;
    private final double minimum;

    public ServiceSearch(CareServiceRepository services, @Value("${app.ai.rag-url:http://localhost:8002}") String url,
                         @Value("${app.internal.api-key:petcare_internal_dev_key}") String key,
                         @Value("${app.ai.service-min-score:0.60}") double minimum) {
        this.services = services;
        this.minimum = minimum;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1200);
        factory.setReadTimeout(5500);
        rag = RestClient.builder().baseUrl(url + "/internal/services")
                .defaultHeader("X-Internal-Key", key).requestFactory(factory).build();
    }

    record Hit(UUID id, String hash, double score) {}

    static boolean relevant(String question) {
        // Keep lồng (cage) distinct from lông (coat), hỏi from hôi and rồi from rối.
        var q = BookingChatLanguage.fold(question.replaceAll("(?iuU)\\b(lồng|hỏi|rồi|tầm)\\b", " "));
        return q.matches("(?s).*\\b(dich vu|goi y|tu van|spa|grooming|lam dep|thom tho|hoi|long|mong|tam|cham soc|ve sinh|roi|cat tia|mem muot|kho xo|tao kieu)\\b.*")
                && !q.matches("(?s).*\\b(lich su|gio trong|gio mo cua|mua|co ban|shop ban|san pham|thuc an|sua tam|thuoc)\\b.*")
                && !CareIntentClassifier.asksRoutineAdvice(question);
    }

    static boolean confident(List<Match> results) {
        return !results.isEmpty() && results.getFirst().score() >= 0.68
                && (results.size() == 1 || results.getFirst().score() - results.get(1).score() >= 0.035);
    }
    public record Match(UUID id, String name, String description, java.math.BigDecimal price,
                        int durationMinutes, List<UUID> components, double score) {
        public List<UUID> needs() { return components.isEmpty() ? List.of(id) : components; }
        String answer() {
            return name + " — " + String.format(Locale.forLanguageTag("vi-VN"), "%,.0f", price)
                    + " đ, " + durationMinutes + " phút. " + description;
        }
    }

    private Map<UUID, CareService> catalog() {
        return services.searchableCatalog().stream().filter(RecommendationService::bookable)
                .collect(Collectors.toMap(CareService::getId, s -> s));
    }

    // Prices and durations are always read from the current catalogue, never embedded.
    static Map<UUID, String> documents(Map<UUID, CareService> catalog) {
        var result = new TreeMap<UUID, String>();
        for (var s : catalog.values()) {
            if (!catalog.keySet().containsAll(s.getIncludedServiceIds())) continue;
            String parts = s.getIncludedServiceIds().stream().sorted().map(catalog::get)
                    .map(CareService::getName).collect(Collectors.joining(", "));
            result.put(s.getId(), (s.getName() + "\n" + Objects.toString(s.getDescription(), "")
                    + "\n" + parts).strip());
        }
        return result;
    }

    static String hash(String text) {
        return HexFormat.of().formatHex(RecommendationRequestIdentity.sha256(text));
    }

    @RabbitListener(bindings = @QueueBinding(
            value = @org.springframework.amqp.rabbit.annotation.Queue(value = "${app.ai.index-queue:petcare.catalog.index}", durable = "true"),
            exchange = @Exchange(value = "petcare.catalog", type = "topic"), key = "service.*"))
    public void changed(org.springframework.amqp.core.Message ignored) {
        reconcile();
    }

    // A replay always reads current state. The periodic pass also bootstraps a fresh RAG database.
    @Scheduled(initialDelay = 5000, fixedDelay = 60000)
    public synchronized void reconcile() {
        try {
            var result = rag.post().uri("/sync").body(documents(catalog())).retrieve().body(Map.class);
            if (result != null && !Integer.valueOf(0).equals(result.get("pending")))
                log.warn("Service embeddings pending: {}", result.get("pending"));
        } catch (Exception ex) {
            log.warn("Service sync deferred until reconciliation ({})", ex.getClass().getSimpleName());
        }
    }

    public Map<UUID, String> status() {
        var docs = documents(catalog());
        try {
            var indexed = rag.get().uri("/status").retrieve()
                    .body(new ParameterizedTypeReference<Map<UUID,String>>() {});
            docs.replaceAll((key, doc) -> hash(doc).equals(indexed.get(key)) ? "ready" : "pending");
        } catch (Exception ex) {
            docs.replaceAll((key, doc) -> "offline");
        }
        return docs;
    }

    public List<Match> search(String question) {
        try {
            return preview(question);
        } catch (org.springframework.web.server.ResponseStatusException ex) {
            log.warn("Semantic search unavailable ({})", ex.getClass().getSimpleName());
            return List.of();
        }
    }

    public List<Match> preview(String question) {
        try {
            var hits = rag.post().uri("/search").body(Map.of("question", question)).retrieve()
                    .body(new ParameterizedTypeReference<List<Hit>>() {});
            return validated(hits, catalog(), minimum);
        } catch (org.springframework.web.client.RestClientException ex) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "Tìm kiếm AI đang bận. Vui lòng thử lại.", ex);
        }
    }

    static List<Match> validated(List<Hit> hits, Map<UUID, CareService> catalog, double minimum) {
        var docs = documents(catalog);
        var matches = new ArrayList<Match>();
        for (var hit : hits) {
            var text = docs.get(hit.id());
            if (text == null || !hash(text).equals(hit.hash()) || !(hit.score() >= minimum)) continue;
            var s = catalog.get(hit.id());
            matches.add(new Match(s.getId(), s.getName(), Objects.toString(s.getDescription(), ""),
                    s.getBasePrice(), s.getDurationMinutes(), s.getIncludedServiceIds().stream().sorted().toList(), hit.score()));
        }
        return matches;
    }
}

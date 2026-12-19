package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking;
import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.ai.service.RecommendationTrackingService.Plan;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.*;
import java.util.stream.Collectors;

import static com.petcare.platform.ai.domain.RecommendationTracking.ModelVersion.ADAPTIVE_V2;
import static com.petcare.platform.ai.service.RecommendationClient.unavailable;
import static java.math.BigDecimal.*;
import static java.math.MathContext.DECIMAL128;
import static java.math.RoundingMode.HALF_EVEN;
import static java.math.RoundingMode.HALF_UP;

/** Verify Python's top three against the complete eligible pool. Never serve a local fallback. */
final class RecommendationValidator {
    private static final BigDecimal BASE = valueOf(40);
    private static final BigDecimal SCALE = valueOf(60);
    private static final MathContext V1 = new MathContext(28, HALF_EVEN);
    private static final Comparator<CatalogItem> BY_ID = Comparator.comparing(s -> s.id().toString());

    private RecommendationValidator() {}

    private record Candidate(List<CatalogItem> services, BigDecimal price, int minutes, List<String> familiar) {
        String key() {
            return services.stream().map(s -> s.id().toString()).collect(Collectors.joining(","));
        }
    }

    private record Evaluation(Candidate candidate, Features features, BigDecimal raw, BigDecimal score,
                              Scores components) {}

    static List<Plan> validate(EngineRequest request, Weights weights, EngineResponse response) {
        if (response == null || !request.modelVersion().equals(response.modelVersion()) || response.plans() == null
                || response.message() == null || response.message().isBlank() || response.message().contains("\0")
                || response.diagnostics() == null) throw unavailable();
        var catalog = request.catalog().stream().collect(Collectors.toMap(CatalogItem::id, s -> s));
        var needs = request.serviceIds().stream().map(catalog::get).toList();
        if (conflicts(needs, catalog)) throw unavailable();
        var baseline = candidate(needs, request.historyServiceIds());
        equal(baseline.price(), response.baselinePrice());
        if (baseline.minutes() != response.baselineDurationMinutes()) throw unavailable();

        var pool = new ArrayList<Candidate>();
        add(pool, baseline, request);
        // A combo has its own unique ID. Only uncovered standalone needs may accompany it.
        for (var combo : request.catalog()) {
            var included = combo.includedServiceIds();
            if (included.isEmpty() || included.stream().anyMatch(id ->
                    !catalog.containsKey(id) || !catalog.get(id).includedServiceIds().isEmpty())) continue;
            var uncovered = needs.stream().filter(s -> !included.contains(s.id())
                    && !combo.coveredServiceIds().contains(s.id())).toList();
            if (uncovered.size() == needs.size()) continue;
            var plan = new ArrayList<>(uncovered);
            plan.add(combo);
            if (!conflicts(plan, catalog)) add(pool, candidate(plan, request.historyServiceIds()), request);
        }

        var diagnostics = response.diagnostics();
        if (pool.size() != response.candidateCount() || response.plans().size() != Math.min(3, pool.size()))
            throw unavailable();
        if (pool.isEmpty()) {
            if (diagnostics.minPrice() != null || diagnostics.minDurationMinutes() != null) throw unavailable();
            return List.of();
        }
        var minPrice = pool.stream().map(Candidate::price).min(BigDecimal::compareTo).orElseThrow();
        int minMinutes = pool.stream().mapToInt(Candidate::minutes).min().orElseThrow();
        equal(minPrice, diagnostics.minPrice());
        if (!Objects.equals(minMinutes, diagnostics.minDurationMinutes())) throw unavailable();

        boolean adaptive = ADAPTIVE_V2.dbValue().equals(request.modelVersion());
        var order = Comparator.<Evaluation, BigDecimal>comparing(adaptive ? Evaluation::raw : Evaluation::score, Comparator.reverseOrder())
                .thenComparing(e -> e.candidate.price).thenComparingInt(e -> e.candidate.minutes)
                .thenComparing(e -> e.candidate.key());
        var expected = pool.stream().map(c -> evaluate(c, minPrice, minMinutes, weights, adaptive))
                .sorted(order).limit(3).toList();
        var verified = new ArrayList<Plan>();
        for (int i = 0; i < expected.size(); i++) {
            var e = expected.get(i);
            var option = response.plans().get(i);
            var savings = baseline.price.subtract(e.candidate.price).max(ZERO);
            var reasons = reasons(e.candidate, needs.size(), savings, minPrice, minMinutes);
            var extras = extras(e.candidate, request.serviceIds(), catalog);
            verified.add(check(option, e, savings, reasons, extras, catalog));
        }
        return List.copyOf(verified);
    }

    static boolean conflicts(List<CatalogItem> items, Map<UUID, CatalogItem> catalog) {
        var work = new HashSet<UUID>();
        var excluded = new HashSet<UUID>();
        for (var item : items) {
            var steps = item.includedServiceIds().isEmpty() ? Set.of(item.id()) : item.includedServiceIds();
            for (var id : steps) {
                var step = catalog.get(id);
                if (step == null || !step.includedServiceIds().isEmpty() || !work.add(id)) return true;
                excluded.addAll(step.conflictingServiceIds());
            }
            excluded.addAll(item.conflictingServiceIds());
        }
        return !Collections.disjoint(work, excluded);
    }

    private static Candidate candidate(List<CatalogItem> items, Set<UUID> history) {
        var services = items.stream().sorted(BY_ID).toList();
        return new Candidate(services, services.stream().map(CatalogItem::price).reduce(ZERO, BigDecimal::add),
                services.stream().mapToInt(CatalogItem::durationMinutes).sum(),
                services.stream().filter(s -> history.contains(s.id())).map(CatalogItem::name).toList());
    }

    private static void add(List<Candidate> pool, Candidate c, EngineRequest request) {
        if (c.minutes <= request.maxDurationMinutes()
                && (request.budget() == null || c.price.compareTo(request.budget()) <= 0)) pool.add(c);
    }

    private static Evaluation evaluate(Candidate c, BigDecimal minPrice, int minMinutes, Weights weights, boolean adaptive) {
        var p = c.price.signum() == 0 ? ONE : minPrice.divide(c.price, DECIMAL128);
        var t = valueOf(minMinutes).divide(valueOf(c.minutes), DECIMAL128);
        var h = valueOf(c.familiar.size()).divide(valueOf(c.services.size()), DECIMAL128);
        var price = weights.wPrice().multiply(p, DECIMAL128);
        var duration = weights.wDuration().multiply(t, DECIMAL128);
        var history = weights.wHistory().multiply(h, DECIMAL128);
        var raw = price.add(duration, DECIMAL128).add(history, DECIMAL128);
        BigDecimal score;
        if (adaptive) {
            raw = raw.min(ONE);
            score = display(BASE.add(SCALE.multiply(raw, DECIMAL128), DECIMAL128));
            price = display(SCALE.multiply(price, DECIMAL128));
            duration = display(SCALE.multiply(duration, DECIMAL128));
            history = display(SCALE.multiply(history, DECIMAL128));
        } else {
            // V1's diagnostic raw score is independent of the three rounded display components.
            price = c.price.signum() == 0 ? valueOf(35) : display(valueOf(35).multiply(minPrice).divide(c.price, V1));
            duration = display(valueOf(15L * minMinutes).divide(valueOf(c.minutes), V1));
            history = display(valueOf(10L * c.familiar.size()).divide(valueOf(c.services.size()), V1));
            score = BASE.add(price).add(duration).add(history);
        }
        return new Evaluation(c, new Features(p, t, h), raw, score,
                new Scores(BASE, price, duration, history));
    }

    private static BigDecimal display(BigDecimal value) {
        return value.setScale(2, HALF_UP);
    }

    private static void equal(BigDecimal expected, BigDecimal actual) {
        if (actual == null || expected.compareTo(actual) != 0) throw unavailable();
    }

    private static Plan check(EngineOption row, Evaluation e, BigDecimal savings, List<String> reasons,
                              List<String> extras, Map<UUID, CatalogItem> catalog) {
        var c = e.candidate;
        var items = c.services.stream().map(RecommendationService::item).toList();
        if (row == null || row.features() == null || row.scores() == null || row.durationMinutes() != c.minutes
                || !items.stream().map(Item::id).toList().equals(row.serviceIds())
                || row.items() == null || row.items().size() != items.size()
                || !reasons.equals(row.reasons()) || !extras.equals(row.extraServices())) throw unavailable();
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var actual = row.items().get(i);
            if (actual == null || !item.id().equals(actual.id()) || !item.name().equals(actual.name())
                    || item.durationMinutes() != actual.durationMinutes()) throw unavailable();
            equal(item.price(), actual.price());
        }
        equal(c.price, row.totalPrice());
        equal(savings, row.savings());
        equal(e.features.price(), row.features().price());
        equal(e.features.duration(), row.features().duration());
        equal(e.features.history(), row.features().history());
        equal(e.raw, row.rawScore());
        equal(e.score, row.score());
        var parts = row.scores();
        equal(BASE, parts.needs());
        equal(e.components.price(), parts.price());
        equal(e.components.duration(), parts.duration());
        equal(e.components.history(), parts.history());
        var components = JsonNodeFactory.instance.objectNode().put("needs", BASE).put("price", parts.price())
                .put("duration", parts.duration()).put("history", parts.history());
        var scores = new RecommendationTracking.Scores(row.features().price(), row.features().duration(), row.features().history(),
                row.rawScore(), row.score(), components);
        var performed = c.services.stream().flatMap(item -> item.includedServiceIds().isEmpty()
                ? java.util.stream.Stream.of(item.name())
                : item.includedServiceIds().stream().sorted().map(catalog::get).map(CatalogItem::name)).toList();
        return new Plan(items, row.totalPrice(), row.durationMinutes(), row.savings(), scores, reasons, extras, performed);
    }

    private static List<String> extras(Candidate c, List<UUID> wanted, Map<UUID, CatalogItem> catalog) {
        return c.services.stream().flatMap(s -> s.includedServiceIds().stream()).map(catalog::get)
                .filter(s -> !wanted.contains(s.id()) && Collections.disjoint(wanted, s.coveredServiceIds()))
                .map(CatalogItem::name).distinct().sorted().toList();
    }

    private static List<String> reasons(Candidate c, int count, BigDecimal savings, BigDecimal minPrice, int minMinutes) {
        var reasons = new ArrayList<String>();
        reasons.add("Đáp ứng đủ " + count + " nhu cầu đã chọn.");
        if (savings.signum() > 0) {
            var amount = new java.text.DecimalFormat("#,##0.##",
                    java.text.DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(savings);
            reasons.add("Tiết kiệm " + amount + " ₫ so với đặt riêng các nhu cầu đã chọn.");
        }
        if (c.price.compareTo(minPrice) == 0) reasons.add("Giá thấp nhất trong các phương án đang so sánh.");
        if (c.minutes == minMinutes) reasons.add("Thời lượng ngắn nhất trong các phương án đang so sánh.");
        if (!c.familiar.isEmpty()) reasons.add("Bé từng sử dụng: " + String.join(", ", c.familiar) + ".");
        return reasons;
    }
}

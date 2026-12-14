package com.petcare.platform.ai.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.Set;

public final class Recommendation {
    private Recommendation() {}

    public record Request(
            @NotNull UUID petId,
            @NotNull @Size(min = 1, max = 6) List<@NotNull UUID> serviceIds,
            @DecimalMin("0") @DecimalMax("1000000000") BigDecimal budget,
            @Min(15) @Max(210) Integer maxDurationMinutes) {}

    public record Item(UUID id, String name, BigDecimal price, int durationMinutes) {}
    public record CatalogItem(UUID id, String name, BigDecimal price, int durationMinutes,
                              Set<UUID> includedServiceIds, Set<UUID> coveredServiceIds) {}
    public record EngineRequest(List<UUID> serviceIds, List<CatalogItem> catalog, Set<UUID> historyServiceIds,
                                BigDecimal budget, int maxDurationMinutes) {}
    public record EngineResponse(String modelVersion, BigDecimal baselinePrice, int baselineDurationMinutes,
                                 int candidateCount, List<Option> recommendations, String message) {}
    public record Scores(double needs, double price, double duration, double history) {}
    public record Option(List<UUID> serviceIds, List<Item> items, BigDecimal totalPrice,
                         int durationMinutes, BigDecimal savings, double score,
                         Scores scores, List<String> reasons, List<String> extraServices) {}
    public record Response(String modelVersion, UUID petId, String petName, List<Item> needs,
                           BigDecimal baselinePrice, int baselineDurationMinutes,
                           BigDecimal budget, int maxDurationMinutes, int candidateCount,
                           List<Option> recommendations, String message) {}
}

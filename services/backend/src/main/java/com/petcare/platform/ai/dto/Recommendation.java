package com.petcare.platform.ai.dto;

import com.fasterxml.jackson.annotation.*;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationTracking.RankingMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class Recommendation {
    private Recommendation() {}

    public sealed interface ClosedRequest permits Request, EventRequest, FeedbackRequest, PreferenceUpdate, StudyResponse {}
    public enum StudyReason { PRICE, TIME, HISTORY, UNSURE }
    public record StudyAnswer(@NotNull @Min(0) @Max(2) Integer choice, @NotNull StudyReason reason,
                              @NotNull @Min(1) @Max(5) Integer clarity, @NotNull @Min(1) @Max(5) Integer satisfaction) {}
    public record StudyResponse(@NotNull @AssertTrue Boolean consent, @NotNull @Min(1) @Max(1) Integer protocol,
                                @NotNull @Min(0) @Max(3) Integer arm,
                                @NotNull @jakarta.validation.Valid StudyAnswer price,
                                @NotNull @jakarta.validation.Valid StudyAnswer time) implements ClosedRequest {}
    public enum PreferenceAction { PAUSE, RESUME, RESET }
    public record PreferenceUpdate(@NotNull PreferenceAction action, @NotNull @PositiveOrZero Long version,
                                   @NotNull @PositiveOrZero Long feedbackCount) implements ClosedRequest {}

    // Jackson otherwise accepts enum ordinals and coerces numbers to strings.
    public static class Text extends JsonDeserializer<String> {
        @Override public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_STRING)) throw JsonMappingException.from(parser, "Expected text");
            return parser.getText();
        }
    }

    public static class Reason extends JsonDeserializer<Criterion> {
        @Override public Criterion deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            try {
                if (!parser.hasToken(JsonToken.VALUE_STRING)) throw JsonMappingException.from(parser, "Expected text");
                return Criterion.valueOf(parser.getText());
            } catch (IllegalArgumentException invalid) {
                throw JsonMappingException.from(parser, "Invalid criterion");
            }
        }
    }

    public enum Scope { ALL, EXACT, SINGLES }
    public record Selection(Scope scope, @Size(max = 30) Set<@NotNull UUID> excludedServiceIds) {
        public static final Selection DEFAULT = new Selection(Scope.ALL, Set.of());
        public Selection {
            if (scope == null) scope = Scope.ALL;
            excludedServiceIds = excludedServiceIds == null ? Set.of() : Set.copyOf(excludedServiceIds);
        }
    }

    @Schema(name = "RecommendationRequest")
    public record Request(
            @NotNull UUID petId,
            @NotNull @Size(min = 1, max = 6) List<@NotNull UUID> serviceIds,
            @DecimalMin("0") @DecimalMax("1000000000") BigDecimal budget,
            @Min(15) @Max(210) Integer maxDurationMinutes,
            @JsonDeserialize(using = Text.class) String requestId,
            @JsonDeserialize(using = Reason.class) Criterion priority,
            @jakarta.validation.Valid Selection selection) implements ClosedRequest {
        public Request {
            if (selection == null) selection = Selection.DEFAULT;
        }
        public Request(UUID petId, List<UUID> serviceIds, BigDecimal budget, Integer maxDurationMinutes,
                       String requestId, Criterion priority) {
            this(petId, serviceIds, budget, maxDurationMinutes, requestId, priority, Selection.DEFAULT);
        }
        public Request(UUID petId, List<UUID> serviceIds, BigDecimal budget, Integer maxDurationMinutes) {
            this(petId, serviceIds, budget, maxDurationMinutes, null, null);
        }
    }

    @Schema(name = "RecommendationItem")
    public record Item(UUID id, String name, BigDecimal price, int durationMinutes) {}
    public record CatalogItem(UUID id, String name, BigDecimal price, int durationMinutes,
                              Set<UUID> includedServiceIds, Set<UUID> coveredServiceIds,
                              Set<UUID> conflictingServiceIds) {
        public CatalogItem(UUID id, String name, BigDecimal price, int minutes, Set<UUID> included, Set<UUID> covered) {
            this(id, name, price, minutes, included, covered, Set.of());
        }
    }
    public record EngineWeights(String price, String duration, String history) {}
    public record EngineRequest(List<UUID> serviceIds, List<CatalogItem> catalog, Set<UUID> historyServiceIds,
                                BigDecimal budget, int maxDurationMinutes, String modelVersion, boolean includeDiagnostics,
                                @JsonInclude(JsonInclude.Include.NON_NULL) EngineWeights weights) {}

    public record Diagnostics(BigDecimal minPrice, Integer minDurationMinutes) {}
    public record Features(BigDecimal price, BigDecimal duration, BigDecimal history) {}
    public record EngineOption(List<UUID> serviceIds, List<Item> items, BigDecimal totalPrice, int durationMinutes,
                               BigDecimal savings, BigDecimal score, Scores scores, List<String> reasons,
                               List<String> extraServices, BigDecimal rawScore, Features features) {}
    public record EngineResponse(String modelVersion, BigDecimal baselinePrice, int baselineDurationMinutes,
                                 int candidateCount, List<EngineOption> plans, String message, Diagnostics diagnostics) {}

    public record Scores(BigDecimal needs, BigDecimal price, BigDecimal duration, BigDecimal history) {
        public Scores(int needs, int price, int duration, int history) {
            this(BigDecimal.valueOf(needs), BigDecimal.valueOf(price), BigDecimal.valueOf(duration), BigDecimal.valueOf(history));
        }
    }
    @Schema(name = "RecommendationOption")
    public record Option(List<UUID> serviceIds, List<Item> items, BigDecimal totalPrice,
                         int durationMinutes, BigDecimal savings, BigDecimal score,
                         Scores scores, List<String> reasons, List<String> extraServices,
                         @JsonInclude(JsonInclude.Include.NON_NULL) UUID optionId) {
        public Option(List<UUID> ids, List<Item> items, BigDecimal price, int minutes, BigDecimal savings,
                      int score, Scores scores, List<String> reasons, List<String> extras) {
            this(ids, items, price, minutes, savings, BigDecimal.valueOf(score), scores, reasons, extras, null);
        }
    }
    @Schema(name = "RecommendationResponse")
    public record Response(String modelVersion, UUID petId, String petName, List<Item> needs,
                           BigDecimal baselinePrice, int baselineDurationMinutes,
                           BigDecimal budget, int maxDurationMinutes, int candidateCount,
                           List<Option> recommendations, String message,
                           @JsonInclude(JsonInclude.Include.NON_NULL) UUID recommendationId,
                           @JsonInclude(JsonInclude.Include.NON_NULL) RankingMode rankingMode,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Boolean priorityApplied,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Instant generatedAt) {
        public Response(String version, UUID petId, String name, List<Item> needs, BigDecimal baseline, int minutes,
                        BigDecimal budget, int limit, int count, List<Option> plans, String message) {
            this(version, petId, name, needs, baseline, minutes, budget, limit, count, plans, message, null, null, null, null);
        }
    }

    public enum EventType {
        DISPLAYED, SELECTED;

        @JsonCreator
        public static EventType from(JsonNode value) {
            return EventType.valueOf(value.asText());
        }
    }

    public record EventRequest(@NotNull UUID optionId, @NotNull EventType eventType) implements ClosedRequest {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EventResponse(UUID recommendationId, UUID optionId, EventType eventType, Instant recordedAt,
                                boolean duplicate, Instant feedbackDeadline, Boolean feedbackEligible) {}
    public record FeedbackRequest(@NotNull UUID optionId,
                                  @NotEmpty @JsonDeserialize(contentUsing = Reason.class)
                                  List<@NotNull Criterion> reasons) implements ClosedRequest {}
    public record FeedbackResponse(UUID recommendationId, UUID optionId, List<Criterion> reasons,
                                   long feedbackCount, boolean preferenceUpdated, boolean duplicate,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) LearningSummary learningSummary) {}

    public record LearningSummary(String petName, long previousRevision, long currentRevision,
                                  WeightChange price, WeightChange duration, WeightChange history) {}

    public record WeightChange(String before, String after, BigDecimal beforePercent, BigDecimal afterPercent,
                               BigDecimal deltaPoints) {}
}

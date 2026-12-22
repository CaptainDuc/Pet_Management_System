package com.petcare.platform.ai.dto;

import com.petcare.platform.booking.dto.BookingResponse;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class BookingChat {
    private BookingChat() {}
    @Schema(name = "BookingChatRequest")
    public record Request(UUID conversationId, Long revision,
                          @NotBlank @Size(max=80) String requestId,
                          @Size(max=2000) String message,
                          @NotBlank @Pattern(regexp="PROFILE_PICK|PROFILE_CHANGE|PROFILE_SAVE|PROFILE_CANCEL|PROFILE_EDIT|PROFILE_SKIP|PROFILE_BEGIN|START|FROM_CARE|MESSAGE|PET|SERVICE|EDIT_SERVICES|TOGGLE_SERVICE|DONE_SERVICES|SLOT|PLAN|CONFIRM") String action,
                          UUID choiceId, UUID draftId, @Size(max=100) List<@NotNull UUID> serviceIds,
                          @Size(max=2000) String previousQuestion, UUID recommendationId, UUID optionId) {}
    @Schema(name = "BookingChatChoice")
    public record Choice(UUID id, String label, String detail, String action, boolean selected, boolean included,
                         List<UUID> variantIds, Long productTotal,
                         @JsonInclude(JsonInclude.Include.NON_NULL) UUID recommendationId,
                         @JsonInclude(JsonInclude.Include.NON_NULL) UUID optionId,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String modelVersion,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Integer rank,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String personalizationReason,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Boolean feedbackEligible,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Availability availability) {
        public Choice(UUID id, String label, String detail, String action, boolean selected, boolean included,
                      List<UUID> variantIds, Long productTotal, UUID recommendationId, UUID optionId,
                      String modelVersion, Integer rank, String personalizationReason, Boolean feedbackEligible) {
            this(id,label,detail,action,selected,included,variantIds,productTotal,recommendationId,optionId,
                    modelVersion,rank,personalizationReason,feedbackEligible,null);
        }
        public Choice withAvailability(Availability value) {
            return new Choice(id,label,detail,action,selected,included,variantIds,productTotal,recommendationId,
                    optionId,modelVersion,rank,personalizationReason,feedbackEligible,value);
        }
        public Choice(UUID id, String label, String detail, String action, boolean selected, boolean included,
                      List<UUID> variantIds, Long productTotal) {
            this(id,label,detail,action,selected,included,variantIds,productTotal,null,null,null,null,null,null);
        }
        public Choice(UUID id, String label, String detail, String action, boolean selected, boolean included) {
            this(id,label,detail,action,selected,included,List.of(),null);
        }
        public Choice(UUID id, String label, String detail, String action) { this(id,label,detail,action,false,false); }
    }
    public record PlanWindow(LocalDate date, String period, Integer minute, Integer untilMinute) {}
    // A preview does not confer permission to book a slot.
    public record Availability(LocalDate date, OffsetDateTime earliest, String staffName, int staffCount) {}
    @Schema(name = "BookingChatSlot")
    public record Slot(UUID id, UUID staffId, String staffName,
                       OffsetDateTime startTime, OffsetDateTime endTime) {}
    @Schema(name = "BookingChatDraft")
    public record Draft(UUID id, UUID petId, String petName, UUID serviceId, String serviceName,
                        Slot slot, BigDecimal subtotal, BigDecimal discount, BigDecimal total,
                        int durationMinutes, String careNotes, Instant expiresAt, List<DraftItem> items) {}
    public record DraftItem(UUID serviceId, String name, BigDecimal price, int minutes) {}
    public record Source(String label, String url) {}
    public record Message(String role, String text, String kind, List<Source> sources) {
        public Message(String role, String text) { this(role, text, null, List.of()); }
    }
    public record FeedbackPrompt(UUID recommendationId, UUID optionId, Instant feedbackDeadline, boolean feedbackEligible) {}
    @Schema(name = "BookingChatResponse")
    public record Response(UUID conversationId, long revision, OffsetDateTime currentDatetime,
                           String stage, String answer, List<Choice> choices, List<Slot> slots,
                           Draft draft, BookingResponse booking, List<Message> messages, List<String> tools, UUID petId,
                           @JsonInclude(JsonInclude.Include.NON_NULL) FeedbackPrompt feedbackPrompt,
                           @JsonInclude(JsonInclude.Include.NON_EMPTY) List<FeedbackPrompt> pendingFeedback) {}
    public static class Profile {
        public String name, species, gender, breed, age, allergies, resume;
        public BigDecimal weight;
        public boolean askedAllergies;
        public UUID confirmation;
    }
    public record ProfileUpdate(UUID petId, long version, BigDecimal weight, String allergies, UUID confirmation) {}
    public record Advice(boolean services, boolean products, List<UUID> needs, Set<String> categories,
                         Long budget, Integer minutes, Map<String, Set<String>> productTerms, Recommendation.Selection selection,
                         PlanWindow window, Criterion priority) {
        public Advice(boolean services, boolean products, List<UUID> needs, Set<String> categories,
                      Long budget, Integer minutes, Map<String, Set<String>> terms, Recommendation.Selection selection) {
            this(services, products, needs, categories, budget, minutes, terms, selection, null, null);
        }
        public Advice withSelection(Recommendation.Selection chosen) {
            return new Advice(services, products, needs, categories, budget, minutes, productTerms, chosen, window, priority);
        }
        public Advice forTurn(PlanWindow when, Criterion focus) {
            return new Advice(services, products, needs, categories, budget, minutes, productTerms, selection, when, focus);
        }
        public Advice(boolean services, boolean products, List<UUID> needs, Set<String> categories,
                      Long budget, Integer minutes, Map<String, Set<String>> terms) {
            this(services, products, needs, categories, budget, minutes, terms, Recommendation.Selection.DEFAULT);
        }
        public Advice {
            if (selection == null) selection = Recommendation.Selection.DEFAULT;
            if (productTerms == null) productTerms = Map.of(); // Earlier chat sessions.
        }
    }
    public record AdviceMemory(Advice request, List<String> options) {}
    public static class State {
        public Set<String> usedRequestIds = new HashSet<>();
        public Map<UUID,AdviceMemory> adviceByPet = new LinkedHashMap<>();
        public Map<UUID,Set<String>> avoidByPet = new LinkedHashMap<>();
        public Set<UUID> pickyEaters = new HashSet<>();
        public UUID lastServiceInquiry;
        public Advice advice;
        public ProfileUpdate profileUpdate;
        public String profileQuestion;
        public Profile profile;
        public UUID petId;
        @com.fasterxml.jackson.annotation.JsonAlias("serviceId")
        @com.fasterxml.jackson.annotation.JsonFormat(with = com.fasterxml.jackson.annotation.JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
        @com.fasterxml.jackson.annotation.JsonSetter(nulls = com.fasterxml.jackson.annotation.Nulls.AS_EMPTY)
        public List<UUID> serviceIds = new ArrayList<>();
        public LocalDate date;
        public String period;
        public Integer minute;
        public Integer untilMinute;
        public String awaiting;
        public String historyQuestion;
        public UUID historyPetId;
        public List<UUID> historyServiceIds = new ArrayList<>();
        public UUID careConversationId;
        public BigDecimal budget;
        public Integer maxDurationMinutes;
        public String preferredStaffName;
        public Recommendation.Response recommendations;
        public Map<UUID, UUID> offeredOptions;
        public Map<UUID, Set<UUID>> planComponents;
        public List<Slot> offers = new ArrayList<>();
        public Draft draft;
        public UUID bookingId;
        public List<Message> messages = new ArrayList<>();
    }
}

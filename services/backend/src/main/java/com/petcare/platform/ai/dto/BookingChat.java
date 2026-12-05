package com.petcare.platform.ai.dto;

import com.petcare.platform.booking.dto.BookingResponse;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class BookingChat {
    private BookingChat() {}
    public record Request(UUID conversationId, Long revision,
                          @NotBlank @Size(max=80) String requestId,
                          @Size(max=1000) String message,
                          @NotBlank @Pattern(regexp="START|MESSAGE|PET|SERVICE|SLOT|CONFIRM") String action,
                          UUID choiceId, UUID draftId) {}
    public record Choice(UUID id, String label, String detail, String action) {}
    public record Slot(UUID id, UUID staffId, String staffName,
                       OffsetDateTime startTime, OffsetDateTime endTime) {}
    public record Draft(UUID id, UUID petId, String petName, UUID serviceId, String serviceName,
                        Slot slot, BigDecimal subtotal, BigDecimal discount, BigDecimal total,
                        int durationMinutes, String careNotes, Instant expiresAt) {}
    public record Message(String role, String text) {}
    public record Response(UUID conversationId, long revision, OffsetDateTime currentDatetime,
                           String stage, String answer, List<Choice> choices, List<Slot> slots,
                           Draft draft, BookingResponse booking, List<Message> messages, List<String> tools) {}
    public static class State {
        public UUID petId;
        public UUID serviceId;
        public LocalDate date;
        public String period;
        public Integer minute;
        public Integer untilMinute;
        public String awaiting;
        public List<Slot> offers = new ArrayList<>();
        public Draft draft;
        public UUID bookingId;
        public List<Message> messages = new ArrayList<>();
    }
}

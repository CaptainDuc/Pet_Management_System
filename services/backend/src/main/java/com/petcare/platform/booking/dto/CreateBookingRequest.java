package com.petcare.platform.booking.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

@Schema(description = "Create a booking. SEQUENTIAL uses one shared representative slot and preference for all items, then reserves their total duration in item order. Omit schedulingMode for legacy per-item slots.")
public record CreateBookingRequest(
        @NotNull UUID petId,
        String notes,
        String promotionCode,
        @NotEmpty @Valid List<BookingItemRequest> items,
        SchedulingMode schedulingMode
) {
    public enum SchedulingMode { PER_ITEM, SEQUENTIAL }

    public CreateBookingRequest(UUID petId, String notes, String promotionCode, List<BookingItemRequest> items) {
        this(petId, notes, promotionCode, items, null);
    }
}

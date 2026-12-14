package com.petcare.platform.booking.dto;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public record BookingItemRequest(
        @NotNull UUID serviceId,
        @NotNull UUID timeSlotId,
        UUID staffId,
        UUID preferredStaffId,
        String notes,
        Instant slotStart,
        UUID resourceId
) {
    public BookingItemRequest(UUID serviceId, UUID timeSlotId, UUID staffId, UUID preferredStaffId, String notes) {
        this(serviceId, timeSlotId, staffId, preferredStaffId, notes, null, null);
    }
}

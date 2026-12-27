package com.petcare.platform.servicecatalog.dto;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.Set;

public record ServiceResponse(
        UUID id,
        UUID categoryId,
        String name,
        String description,
        BigDecimal basePrice,
        int durationMinutes,
        boolean isActive,
        Set<UUID> includedServiceIds,
        boolean requiresVeterinarian,
        Set<UUID> coveredServiceIds,
        Set<UUID> conflictingServiceIds
) {}

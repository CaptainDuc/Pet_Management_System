package com.petcare.platform.servicecatalog.domain;

import com.petcare.platform.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.JoinColumn;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;
import java.util.Map;

@Entity
@Table(name = "services")
@Getter
@Setter
@NoArgsConstructor
public class CareService extends BaseEntity {

    // Each detailed step already covers the corresponding standalone catalogue service.
    private static final Map<UUID, UUID> COVERED_BASIC_SERVICES = Map.of(
            UUID.fromString("ca4e1000-0000-4000-8000-000000000010"), UUID.fromString("ca4e1000-0000-4000-8000-000000000004"),
            UUID.fromString("ca4e1000-0000-4000-8000-000000000011"), UUID.fromString("ca4e1000-0000-4000-8000-000000000005"));

    @Column(name = "category_id")
    private UUID categoryId;

    @Column(nullable = false)
    private String name;

    private String description;

    @Column(name = "base_price", nullable = false)
    private BigDecimal basePrice;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(name = "requires_veterinarian", nullable = false)
    private boolean requiresVeterinarian;

    @ElementCollection
    @CollectionTable(name = "service_components", joinColumns = @JoinColumn(name = "combo_service_id"))
    @Column(name = "component_service_id", nullable = false)
    private Set<UUID> includedServiceIds = new HashSet<>();

    public Set<UUID> coveredServiceIds() {
        return expandCoverage(includedServiceIds);
    }

    public static Set<UUID> expandCoverage(Set<UUID> serviceIds) {
        var covered = new HashSet<>(serviceIds);
        COVERED_BASIC_SERVICES.forEach((step, basic) -> {
            if (serviceIds.contains(step)) covered.add(basic);
        });
        return covered;
    }

    @Column(name = "is_active", nullable = false)
    private boolean active = true;
}

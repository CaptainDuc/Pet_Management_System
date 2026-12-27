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

    public static UUID catalogId(int number) {
        return UUID.fromString(String.format(java.util.Locale.ROOT, "ca4e1000-0000-4000-8000-%012d", number));
    }

    private static final Set<UUID> BATHS = Set.of(catalogId(1), catalogId(17), catalogId(18));
    private static final Set<UUID> LEGACY_PACKAGES = Set.of(catalogId(6), catalogId(7), catalogId(8));

    // Symmetric exclusions are independent of the one-way coverage used for recommendations.
    public static Set<UUID> conflictsOf(UUID id) {
        var conflicts = new HashSet<UUID>();
        if (id != null && BATHS.contains(id)) conflicts.addAll(BATHS);
        COVERED_BASIC_SERVICES.forEach((step, basic) -> {
            if (step.equals(id)) conflicts.add(basic);
            if (basic.equals(id)) conflicts.add(step);
        });
        conflicts.remove(id);
        return conflicts;
    }

    // V35 also stored equivalent basic IDs as children on the three original packages.
    // Keep those rows for historical snapshots, but count only the detailed work.
    public Set<UUID> performedComponents() {
        var steps = new HashSet<>(includedServiceIds);
        if (getId() != null && LEGACY_PACKAGES.contains(getId())) {
            COVERED_BASIC_SERVICES.forEach((step, basic) -> {
                if (steps.contains(step)) steps.remove(basic);
            });
        }
        return steps;
    }

    public Set<UUID> conflictingServiceIds() {
        var result = conflictsOf(getId());
        for (var id : performedComponents()) result.addAll(conflictsOf(id));
        return result;
    }

    public static boolean repeatedWork(Set<UUID> steps) {
        return steps.stream().anyMatch(id -> !java.util.Collections.disjoint(steps, conflictsOf(id)));
    }

    public boolean overlaps(CareService other) {
        var mine = coveredServiceIds();
        mine.add(getId());
        mine.addAll(conflictingServiceIds());
        return mine.contains(other.getId()) || !java.util.Collections.disjoint(mine, other.coveredServiceIds());
    }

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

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

@Entity
@Table(name = "services")
@Getter
@Setter
@NoArgsConstructor
public class CareService extends BaseEntity {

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

    @Column(name = "is_active", nullable = false)
    private boolean active = true;
}

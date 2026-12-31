package com.petcare.platform.servicecatalog.repository;

import com.petcare.platform.servicecatalog.domain.CareService;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CareServiceRepository
        extends JpaRepository<CareService, UUID>, JpaSpecificationExecutor<CareService> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CareService s where s.id in :ids order by s.id")
    List<CareService> lockServices(@Param("ids") Collection<UUID> ids);

    boolean existsByActiveTrueAndIncludedServiceIdsContaining(UUID serviceId);
    boolean existsByActiveTrueAndRequiresVeterinarianFalseAndIncludedServiceIdsContaining(UUID serviceId);

    @Query("select s from CareService s left join fetch s.includedServiceIds where s.active = true and s.id in :ids")
    List<CareService> activeWithComponents(@Param("ids") Collection<UUID> ids);

    Optional<CareService> findByIdAndActiveTrue(UUID id);

    @Query("select distinct s from CareService s left join fetch s.includedServiceIds where s.active = true and s.requiresVeterinarian = false")
    List<CareService> searchableCatalog();
}

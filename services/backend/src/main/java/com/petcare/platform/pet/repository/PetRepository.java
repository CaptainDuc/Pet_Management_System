package com.petcare.platform.pet.repository;

import com.petcare.platform.pet.domain.Pet;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PetRepository extends JpaRepository<Pet, UUID> {

    Optional<Pet> findByIdAndActiveTrue(UUID id);

    /** Keep the pet active and owned for the caller's transaction. Concurrent readers can share the row. */
    @Query(value = "SELECT id FROM pets WHERE id = :petId AND owner_id = :customerId AND is_active FOR SHARE",
            nativeQuery = true)
    Optional<UUID> lockActiveOwnedPet(UUID customerId, UUID petId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Pet p where p.id = :id")
    Optional<Pet> lockForBooking(UUID id);

    List<Pet> findByOwnerIdAndActiveTrue(UUID ownerId);

    Page<Pet> findByActiveTrue(Pageable pageable);

    Page<Pet> findByActiveTrueAndNameContainingIgnoreCase(String name, Pageable pageable);

    Page<Pet> findByOwnerIdAndActiveTrue(UUID ownerId, Pageable pageable);

    Page<Pet> findByOwnerIdAndActiveTrueAndNameContainingIgnoreCase(
            UUID ownerId, String name, Pageable pageable);
}

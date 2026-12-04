package com.petcare.notification.repository;

import com.petcare.notification.domain.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    @Query("select n from Notification n where n.userId = :userId and n.status = 'SENT' order by n.createdAt desc, n.id desc")
    Page<Notification> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    @Query("select count(n) from Notification n where n.userId = :userId and n.read = false and n.status = 'SENT'")
    long countByUserIdAndReadFalse(UUID userId);

    @Query("select n from Notification n where n.id = :id and n.userId = :userId and n.status = 'SENT'")
    Optional<Notification> findByIdAndUserId(UUID id, UUID userId);

    @Modifying
    @Query("update Notification n set n.read = true, n.readAt = :now, n.updatedAt = :now "
            + "where n.userId = :userId and n.read = false and n.status = 'SENT'")
    int markAllRead(@Param("userId") UUID userId, @Param("now") Instant now);
}

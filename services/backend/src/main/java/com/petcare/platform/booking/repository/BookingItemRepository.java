package com.petcare.platform.booking.repository;

import com.petcare.platform.booking.domain.BookingItem;
import com.petcare.platform.booking.domain.BookingStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface BookingItemRepository extends JpaRepository<BookingItem, UUID> {

    @Query("""
            select distinct i.bookingId from BookingItem i join TimeSlot t on t.id = i.timeSlotId
            where t.scheduleId = :shiftId and i.status in :statuses
            """)
    List<UUID> openBookingIdsForShift(UUID shiftId, Collection<BookingStatus> statuses);

    List<BookingItem> findByBookingId(UUID bookingId);

    boolean existsByStaffIdAndStatus(UUID staffId, BookingStatus status);

    List<BookingItem> findByBookingIdIn(Collection<UUID> bookingIds);
}

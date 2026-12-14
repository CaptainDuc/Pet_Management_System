package com.petcare.platform.schedule.repository;

import com.petcare.platform.schedule.domain.TimeSlot;
import com.petcare.platform.staff.repository.StaffRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.time.Instant;

public interface TimeSlotRepository extends JpaRepository<TimeSlot, UUID> {

    // Older items can have only their anchor slot. Adjacent appointments are allowed.
    @Query(value = """
            select t.* from bookings b join booking_items i on i.booking_id = b.id
            left join booking_item_slots r on r.booking_item_id = i.id
            join time_slots t on t.id = coalesce(r.time_slot_id, i.time_slot_id)
            where b.pet_id = :petId and b.status in ('PENDING','CONFIRMED','IN_PROGRESS')
              and i.status in ('PENDING','CONFIRMED','IN_PROGRESS') and i.id is distinct from :excludedItem
              and t.start_time < :until and t.end_time > :fromTime
            """, nativeQuery = true)
    List<TimeSlot> busySlotsForPet(UUID petId, Instant fromTime, Instant until, UUID excludedItem);

    @Query("select count(i) > 0 from BookingItem i join TimeSlot t on t.id = i.timeSlotId where t.scheduleId = :scheduleId")
    boolean hasBookingHistory(UUID scheduleId);

    interface Candidate {
        UUID getSlotId();
        UUID getScheduleId();
        UUID getStaffId();
        String getStaffName();
    }

    @Query("""
            select t.id as slotId, s.id as scheduleId, st.id as staffId, u.fullName as staffName
            from TimeSlot t join Schedule s on s.id = t.scheduleId
            join Staff st on st.id = s.staffId join User u on u.id = st.userId
            join CareService c on c.id = :serviceId and c.active = true
            """ + StaffRepository.SERVICE_SKILL_JOIN + """
            where t.startTime = :start and s.available = true and st.active = true and u.status = 'ACTIVE'
              and
            """ + StaffRepository.PROVIDES_SERVICE + " order by s.id, t.id")
    List<Candidate> candidates(java.time.Instant start, UUID serviceId);

    @Query(value = "select id from time_slots where id in (:ids) and not is_booked order by id for update", nativeQuery = true)
    List<UUID> lockFreeSlots(@Param("ids") Collection<UUID> ids);

    @Query(value = """
            select t.* from time_slots t join schedules s on s.id = t.schedule_id
            where s.id in (:scheduleIds)
              and t.start_time >= (s.work_date + s.start_time) at time zone 'Asia/Ho_Chi_Minh'
              and t.end_time <= (s.work_date + s.end_time) at time zone 'Asia/Ho_Chi_Minh'
            order by t.start_time
            """, nativeQuery = true)
    List<TimeSlot> findByScheduleIdInOrderByStartTimeAsc(@Param("scheduleIds") Collection<UUID> scheduleIds);

    // Giữ chỗ nguyên tử: trả 0 nghĩa là khung giờ đã có người giữ
    @Modifying
    @Query("update TimeSlot t set t.booked = true where t.id = :id and t.booked = false")
    int markBooked(@Param("id") UUID id);

    // Trả chỗ khi hủy lịch
    @Modifying
    @Query("update TimeSlot t set t.booked = false where t.id in :ids")
    int release(@Param("ids") Collection<UUID> ids);

    // Tìm các slot đã được đặt trong khoảng thời gian
    @Query("select t.id from TimeSlot t where t.scheduleId in :scheduleIds and t.booked = true and t.startTime >= :start and t.endTime <= :end")
    List<UUID> findBookedSlotsInRange(@Param("scheduleIds") Collection<UUID> scheduleIds,
                                       @Param("start") java.time.Instant start,
                                       @Param("end") java.time.Instant end);

    @Modifying
    @Query("delete from TimeSlot t where t.scheduleId = :scheduleId")
    void deleteByScheduleId(@Param("scheduleId") UUID scheduleId);
}

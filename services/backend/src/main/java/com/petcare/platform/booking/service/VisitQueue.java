package com.petcare.platform.booking.service;

import com.petcare.platform.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class VisitQueue {
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final JdbcClient jdbc;
    private final Clock clock;

    public record Visit(UUID bookingId, UUID itemId, UUID slotId, Instant startTime, Instant endTime, String customerName,
                        UUID petId, String petName, String serviceName, String staffName, UUID preferredStaffId, String preferredStaffName,
                        String status, Instant checkedInAt, String careResult, String petNotes, String bookingNotes, String itemNotes,
                        boolean canMarkNoShow) {}
    public record ClientPet(UUID customerId, String customerName, UUID id, String name, String species) {}
    public record Client(UUID id, String fullName, String phone, String email, String tier,
                         java.math.BigDecimal totalSpent, String pets) {}

    public record PreviousService(UUID itemId, String serviceName, Instant visitAt, String careResult) {}
    private record AssignedVisit(UUID petId, UUID customerId, Instant visitStart) {}

    public record CompletedService(UUID bookingId, UUID itemId, String petName, String customerName,
                                   String serviceName, Instant scheduledAt, Instant startedAt,
                                   Instant completedAt, String careResult) {}

    public List<CompletedService> history(UUID userId) {
        // Older bookings may have different performers for services in the same visit.
        return jdbc.sql("""
                select b.id as booking_id, i.id as item_id, p.name as pet_name, u.full_name as customer_name,
                       i.service_name, t.start_time as scheduled_at, i.started_at, i.completed_at, i.care_result
                from staff s join booking_items i on i.staff_id=s.id
                join bookings b on b.id=i.booking_id
                join pets p on p.id=b.pet_id join users u on u.id=b.customer_id
                left join time_slots t on t.id=i.time_slot_id
                where s.user_id=? and s.is_active and i.status='COMPLETED' and b.status='COMPLETED'
                order by coalesce(i.completed_at, i.started_at, t.start_time) desc nulls last, b.id, i.id
                """).param(userId).query(CompletedService.class).list();
    }

    public List<PreviousService> previousCare(UUID userId, UUID bookingId, UUID itemId) {
        var visit = jdbc.sql("""
                select b.pet_id, b.customer_id,
                    (select min(t.start_time) from booking_items sibling join time_slots t on t.id=sibling.time_slot_id
                     where sibling.booking_id=b.id) as visit_start
                from bookings b join booking_items i on i.booking_id=b.id
                join staff s on s.id=i.staff_id and s.is_active
                where b.id=? and i.id=? and s.user_id=? and i.time_slot_id is not null
                  and i.status not in ('CANCELLED','NO_SHOW') and b.status not in ('CANCELLED','NO_SHOW')
                """).params(bookingId, itemId, userId).query(AssignedVisit.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Assigned visit", itemId));

        return jdbc.sql("""
                with completed as (
                    select i.id as item_id, b.id as booking_id, i.service_name,
                           coalesce(i.completed_at, t.start_time) as visit_at,
                           case when author.user_id=? then i.care_result end as care_result
                    from bookings b join booking_items i on i.booking_id=b.id
                    left join staff author on author.id=i.staff_id
                    left join time_slots t on t.id=i.time_slot_id
                    where b.pet_id=? and b.customer_id=? and b.id<>?
                      and b.status='COMPLETED' and i.status='COMPLETED'
                ), previous as (
                    select booking_id from completed group by booking_id
                    having max(visit_at) <= ? and max(visit_at) <= ?
                    order by max(visit_at) desc, booking_id limit 1
                )
                select c.item_id, c.service_name, c.visit_at, c.care_result
                from completed c join previous p on p.booking_id=c.booking_id
                order by c.visit_at, c.item_id
                """).params(userId, visit.petId(), visit.customerId(), bookingId, Timestamp.from(visit.visitStart()), Timestamp.from(clock.instant()))
                .query(PreviousService.class).list();
    }

    public List<Client> clients(String search) {
        return jdbc.sql("""
                select u.id, u.full_name, u.phone, u.email, l.tier,
                       coalesce((select sum(b.total_amount) from bookings b where b.customer_id=u.id
                           and b.payment_status='PAID' and b.status='COMPLETED'),0) as total_spent,
                       coalesce((select string_agg(p.name, ', ' order by p.name) from pets p
                           where p.owner_id=u.id and p.is_active),'') as pets
                from users u left join loyalty_accounts l on l.user_id=u.id
                where u.role='CUSTOMER'
                  and not exists (select 1 from user_roles ur join roles r on r.id=ur.role_id
                                  where ur.user_id=u.id and r.name<>'CUSTOMER')
                  and u.email<>'owner@petcare.vn'
                  and (lower(u.full_name) like :search or coalesce(u.phone,'') like :search
                       or exists (select 1 from pets p where p.owner_id=u.id and p.is_active
                                  and lower(p.name) like :search))
                order by u.full_name, u.id limit 100
                """).param("search", "%" + search.trim().toLowerCase(java.util.Locale.ROOT) + "%")
                .query(Client.class).list();
    }

    public List<Visit> list(LocalDate date, UUID assignedUser, boolean pending) {
        String sql = """
                select b.id as booking_id, i.id as item_id, t.id as slot_id, t.start_time,
                       coalesce((select max(reserved.end_time) from booking_item_slots r join time_slots reserved
                                 on reserved.id=r.time_slot_id where r.booking_item_id=i.id), t.end_time) as end_time,
                       u.full_name as customer_name, p.id as pet_id, p.name as pet_name, i.service_name,
                       clinician.full_name as staff_name, i.preferred_staff_id, preferred.full_name as preferred_staff_name, i.status, i.checked_in_at,
                       case when :personal then i.care_result end as care_result,
                       p.notes as pet_notes, b.notes as booking_notes, i.notes as item_notes,
                       (b.status = 'CONFIRMED' and (select count(sibling.checked_in_at) = 0 and min(slot.start_time) <= :now
                           from booking_items sibling left join time_slots slot on slot.id = sibling.time_slot_id
                           where sibling.booking_id = b.id)) as can_mark_no_show
                from booking_items i join bookings b on b.id = i.booking_id
                join time_slots t on t.id = i.time_slot_id
                join users u on u.id = b.customer_id join pets p on p.id = b.pet_id
                left join staff s on s.id = i.staff_id left join users clinician on clinician.id = s.user_id
                left join staff pref on pref.id = i.preferred_staff_id left join users preferred on preferred.id = pref.user_id
                where i.status not in ('CANCELLED','NO_SHOW') and t.start_time >= :start
                """;
        var range = pending ? " and i.staff_id is null and i.status in ('PENDING','CONFIRMED') " : " and t.start_time < :end ";
        var query = jdbc.sql(sql + range + (assignedUser == null ? "" : " and s.user_id = :userId and s.is_active ")
                        + " order by t.start_time, i.id")
                .param("personal", assignedUser != null)
                .param("start", Timestamp.from(date.atStartOfDay(ZONE).toInstant()))
                .param("now", Timestamp.from(clock.instant()));
        if (!pending) query = query.param("end", Timestamp.from(date.plusDays(1).atStartOfDay(ZONE).toInstant()));
        if (assignedUser != null) query = query.param("userId", assignedUser);
        return query.query(Visit.class).list();
    }

    public List<ClientPet> findClientPets(String contact) {
        return jdbc.sql("""
                select u.id as customer_id, u.full_name as customer_name, p.id, p.name, p.species
                from users u join pets p on p.owner_id = u.id
                where (lower(u.email) = lower(:contact) or u.phone = :contact) and p.is_active
                order by p.name, p.id
                """).param("contact", contact.trim()).query(ClientPet.class).list();
    }
}

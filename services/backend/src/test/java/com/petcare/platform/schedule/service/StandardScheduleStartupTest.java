package com.petcare.platform.schedule.service;

import com.petcare.platform.audit.service.AuditLogService;
import com.petcare.platform.schedule.domain.Schedule;
import com.petcare.platform.schedule.domain.TimeSlot;
import com.petcare.platform.schedule.repository.ScheduleRepository;
import com.petcare.platform.schedule.repository.TimeSlotRepository;
import com.petcare.platform.pet.service.PetService;
import com.petcare.platform.staff.repository.StaffRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StandardScheduleStartupTest {
    @Test
    void startupPreparesFourteenDaysWithoutReplacingExistingShiftsOrBookedSlots() {
        var zone = ZoneId.of("Asia/Ho_Chi_Minh");
        var today = LocalDate.now(zone);
        var staffId = UUID.randomUUID();
        var schedules = mock(ScheduleRepository.class);
        var slots = mock(TimeSlotRepository.class);
        var staff = mock(StaffRepository.class);
        var doctor = mock(StaffRepository.DoctorEntry.class);
        when(doctor.getStaffId()).thenReturn(staffId);
        when(doctor.getStaffActive()).thenReturn(true);
        when(doctor.getAccountStatus()).thenReturn("ACTIVE");
        when(doctor.getServiceCount()).thenReturn(1L);
        var unassigned = mock(StaffRepository.DoctorEntry.class);
        when(unassigned.getStaffId()).thenReturn(UUID.randomUUID());
        when(unassigned.getStaffActive()).thenReturn(true);
        when(unassigned.getAccountStatus()).thenReturn("ACTIVE");
        when(staff.roster(true)).thenReturn(List.of(doctor, unassigned));

        var existing = new Schedule();
        existing.setId(UUID.randomUUID());
        existing.setWorkDate(today);
        existing.setStartTime(LocalTime.of(9, 0));
        existing.setEndTime(LocalTime.of(14, 0));
        var dayOff = new Schedule();
        dayOff.setId(UUID.randomUUID());
        dayOff.setWorkDate(today.plusDays(1));
        dayOff.setAvailable(false);
        Map<LocalDate, Schedule> saved = new HashMap<>(Map.of(today, existing, today.plusDays(1), dayOff));
        var booked = new TimeSlot();
        booked.setId(UUID.randomUUID());
        booked.setScheduleId(existing.getId());
        booked.setBooked(true);
        var savedSlots = new ArrayList<>(List.of(booked));

        when(schedules.existsByStaffIdAndWorkDate(eq(staffId), any(LocalDate.class)))
                .thenAnswer(call -> saved.containsKey(call.getArgument(1)));
        when(schedules.save(any(Schedule.class))).thenAnswer(call -> {
            Schedule shift = call.getArgument(0);
            shift.setId(UUID.randomUUID());
            saved.put(shift.getWorkDate(), shift);
            return shift;
        });
        when(slots.saveAll(anyList())).thenAnswer(call -> {
            List<TimeSlot> generated = call.getArgument(0);
            savedSlots.addAll(generated);
            return generated;
        });

        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(ScheduleService.class, () -> new ScheduleService(schedules, slots, staff,
                    mock(PetService.class), mock(AuditLogService.class), mock(com.petcare.platform.servicecatalog.service.CatalogService.class)));
            context.refresh();
            var ready = new ApplicationReadyEvent(new SpringApplication(ScheduleService.class), new String[0], context, Duration.ZERO);
            context.publishEvent(ready);

            assertThat(saved.keySet()).containsExactlyInAnyOrderElementsOf(
                    IntStream.range(0, 14).mapToObj(today::plusDays).toList());
            assertThat(saved.get(today)).isSameAs(existing);
            assertThat(existing.getStartTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(saved.get(today.plusDays(1))).isSameAs(dayOff);
            assertThat(dayOff.isAvailable()).isFalse();
            assertThat(savedSlots.getFirst()).isSameAs(booked);
            assertThat(booked.isBooked()).isTrue();
            assertThat(savedSlots).hasSize(1 + 12 * 28);
            var generated = savedSlots.stream().filter(slot -> slot != booked).toList();
            assertThat(generated).allSatisfy(slot -> {
                assertThat(slot.isBooked()).isFalse();
                assertThat(ServiceHours.contains(slot.getStartTime(), slot.getEndTime())).isTrue();
                assertThat(Duration.between(slot.getStartTime(), slot.getEndTime())).isEqualTo(Duration.ofMinutes(15));
                assertThat(slot.getStartTime().atZone(zone).toLocalTime()).isBetween(LocalTime.of(8, 0), LocalTime.of(16, 15));
            });

            context.publishEvent(ready);
            assertThat(saved).hasSize(14);
            assertThat(savedSlots).hasSize(1 + 12 * 28);
        }
    }
}

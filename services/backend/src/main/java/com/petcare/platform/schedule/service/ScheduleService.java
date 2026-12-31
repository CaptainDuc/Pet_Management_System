package com.petcare.platform.schedule.service;

import com.petcare.platform.audit.service.AuditLogService;
import com.petcare.platform.common.security.SecurityUtils;
import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.common.exception.ResourceNotFoundException;
import com.petcare.platform.schedule.domain.Schedule;
import com.petcare.platform.schedule.domain.TimeSlot;
import com.petcare.platform.schedule.dto.AvailableSlotsResponse;
import com.petcare.platform.schedule.dto.AvailableSlotsResponse.SlotView;
import com.petcare.platform.schedule.dto.AvailableSlotsResponse.StaffSlots;
import com.petcare.platform.schedule.dto.CreateScheduleRequest;
import com.petcare.platform.schedule.dto.ScheduleResponse;
import com.petcare.platform.schedule.dto.UpdateScheduleRequest;
import com.petcare.platform.schedule.repository.ScheduleRepository;
import com.petcare.platform.schedule.repository.TimeSlotRepository;
import com.petcare.platform.pet.service.PetService;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.staff.repository.StaffRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ScheduleService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MAX_SLOTS_PER_SCHEDULE = 200;

    // Ca làm việc chuẩn hóa cho tất cả bác sĩ
    private static final LocalTime SHIFT_START = ServiceHours.OPEN;
    private static final LocalTime SHIFT_END = ServiceHours.CLOSE;

    private final ScheduleRepository scheduleRepository;
    private final TimeSlotRepository timeSlotRepository;
    private final StaffRepository staffRepository;
    private final PetService petService;
    private final AuditLogService auditLogService;
    private final com.petcare.platform.servicecatalog.service.CatalogService catalogService;

    public record Attendance(UUID shiftId, Instant start, Instant end, Instant clockIn, Instant clockOut, boolean open) {}

    private Attendance attendance(Schedule shift) {
        var day = shift.getWorkDate();
        return new Attendance(shift.getId(), day.atTime(shift.getStartTime()).atZone(ZONE).toInstant(),
                day.atTime(shift.getEndTime()).atZone(ZONE).toInstant(), shift.getClockedInAt(),
                shift.getClockedOutAt(), shift.isAvailable());
    }

    public Attendance today(UUID user) {
        return scheduleRepository.personalShift(user, LocalDate.now(ZONE)).map(this::attendance).orElse(null);
    }

    @Transactional
    public Attendance clock(UUID user, UUID shiftId, boolean working, boolean confirmEarly) {
        var shift = scheduleRepository.lockForUpdate(shiftId).orElseThrow(() -> new ResourceNotFoundException("Schedule", shiftId));
        if (scheduleRepository.personalShift(user, LocalDate.now(ZONE)).filter(s -> s.getId().equals(shiftId)).isEmpty()) {
            throw new BusinessException("Ca làm không thuộc lịch hôm nay của bạn.");
        }
        var state = attendance(shift);
        var now = Instant.now();
        if (working) {
            if (!state.open() || now.isBefore(state.start()) || !now.isBefore(state.end()) || state.clockOut() != null) {
                throw new BusinessException("Ca làm chưa bắt đầu hoặc đã kết thúc.");
            }
            if (state.clockIn() == null) shift.setClockedInAt(now);
        } else if (state.clockIn() != null && state.clockOut() == null) {
            if (now.isBefore(state.end())) {
                if (!confirmEarly) throw new BusinessException("Vui lòng xác nhận tan ca sớm.");
                shift.setAvailable(false);
                shift.setClockedOutAt(now);
            } else shift.setClockedAtEnd(state.end());
        }
        return attendance(shift);
    }

    /**
     * Tự động tạo lịch làm việc chuẩn cho tất cả bác sĩ hoạt động trong ngày
     */
    @Transactional
    public void ensureStandardShiftsForDate(LocalDate date) {
        var providers = staffRepository.roster(true).stream()
                .filter(d -> d.getStaffId() != null && d.getServiceCount() > 0)
                .filter(d -> Boolean.TRUE.equals(d.getStaffActive()) && "ACTIVE".equals(d.getAccountStatus()))
                .toList();

        for (var provider : providers) {
            if (scheduleRepository.existsByStaffIdAndWorkDate(provider.getStaffId(), date)) continue;
            var schedule = new Schedule();
            schedule.setStaffId(provider.getStaffId());
            schedule.setWorkDate(date);
            schedule.setStartTime(SHIFT_START);
            schedule.setEndTime(SHIFT_END);
            schedule.setAvailable(true);
            scheduleRepository.save(schedule);
            createTimeSlotsForSchedule(schedule);
        }
    }

    private void createTimeSlotsForSchedule(Schedule schedule) {
        List<TimeSlot> slots = new ArrayList<>();
        for (LocalTime start = schedule.getStartTime(); start.isBefore(schedule.getEndTime());
             start = start.plusMinutes(ServiceHours.SLOT_MINUTES)) {
            LocalTime end = start.plusMinutes(ServiceHours.SLOT_MINUTES);
            if (!ServiceHours.contains(start, end)) continue;
            TimeSlot slot = new TimeSlot();
            slot.setScheduleId(schedule.getId());
            slot.setStartTime(schedule.getWorkDate().atTime(start).atZone(ZONE).toInstant());
            slot.setEndTime(schedule.getWorkDate().atTime(end).atZone(ZONE).toInstant());
            slots.add(slot);
        }
        timeSlotRepository.saveAll(slots);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 15000)
    @Transactional
    public void closeEndedShifts() {
        scheduleRepository.finishDueAttendance();
    }

    /**
     * Chuẩn bị đủ 14 ngày gồm hôm nay, kể cả khi ứng dụng bỏ lỡ lịch chạy 00:05.
     */
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 5 0 * * *", zone = "Asia/Ho_Chi_Minh")
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void ensureStandardShiftsForUpcomingDays() {
        LocalDate today = LocalDate.now(ZONE);
        for (int i = 0; i < 14; i++) {
            ensureStandardShiftsForDate(today.plusDays(i));
        }
    }

    // Tạo ca làm việc và sinh các khung giờ trong cùng một giao dịch
    @Transactional
    public ScheduleResponse create(CreateScheduleRequest r) {
        staffRepository.findByIdAndActiveTrue(r.staffId())
                .orElseThrow(() -> new ResourceNotFoundException("Staff", r.staffId()));

        if (r.workDate().isBefore(LocalDate.now(ZONE))) {
            throw new BusinessException("workDate must not be in the past");
        }
        if (scheduleRepository.existsByStaffIdAndWorkDate(r.staffId(), r.workDate())) {
            throw new BusinessException("Schedule already exists for this staff and date");
        }

        int duration = r.slotDurationMinutes();
        validateHours(r.startTime(), r.endTime(), duration);

        Schedule schedule = new Schedule();
        schedule.setStaffId(r.staffId());
        schedule.setWorkDate(r.workDate());
        schedule.setStartTime(r.startTime());
        schedule.setEndTime(r.endTime());
        schedule.setAvailable(r.isAvailable() == null || r.isAvailable());
        schedule = scheduleRepository.save(schedule);

        createTimeSlotsForSchedule(schedule);
        ScheduleResponse created = toResponse(schedule);
        auditLogService.logChange("SCHEDULE_CREATED", "Schedule", schedule.getId(), SecurityUtils.getCurrentUserId().orElse(null), null, created);
        return created;
    }

    @Transactional(readOnly = true)
    public List<ScheduleResponse> list(UUID staffId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) throw new BusinessException("Ngày bắt đầu phải trước hoặc bằng ngày kết thúc.");
        return scheduleRepository.findByWorkDateBetweenOrderByWorkDateAscStartTimeAsc(from, to).stream()
                .filter(s -> staffId == null || s.getStaffId().equals(staffId))
                .map(this::toResponse)
                .toList();
    }

    // Khung giờ còn trống của một ngày, có thể lọc theo nhân viên, dịch vụ
    @Transactional(readOnly = true)
    public AvailableSlotsResponse availableSlots(LocalDate date, UUID staffId, List<UUID> serviceIds,
                                                 boolean includeBooked, UUID petId) {
        var durations = serviceIds == null ? List.<Integer>of() : catalogService.selection(serviceIds)
                .stream().map(CareService::getDurationMinutes).toList();
        Integer minutes = durations.isEmpty() ? null : durations.stream().mapToInt(Integer::intValue).sum();
        return availableSlotsForServices(date, staffId, serviceIds == null ? List.of() : serviceIds, includeBooked,
                minutes, Set.of(), durations, visiblePetSlots(date, petId));
    }

    private List<TimeSlot> visiblePetSlots(LocalDate date, UUID petId) {
        if (petId == null) return List.of();
        petService.get(SecurityUtils.requireCurrentUserId(), petId);
        return petSlotsOn(date, petId, null);
    }

    private List<TimeSlot> petSlotsOn(LocalDate date, UUID petId, UUID excludedItem) {
        return timeSlotRepository.busySlotsForPet(petId, date.atStartOfDay(ZONE).toInstant(),
                date.plusDays(1).atStartOfDay(ZONE).toInstant(), excludedItem);
    }

    @Transactional(readOnly = true)
    public AvailableSlotsResponse moveSlots(LocalDate date, UUID staffId, UUID serviceId, int minutes,
            Set<UUID> held, UUID petId, UUID itemId) {
        return availableSlotsForServices(date, staffId, List.of(serviceId), false, minutes, held, List.of(),
                petSlotsOn(date, petId, itemId));
    }

    private AvailableSlotsResponse availableSlotsForServices(LocalDate date, UUID staffId, List<UUID> requestedServices,
            boolean includeBooked, Integer neededMinutes, Set<UUID> alreadyHeld, List<Integer> durations, List<TimeSlot> petSlots) {
        var day = loadDay(date, staffId, List.of(requestedServices));
        return matchingSlots(day, requestedServices, includeBooked, neededMinutes, alreadyHeld, durations, petSlots);
    }

    /** One read per data set for this turn only. Booking and confirmation always read again. */
    @Transactional(readOnly = true)
    public List<AvailableSlotsResponse> availableForPlans(LocalDate date, List<List<UUID>> plans, UUID petId) {
        if (plans.isEmpty()) return List.of();
        var petSlots = visiblePetSlots(date, petId);
        var durations = catalogService.planDurations(plans);
        var day = loadDay(date, null, plans);
        var results = new ArrayList<AvailableSlotsResponse>();
        for (int i = 0; i < plans.size(); i++) {
            var steps = durations.get(i);
            results.add(matchingSlots(day, plans.get(i), false, steps.stream().mapToInt(Integer::intValue).sum(),
                    Set.of(), steps, petSlots));
        }
        return results;
    }

    private record Day(LocalDate date, List<Schedule> schedules, Map<UUID, StaffRepository.DirectoryEntry> directory,
                       Map<UUID, Set<UUID>> skills, Map<UUID, List<TimeSlot>> slots) {}

    private Day loadDay(LocalDate date, UUID staffId, List<List<UUID>> plans) {
        var schedules = scheduleRepository.findByWorkDateAndAvailableTrue(date).stream()
                .filter(s -> staffId == null || s.getStaffId().equals(staffId)).toList();
        var empty = new Day(date, List.of(), Map.of(), Map.of(), Map.of());
        if (schedules.isEmpty()) return empty;
        var staffIds = schedules.stream().map(Schedule::getStaffId).distinct().toList();
        var directory = staffRepository.directoryById(staffIds).stream()
                .filter(StaffRepository.DirectoryEntry::getActive)
                .collect(Collectors.toMap(StaffRepository.DirectoryEntry::getId, entry -> entry));
        if (directory.isEmpty()) return empty;
        Map<UUID, Set<UUID>> skills = new HashMap<>();
        staffRepository.availableServices(directory.keySet()).forEach(skill ->
                skills.computeIfAbsent(skill.getStaffId(), k -> new HashSet<>()).add(skill.getServiceId()));
        var usable = schedules.stream()
                .filter(s -> directory.containsKey(s.getStaffId()))
                .filter(s -> plans.stream().anyMatch(skills.getOrDefault(s.getStaffId(), Set.of())::containsAll))
                .toList();
        if (usable.isEmpty()) return empty;
        var slots = timeSlotRepository.findByScheduleIdInOrderByStartTimeAsc(usable.stream().map(Schedule::getId).toList())
                .stream().collect(Collectors.groupingBy(TimeSlot::getScheduleId));
        return new Day(date, usable, directory, skills, slots);
    }

    private AvailableSlotsResponse matchingSlots(Day day, List<UUID> requestedServices,
            boolean includeBooked, Integer neededMinutes, Set<UUID> alreadyHeld, List<Integer> durations, List<TimeSlot> petSlots) {
        Instant now = Instant.now();
        List<StaffSlots> result = new ArrayList<>();
        for (Schedule schedule : day.schedules()) {
            var skills = day.skills().getOrDefault(schedule.getStaffId(), Set.of());
            if (!skills.containsAll(requestedServices)) continue;
            var worker = day.directory().get(schedule.getStaffId());
            List<UUID> serviceIds = List.copyOf(skills);
            List<TimeSlot> ordered = day.slots().getOrDefault(schedule.getId(), List.of());
            List<SlotView> views = new ArrayList<>();
            for (TimeSlot first : ordered) {
                if (!first.getStartTime().isAfter(now)) continue;
                List<TimeSlot> window = neededMinutes == null ? List.of(first)
                        : SlotWindow.covering(ordered, first, neededMinutes);
                if (window.isEmpty() || !ServiceHours.contains(first.getStartTime(), window.getLast().getEndTime())
                        || !SlotWindow.supportsDurations(window, durations)) continue;
                Instant end = window.getLast().getEndTime();
                boolean available = window.stream().noneMatch(s -> s.isBooked() && !alreadyHeld.contains(s.getId()))
                        && petSlots.stream().noneMatch(s -> s.getStartTime().isBefore(end) && s.getEndTime().isAfter(first.getStartTime()));
                if (!includeBooked && !available) continue;
                views.add(new SlotView(first.getId(), first.getStartTime().atZone(ZONE).toOffsetDateTime(),
                        window.getLast().getEndTime().atZone(ZONE).toOffsetDateTime(), available,
                        serviceIds, first.getResourceId()));
            }

            if (!views.isEmpty()) {
                result.add(new StaffSlots(schedule.getStaffId(), schedule.getId(), worker.getFullName(),
                        schedule.getStartTime(), schedule.getEndTime(), views));
            }
        }
        return new AvailableSlotsResponse(day.date(), ZONE.getId(), result);
    }

    /**
     * Lấy danh sách bác sĩ khả dụng cho một khung giờ cụ thể
     * Chỉ trả về bác sĩ có slot trống (chưa được đặt) tại thời điểm đó
     */
    @Transactional(readOnly = true)
    public List<AvailableDoctor> availableDoctorsForSlot(LocalDate date, Instant slotStart, Instant slotEnd,
                                                        List<UUID> serviceIds, UUID petId) {
        if (!slotEnd.isAfter(slotStart)) throw new BusinessException("Giờ kết thúc phải sau giờ bắt đầu.");
        AvailableSlotsResponse available = serviceIds.isEmpty()
                ? availableSlotsForServices(date, null, List.of(), false, Math.toIntExact(Duration.between(slotStart,slotEnd).toMinutes()), Set.of(), List.of(), visiblePetSlots(date, petId))
                : availableSlots(date, null, serviceIds, false, petId);
        return available.staff().stream()
                .filter(group -> group.slots().stream().anyMatch(slot -> slot.startTime().toInstant().equals(slotStart)
                        && slot.endTime().toInstant().equals(slotEnd)))
                .map(group -> new AvailableDoctor(group.staffId(), group.scheduleId(), group.staffName(), group.workStart(), group.workEnd()))
                .toList();
    }

    public record AvailableDoctor(UUID staffId, UUID scheduleId, String staffName,
                                  LocalTime shiftStart, LocalTime shiftEnd) {}

    @Transactional
    public ScheduleResponse setAvailability(UUID id, boolean available) {
        Schedule shift = scheduleRepository.lockForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Schedule", id));
        ScheduleResponse before = toResponse(shift);
        shift.setAvailable(available);
        ScheduleResponse updated = toResponse(shift);
        auditLogService.logChange("SCHEDULE_AVAILABILITY_CHANGED", "Schedule", id, SecurityUtils.getCurrentUserId().orElse(null), before, updated);
        return updated;
    }

    @Transactional
    public ScheduleResponse update(UUID id, UpdateScheduleRequest request) {
        Schedule shift = scheduleRepository.lockForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Schedule", id));
        ensureEditable(shift);
        validateHours(request.startTime(), request.endTime(), request.slotDurationMinutes());
        ScheduleResponse before = toResponse(shift);
        timeSlotRepository.deleteByScheduleId(id);
        shift.setStartTime(request.startTime());
        shift.setEndTime(request.endTime());
        createTimeSlotsForSchedule(shift);
        ScheduleResponse updated = toResponse(shift);
        auditLogService.logChange("SCHEDULE_UPDATED", "Schedule", id, SecurityUtils.getCurrentUserId().orElse(null), before, updated);
        return updated;
    }

    private void validateHours(LocalTime start, LocalTime end, int duration) {
        if (duration != ServiceHours.SLOT_MINUTES || !ServiceHours.onGrid(start) || !ServiceHours.onGrid(end)) {
            throw new BusinessException("Ca làm sử dụng khung 15 phút và giờ bắt đầu, kết thúc trên mốc 15 phút.");
        }
        if (!start.isBefore(end) || start.isBefore(ServiceHours.OPEN) || end.isAfter(ServiceHours.CLOSE)
                || (!start.isBefore(ServiceHours.BREAK) && start.isBefore(ServiceHours.RESUME))
                || (end.isAfter(ServiceHours.BREAK) && !end.isAfter(ServiceHours.RESUME))) {
            throw new BusinessException("Chọn ca trong 08:00–11:30, 13:00–16:30 hoặc ca cả ngày có nghỉ trưa.");
        }
    }

    private void ensureEditable(Schedule shift) {
        if (shift.getWorkDate().isBefore(LocalDate.now(ZONE)) || shift.getClockedInAt() != null || shift.getClockedOutAt() != null) {
            throw new BusinessException("Không thể sửa hoặc xóa ca đã chấm công hay thuộc ngày đã qua.");
        }
        if (timeSlotRepository.hasBookingHistory(shift.getId())) {
            throw new BusinessException("Ca có lịch hẹn đã lưu nên không thể đổi giờ hoặc xóa. Có thể ngừng nhận lịch mới và chuyển các lịch còn chờ sang ca khác.");
        }
    }

    @Transactional
    public void delete(UUID id) {
        Schedule shift = scheduleRepository.lockForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Schedule", id));
        ensureEditable(shift);
        ScheduleResponse before = toResponse(shift);
        // Delete associated time slots first
        timeSlotRepository.deleteByScheduleId(id);
        scheduleRepository.delete(shift);
        auditLogService.logChange("SCHEDULE_DELETED", "Schedule", id, SecurityUtils.getCurrentUserId().orElse(null), before, null);
    }

    private ScheduleResponse toResponse(Schedule s) {
        return new ScheduleResponse(s.getId(), s.getStaffId(), s.getWorkDate(),
                s.getStartTime(), s.getEndTime(), s.isAvailable(),
                s.getCreatedAt(), s.getUpdatedAt());
    }
}

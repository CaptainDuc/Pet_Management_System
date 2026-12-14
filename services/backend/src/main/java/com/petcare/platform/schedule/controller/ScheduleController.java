package com.petcare.platform.schedule.controller;

import com.petcare.platform.common.dto.ApiResponse;
import com.petcare.platform.schedule.dto.AvailableSlotsResponse;
import com.petcare.platform.schedule.dto.CreateScheduleRequest;
import com.petcare.platform.schedule.dto.ScheduleResponse;
import com.petcare.platform.schedule.dto.UpdateScheduleRequest;
import com.petcare.platform.schedule.service.ScheduleService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import com.petcare.platform.staff.repository.StaffRepository;
import com.petcare.platform.common.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/schedules")
@RequiredArgsConstructor
@Tag(name = "Schedules", description = "Ca làm việc và khung giờ trống")
public class ScheduleController {

    private final ScheduleService scheduleService;
    private final StaffRepository staffRepository;

    public record Availability(@NotNull Boolean available) {}

    public record ClockRequest(@NotNull UUID shiftId, @NotNull Boolean working, boolean confirmEarly) {}

    public record AvailableDoctorsRequest(
            @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @NotNull Instant slotStart,
            @NotNull Instant slotEnd,
            UUID serviceId,
            List<UUID> serviceIds,
            UUID petId
    ) {}

    @GetMapping("/attendance/me")
    @PreAuthorize("hasRole('VETERINARIAN')")
    public ApiResponse<ScheduleService.Attendance> attendance(@AuthenticationPrincipal UserPrincipal user) {
        return ApiResponse.ok(scheduleService.today(user.getId()));
    }

    @PutMapping("/attendance/me")
    @PreAuthorize("hasRole('VETERINARIAN')")
    public ApiResponse<ScheduleService.Attendance> clock(@AuthenticationPrincipal UserPrincipal user,
            @Valid @RequestBody ClockRequest request) {
        return ApiResponse.ok(scheduleService.clock(user.getId(), request.shiftId(), request.working(), request.confirmEarly()));
    }

    @GetMapping("/staff")
    @PreAuthorize("hasAuthority('schedule:write')")
    public ApiResponse<List<StaffRepository.DirectoryEntry>> staff() {
        return ApiResponse.ok(staffRepository.directory());
    }

    @PatchMapping("/{id}/availability")
    @PreAuthorize("hasAuthority('schedule:write')")
    public ApiResponse<ScheduleResponse> setAvailability(@PathVariable UUID id, @Valid @RequestBody Availability body) {
        return ApiResponse.ok(scheduleService.setAvailability(id, body.available()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('schedule:write')")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        scheduleService.delete(id);
        return ApiResponse.ok(null);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('schedule:write')")
    public ApiResponse<ScheduleResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateScheduleRequest body) {
        return ApiResponse.ok(scheduleService.update(id, body));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('schedule:write')")
    public ResponseEntity<ApiResponse<ScheduleResponse>> create(
            @Valid @RequestBody CreateScheduleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created(scheduleService.create(request)));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('schedule:read')")
    public ResponseEntity<ApiResponse<List<ScheduleResponse>>> list(
            @RequestParam(required = false) UUID staffId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo) {
        return ResponseEntity.ok(ApiResponse.ok(scheduleService.list(staffId, dateFrom, dateTo)));
    }

    // Mọi người dùng đã đăng nhập đều xem được khung giờ trống
    @GetMapping("/slots/available")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<AvailableSlotsResponse>> availableSlots(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) UUID staffId,
            @RequestParam(required = false) UUID serviceId,
            @RequestParam(required = false) List<UUID> serviceIds,
            @RequestParam(required = false) UUID petId,
            @RequestParam(defaultValue = "false") boolean includeBooked) {
        if (serviceIds != null && serviceId != null) throw new com.petcare.platform.common.exception.BusinessException("Chỉ gửi serviceId hoặc serviceIds.");
        return ResponseEntity.ok(ApiResponse.ok(scheduleService.availableSlots(date, staffId,
                serviceId == null ? serviceIds : List.of(serviceId), includeBooked, petId)));
    }

    // Lấy bác sĩ khả dụng cho một khung giờ cụ thể (sau khi khách chọn giờ)
    @GetMapping("/doctors/available")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<ScheduleService.AvailableDoctor>>> availableDoctors(
            @Valid AvailableDoctorsRequest request) {
        if (request.serviceIds() != null && request.serviceId() != null) throw new com.petcare.platform.common.exception.BusinessException("Chỉ gửi serviceId hoặc serviceIds.");
        return ResponseEntity.ok(ApiResponse.ok(
                scheduleService.availableDoctorsForSlot(
                        request.date(),
                        request.slotStart(),
                        request.slotEnd(),
                        request.serviceIds() != null ? request.serviceIds() : request.serviceId() == null ? List.of() : List.of(request.serviceId()),
                        request.petId()
                )));
    }
}

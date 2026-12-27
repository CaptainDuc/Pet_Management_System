package com.petcare.platform.booking.controller;

import com.petcare.platform.booking.domain.BookingStatus;
import com.petcare.platform.booking.dto.BookingResponse;
import com.petcare.platform.booking.dto.CancelRequest;
import com.petcare.platform.booking.dto.CreateBookingRequest;
import com.petcare.platform.booking.dto.ReportIssueRequest;
import com.petcare.platform.booking.service.BookingService;
import com.petcare.platform.common.dto.ApiResponse;
import com.petcare.platform.common.dto.PageResponse;
import com.petcare.platform.common.security.UserPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import com.petcare.platform.schedule.dto.AvailableSlotsResponse;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings")
@RequiredArgsConstructor
@Tag(name = "Bookings", description = "Đặt lịch hẹn và các hành động đổi trạng thái")
public class BookingController {

    private final BookingService bookingService;

    public record QuoteRequest(@NotNull UUID petId,
                               @NotNull @jakarta.validation.constraints.Size(min=1, max=100) List<@NotNull UUID> serviceIds,
                               String promotionCode) {}

    @PostMapping("/quote")
    @PreAuthorize("hasAuthority('booking:create')")
    public ApiResponse<BookingService.Quote> quote(@AuthenticationPrincipal UserPrincipal principal,
                                                   @Valid @RequestBody QuoteRequest request) {
        return ApiResponse.ok(bookingService.quote(principal.getId(), request.petId(),
                request.serviceIds(), request.promotionCode()));
    }

    public record RefundRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=80) String reference,
            @NotNull @jakarta.validation.constraints.DecimalMin(value="0", inclusive=false) java.math.BigDecimal expectedAmount,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=120) String refundReference,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=1000) String note) {}

    @GetMapping("/payment-reviews")
    @PreAuthorize("hasAuthority('booking:update') and hasAnyRole('STAFF','OWNER','ADMIN')")
    public ApiResponse<List<com.petcare.platform.booking.service.BookingPaymentLedger.Review>> paymentReviews() {
        return ApiResponse.ok(bookingService.paymentReviews());
    }

    @PostMapping("/{id}/record-refund")
    @PreAuthorize("hasAuthority('booking:update') and hasAnyRole('STAFF','OWNER','ADMIN')")
    public ApiResponse<BookingResponse> recordRefund(@AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID id, @Valid @RequestBody RefundRequest request) {
        return ApiResponse.ok(bookingService.recordRefund(principal.getId(), id, request.reference(),
                request.expectedAmount(), request.refundReference(), request.note()));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('booking:create')")
    public ResponseEntity<ApiResponse<BookingResponse>> create(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateBookingRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created(bookingService.create(principal.getId(), request)));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('booking:read')")
    public ResponseEntity<ApiResponse<PageResponse<BookingResponse>>> list(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) BookingStatus status,
            @RequestParam(required = false) UUID petId,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(
                Math.max(page, 0), Math.min(Math.max(size, 1), 50),
                Sort.by("createdAt").descending());
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.from(
                bookingService.list(principal.getId(), status, petId, customerId, pageable))));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('booking:read')")
    public ResponseEntity<ApiResponse<BookingResponse>> get(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.ok(bookingService.get(principal.getId(), id)));
    }

    public record MoveRequest(@NotNull UUID expectedSlotId, @NotNull UUID timeSlotId) {}

    @GetMapping("/by-shift/{shiftId}")
    @PreAuthorize("hasAuthority('schedule:write') and hasAuthority('booking:update')")
    public ApiResponse<List<BookingResponse>> forShift(@PathVariable UUID shiftId) {
        return ApiResponse.ok(bookingService.forShift(shiftId));
    }

    @GetMapping("/{id}/items/{itemId}/slots")
    @PreAuthorize("hasAnyAuthority('booking:create','booking:update')")
    public ApiResponse<AvailableSlotsResponse> moveOptions(@AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID id, @PathVariable UUID itemId, @RequestParam LocalDate date) {
        return ApiResponse.ok(bookingService.moveOptions(principal.getId(), id, itemId, date));
    }

    @PostMapping("/{id}/items/{itemId}/reschedule")
    @PreAuthorize("hasAnyAuthority('booking:create','booking:update')")
    public ApiResponse<BookingResponse> reschedule(@AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID id, @PathVariable UUID itemId, @Valid @RequestBody MoveRequest body) {
        return ApiResponse.ok(bookingService.reschedule(principal.getId(), id, itemId, body.expectedSlotId(), body.timeSlotId()));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('booking:update')")
    public ResponseEntity<ApiResponse<BookingResponse>> confirm(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.ok(bookingService.confirm(principal.getId(), id)));
    }

    @PostMapping("/{id}/start")
    @PreAuthorize("hasAnyAuthority('booking:update','booking:perform')")
    public ResponseEntity<ApiResponse<BookingResponse>> start(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.ok(bookingService.start(principal.getId(), id)));
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAnyAuthority('booking:update','booking:perform')")
    public ResponseEntity<ApiResponse<BookingResponse>> complete(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.ok(bookingService.complete(principal.getId(), id)));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('booking:cancel')")
    public ResponseEntity<ApiResponse<BookingResponse>> cancel(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody CancelRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                bookingService.cancel(principal.getId(), id, request.reason())));
    }

    @PostMapping("/{id}/check-cash")
    @PreAuthorize("hasAuthority('booking:update')")
    public ApiResponse<java.math.BigDecimal> checkCash(@PathVariable UUID id) {
        return ApiResponse.ok(bookingService.checkCounterPayment(id));
    }

    @PostMapping("/{id}/mark-paid")
    @PreAuthorize("hasAuthority('booking:update')")
    public ResponseEntity<ApiResponse<BookingResponse>> markPaid(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.ok(
                bookingService.markPaidAtCounter(principal.getId(), id)));
    }

    @PostMapping("/{id}/report")
    @PreAuthorize("hasRole('CUSTOMER') and hasAuthority('booking:report')")
    public ResponseEntity<ApiResponse<BookingResponse>> report(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id,
            @Valid @RequestBody ReportIssueRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                bookingService.reportIssue(principal.getId(), id, request.message())));
    }
}

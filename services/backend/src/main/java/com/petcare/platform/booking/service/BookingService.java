package com.petcare.platform.booking.service;

import com.petcare.platform.invoice.repository.InvoiceRepository;
import com.petcare.platform.invoice.domain.InvoiceStatus;
import com.petcare.platform.booking.event.BookingEventData;
import com.petcare.platform.common.event.RabbitMQQueues;
import com.petcare.platform.common.outbox.OutboxService;
import java.time.OffsetDateTime;
import com.petcare.platform.booking.domain.Booking;
import com.petcare.platform.booking.domain.BookingItem;
import com.petcare.platform.booking.domain.BookingStatus;
import com.petcare.platform.booking.domain.BookingStatusHistory;
import com.petcare.platform.booking.domain.PaymentStatus;
import com.petcare.platform.booking.dto.BookingItemRequest;
import com.petcare.platform.booking.dto.BookingResponse;
import com.petcare.platform.booking.dto.BookingResponse.ItemResponse;
import com.petcare.platform.booking.dto.CreateBookingRequest;
import com.petcare.platform.booking.repository.BookingItemRepository;
import com.petcare.platform.booking.repository.BookingRepository;
import com.petcare.platform.booking.repository.BookingStatusHistoryRepository;
import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.common.exception.ConflictException;
import com.petcare.platform.common.exception.ResourceNotFoundException;
import com.petcare.platform.common.security.SecurityUtils;
import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.user.repository.UserRepository;
import com.petcare.platform.promotion.domain.Promotion;
import com.petcare.platform.promotion.dto.AppliedPromotion;
import com.petcare.platform.promotion.repository.PromotionRepository;
import com.petcare.platform.promotion.service.PromotionService;
import com.petcare.platform.schedule.domain.Schedule;
import com.petcare.platform.schedule.domain.TimeSlot;
import com.petcare.platform.schedule.service.SlotWindow;
import com.petcare.platform.schedule.service.ServiceHours;
import com.petcare.platform.schedule.repository.ScheduleRepository;
import com.petcare.platform.schedule.repository.TimeSlotRepository;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import com.petcare.platform.staff.domain.Staff;
import com.petcare.platform.staff.repository.StaffRepository;
import com.petcare.platform.loyalty.service.LoyaltyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import com.petcare.platform.schedule.service.ScheduleService;
import com.petcare.platform.schedule.dto.AvailableSlotsResponse;
import com.petcare.platform.schedule.dto.AvailableSlotsResponse.StaffSlots;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class BookingService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    // Máy trạng thái (hợp đồng API, mục H.4)
    private static final Map<BookingStatus, Set<BookingStatus>> ALLOWED = Map.of(
            BookingStatus.PENDING, Set.of(BookingStatus.CONFIRMED, BookingStatus.CANCELLED),
            BookingStatus.CONFIRMED, Set.of(BookingStatus.IN_PROGRESS, BookingStatus.CANCELLED),
            BookingStatus.IN_PROGRESS, Set.of(BookingStatus.COMPLETED, BookingStatus.CANCELLED));

    private final java.time.Clock clock;
    private final InvoiceRepository invoiceRepository;
    private final BookingRepository bookingRepository;
    private final BookingItemRepository itemRepository;
    private final BookingStatusHistoryRepository historyRepository;
    private final PetRepository petRepository;
    private final UserRepository userRepository;
    private final CareServiceRepository careServiceRepository;
    private final StaffRepository staffRepository;
    private final ScheduleService scheduleService;
    private final ScheduleRepository scheduleRepository;
    private final TimeSlotRepository timeSlotRepository;
    private final OutboxService outboxService;
    private final PromotionService promotionService;
    private final PromotionRepository promotionRepository;
    private final LoyaltyService loyaltyService;
    private final BookingPaymentLedger paymentLedger;
    private final CounterPaymentClient counterPayments;
    private final BookingMessages bookingMessages;
    private final com.petcare.platform.servicecatalog.service.CatalogService catalogService;

    private record PlannedItem(CareService service, UUID slotId, List<UUID> reservedSlots, UUID staffId, UUID preference, String notes) {}

    public record Quote(BigDecimal subtotal, BigDecimal total, int durationMinutes, int memberPercent) {}

    @Transactional(readOnly = true)
    public Quote quote(UUID customer, UUID petId, List<UUID> ids, String code) {
        petRepository.findByIdAndActiveTrue(petId).filter(pet -> customer.equals(pet.getOwnerId()))
                .orElseThrow(() -> new ResourceNotFoundException("Pet", petId));
        var services = catalogService.selection(ids);
        var subtotal = services.stream().map(CareService::getBasePrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        var amount = subtotal;
        if (code != null && !code.isBlank()) {
            var promotion = promotionService.validate(code, subtotal, customer);
            if (!promotion.valid()) throw new BusinessException(promotion.message());
            amount = promotion.finalAmount();
        }
        int percent = loyaltyService.previewDiscountPercent(customer);
        return new Quote(subtotal, amount.subtract(memberDiscount(amount, percent)),
                services.stream().mapToInt(CareService::getDurationMinutes).sum(), percent);
    }

    private static BigDecimal memberDiscount(BigDecimal amount, int percent) {
        return amount.multiply(BigDecimal.valueOf(percent))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
    }

    // ─── Đặt lịch ──────────────────────────────────────────────────────────

    @Transactional
    public BookingResponse create(UUID customerId, CreateBookingRequest request) {
        return create(customerId, request, false);
    }

    private BookingResponse create(UUID customerId, CreateBookingRequest request, boolean walkIn) {
        Pet pet = petRepository.lockForBooking(request.petId()).filter(Pet::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Pet", request.petId()));
        if (!pet.getOwnerId().equals(customerId)) {
            throw new AccessDeniedException("Access denied");
        }

        List<CareService> services = catalogService.selection(request.items().stream().map(BookingItemRequest::serviceId).toList());
        List<PlannedItem> planned = planItems(request, services, walkIn);

        // 2. Giữ chỗ nguyên tử, theo thứ tự id để tránh khóa chéo giữa hai giao dịch
        List<UUID> reservations = planned.stream().flatMap(item -> item.reservedSlots().stream()).toList();
        if (reservations.stream().distinct().count() != reservations.size()) {
            throw new BusinessException("Booking services overlap in time");
        }
        reservations.stream().sorted().forEach(slotId -> {
            if (timeSlotRepository.markBooked(slotId) == 0) {
                throw new ConflictException("SLOT_ALREADY_BOOKED");
            }
        });

        // 3. Lưu lịch hẹn, giá được chụp lại từ dịch vụ
        BigDecimal subtotal = planned.stream()
                .map(p -> p.service().getBasePrice())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Booking booking = new Booking();
        booking.setCustomerId(customerId);
        booking.setPetId(request.petId());
        booking.setNotes(request.notes());
        booking.setTotalAmount(subtotal);
        booking = bookingRepository.save(booking);

        // 4. Áp mã giảm giá (nếu có). Server luôn tự tính lại số tiền.
        if (request.promotionCode() != null && !request.promotionCode().isBlank()) {
            AppliedPromotion applied = promotionService.reserve(
                    request.promotionCode(), subtotal, booking.getId(), customerId);
            booking.setPromotionId(applied.promotionId());
            booking.setDiscountAmount(applied.discountAmount());
            booking.setTotalAmount(applied.finalAmount());
            booking = bookingRepository.save(booking);
        }

        // Snapshot the member benefit when the appointment is created. Every later
        // payment method and the invoice now use the same authoritative amount.
        int memberPercent = loyaltyService.getDiscountPercent(
                loyaltyService.getOrCreateAccount(customerId).getTier());
        if (memberPercent > 0) {
            BigDecimal memberDiscount = memberDiscount(booking.getTotalAmount(), memberPercent);
            booking.setDiscountAmount(booking.getDiscountAmount().add(memberDiscount));
            booking.setTotalAmount(booking.getTotalAmount().subtract(memberDiscount));
            booking = bookingRepository.save(booking);
        }

        for (PlannedItem p : planned) {
            BookingItem item = new BookingItem();
            item.setBookingId(booking.getId());
            item.setServiceId(p.service().getId());
            item.setStaffId(p.staffId());
            item.setPreferredStaffId(p.preference());
            item.setTimeSlotId(p.slotId());
            item.setReservedSlotIds(new java.util.HashSet<>(p.reservedSlots()));
            item.setUnitPrice(p.service().getBasePrice());
            item.setNotes(p.notes());
            itemRepository.save(item);
        }
                historyRepository.save(new BookingStatusHistory(
                booking.getId(), null, BookingStatus.PENDING, customerId, null));

        BookingResponse response = toResponses(List.of(booking)).get(0);
        recordEvent(response, RabbitMQQueues.BOOKING_CREATED, null);
        return response;
    }


    private UUID preference(BookingItemRequest item) {
        return item.preferredStaffId() != null ? item.preferredStaffId() : item.staffId();
    }

    private record BookingAnchor(Instant start, UUID resourceId, TimeSlot original) {}

    private BookingAnchor bookingAnchor(BookingItemRequest item, boolean walkIn) {
        TimeSlot slot = timeSlotRepository.findById(item.timeSlotId()).orElse(null);
        Instant start = item.slotStart();
        UUID resource = item.resourceId();
        if (slot == null) {
            if (start == null) throw new ResourceNotFoundException("Time slot", item.timeSlotId());
            if (walkIn || preference(item) != null) throw new ConflictException("SLOT_CHANGED");
        } else {
            if (slot.getScheduleId() == null) throw new BusinessException("Slot does not belong to a schedule");
            if ((start != null && !start.equals(slot.getStartTime()))
                    || (resource != null && !resource.equals(slot.getResourceId())))
                throw new ConflictException("SLOT_CHANGED");
            start = slot.getStartTime();
            resource = slot.getResourceId();
        }
        if (!start.isAfter(clock.instant())) throw new BusinessException("Slot is in the past");
        return new BookingAnchor(start, resource, slot);
    }

    private Window chooseWindow(UUID petId, BookingAnchor anchor, List<UUID> services, List<Integer> durations, UUID preferred, boolean walkIn) {
        int minutes = durations.stream().mapToInt(Integer::intValue).sum();
        Instant end = anchor.start().plusSeconds(minutes * 60L);
        if (!ServiceHours.contains(anchor.start(), end))
            throw new BusinessException("Dịch vụ phải hoàn tất trong 08:00–11:30 hoặc 13:00–16:30.");
        if (!timeSlotRepository.busySlotsForPet(petId, anchor.start(), end, null).isEmpty())
            throw new ConflictException("PET_ALREADY_BOOKED");
        if (!walkIn && preferred == null) {
            // The anchor supplies the hour only. Its shift/worker may have closed since the page loaded.
            var candidates = windowsAt(anchor.start(), anchor.resourceId(), services, durations, Set.of(), true);
            if (candidates.isEmpty()) {
                if (anchor.original() == null || !timeSlotRepository.existsById(anchor.original().getId()))
                    throw new ConflictException("SLOT_CHANGED");
                var shift = scheduleRepository.findById(anchor.original().getScheduleId())
                        .orElseThrow(() -> new ConflictException("SLOT_CHANGED"));
                if (services.stream().anyMatch(id -> staffRepository.findBookable(shift.getStaffId(), id).isEmpty()))
                    throw new BusinessException("Không có nhân viên đủ điều kiện nhận các dịch vụ này.");
                if (shift.isAvailable()) throw new BusinessException("Not enough consecutive slots for this service");
                throw new ConflictException("SLOT_ALREADY_BOOKED");
            }
            return candidates.stream()
                    .filter(w -> scheduleRepository.lockForBooking(w.scheduleId()).map(Schedule::isAvailable).orElse(false))
                    .filter(w -> timeSlotRepository.lockFreeSlots(w.ids()).size() == w.ids().size())
                    .findFirst().orElseThrow(() -> new ConflictException("SLOT_ALREADY_BOOKED"));
        }
        TimeSlot original = anchor.original();
        Schedule shift = scheduleRepository.lockForBooking(original.getScheduleId()).orElseThrow(() -> new ConflictException("SLOT_CHANGED"));
        if (!shift.isAvailable()) throw new ConflictException("Schedule is not available");
        if (preferred != null && !preferred.equals(shift.getStaffId()))
            throw new BusinessException("Khung giờ không thuộc người được yêu cầu.");
        if (services.stream().anyMatch(id -> staffRepository.findBookable(shift.getStaffId(), id).isEmpty()))
            throw new BusinessException("Nhân viên không thể nhận các dịch vụ này.");
        var ordered = timeSlotRepository.findByScheduleIdInOrderByStartTimeAsc(List.of(shift.getId()));
        if (ordered.stream().noneMatch(s -> s.getId().equals(original.getId()))) throw new ConflictException("SLOT_CHANGED");
        var portions = SlotWindow.split(SlotWindow.covering(ordered, original, minutes), durations);
        if (portions.isEmpty()) throw new BusinessException("Not enough consecutive slots for this service");
        var window = new Window(shift.getId(), shift.getStaffId(), null, portions);
        var ids = window.ids();
        if (timeSlotRepository.lockFreeSlots(ids).size() != ids.size()) throw new ConflictException("SLOT_ALREADY_BOOKED");
        return window;
    }

    private List<PlannedItem> planItems(CreateBookingRequest request, List<CareService> services, boolean walkIn) {
        List<PlannedItem> planned = new ArrayList<>();
        if (request.schedulingMode() == CreateBookingRequest.SchedulingMode.SEQUENTIAL) {
            BookingItemRequest first = request.items().getFirst();
            UUID preferred = preference(first);
            if (request.items().stream().anyMatch(i -> !i.timeSlotId().equals(first.timeSlotId())
                    || !Objects.equals(i.slotStart(), first.slotStart()) || !Objects.equals(i.resourceId(), first.resourceId())
                    || !Objects.equals(preference(i), preferred)
                    || (i.staffId() != null && !Objects.equals(i.staffId(), preferred))))
                throw new BusinessException("Các dịch vụ liên tiếp cần cùng giờ bắt đầu và người phụ trách mong muốn.");
            Window chosen = chooseWindow(request.petId(), bookingAnchor(first, walkIn), services.stream().map(CareService::getId).toList(),
                    services.stream().map(CareService::getDurationMinutes).toList(), preferred, walkIn);
            for (int index = 0; index < services.size(); index++) {
                var ids = chosen.portions().get(index);
                planned.add(new PlannedItem(services.get(index), ids.getFirst(), ids, walkIn ? chosen.staffId() : null,
                        walkIn ? null : preferred, request.items().get(index).notes()));
            }
        } else {
            var byService = services.stream().collect(Collectors.toMap(CareService::getId, s -> s));
            var anchors = request.items().stream().collect(Collectors.toMap(BookingItemRequest::serviceId, i -> bookingAnchor(i, walkIn)));
            var ordered = request.items().stream().sorted(Comparator.comparing(i -> anchors.get(i.serviceId()).start())).toList();
            Instant previousEnd = null;
            for (var item : ordered) {
                CareService service = byService.get(item.serviceId());
                BookingAnchor anchor = anchors.get(item.serviceId());
                if (previousEnd != null && anchor.start().isBefore(previousEnd))
                    throw new BusinessException("Booking services overlap in time");
                previousEnd = anchor.start().plusSeconds(service.getDurationMinutes() * 60L);
                if (item.staffId() != null && !Objects.equals(item.staffId(), preference(item)))
                    throw new BusinessException("Khung giờ không thuộc người được yêu cầu.");
                Window chosen = chooseWindow(request.petId(), anchor, List.of(service.getId()), List.of(service.getDurationMinutes()), preference(item), walkIn);
                var ids = chosen.portions().getFirst();
                planned.add(new PlannedItem(service, ids.getFirst(), ids, walkIn ? chosen.staffId() : null,
                        walkIn ? null : preference(item), item.notes()));
            }
        }
        return planned;
    }

    // ─── Xem ───────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<BookingResponse> list(UUID userId, BookingStatus status, UUID petId,
                                      UUID customerId, Pageable pageable) {
        // Khách hàng chỉ thấy lịch của mình; phía phòng khám được lọc theo customerId
        final UUID ownerFilter = isClinicSide() ? customerId : userId;

        Specification<Booking> spec = (root, query, cb) -> cb.conjunction();
        if (ownerFilter != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("customerId"), ownerFilter));
        }
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (petId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("petId"), petId));
        }

        Page<Booking> page = bookingRepository.findAll(spec, pageable);
        return new PageImpl<>(toResponses(page.getContent()), pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public BookingResponse get(UUID userId, UUID id) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        if (!isClinicSide() && !booking.getCustomerId().equals(userId)) {
            throw new ResourceNotFoundException("Booking", id);
        }
        return toResponses(List.of(booking)).get(0);
    }

    // ─── Đổi trạng thái ────────────────────────────────────────────────────

    @Transactional
    public BookingResponse confirm(UUID userId, UUID id) {
        return transition(userId, id, BookingStatus.CONFIRMED, null);
    }

    @Transactional
    public BookingResponse start(UUID userId, UUID id) {
        return transition(userId, id, BookingStatus.IN_PROGRESS, null);
    }

    @Transactional
    public BookingResponse complete(UUID userId, UUID id) {
        return transition(userId, id, BookingStatus.COMPLETED, null);
    }

    @Transactional
    public BookingResponse cancel(UUID userId, UUID id, String reason) {
        return transition(userId, id, BookingStatus.CANCELLED, reason);
    }

    @Transactional
    public BookingResponse markNoShow(UUID userId, UUID id) {
        if (!SecurityUtils.hasAnyRole("STAFF", "OWNER", "ADMIN")
                || !SecurityUtils.hasPermission("booking:update")) {
            throw new AccessDeniedException("Access denied");
        }
        Booking booking = bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        List<BookingItem> items = itemRepository.findByBookingId(id);
        if (items.stream().anyMatch(item -> item.getCheckedInAt() != null)) {
            throw new ConflictException("BOOKING_CUSTOMER_ALREADY_CHECKED_IN");
        }
        List<UUID> slotIds = items.stream().map(BookingItem::getTimeSlotId).distinct().toList();
        Instant earliest = timeSlotRepository.findAllById(slotIds).stream()
                .map(TimeSlot::getStartTime).min(Comparator.naturalOrder()).orElse(null);
        Instant now = clock.instant();
        if (!BookingNoShowPolicy.canMarkNoShow(booking.getStatus(), earliest, now)) {
            throw new ConflictException("BOOKING_NOT_ELIGIBLE_FOR_NO_SHOW");
        }
        booking.setStatus(BookingStatus.NO_SHOW);
        items.forEach(item -> item.setStatus(BookingStatus.NO_SHOW));
        List<UUID> reserved = items.stream().flatMap(item -> reservedSlots(item).stream()).distinct().toList();
        if (!reserved.isEmpty()) timeSlotRepository.release(reserved);
        promotionService.release(id);
        historyRepository.save(new BookingStatusHistory(
                id, BookingStatus.CONFIRMED, BookingStatus.NO_SHOW, userId, "Khách không đến"));
        BookingResponse response = toResponses(List.of(booking)).getFirst();
        recordEvent(response, RabbitMQQueues.BOOKING_NO_SHOW, null);
        return response;
    }

    // ─── Thanh toán & phản hồi của phòng khám ─────────────────────────────

    private Booking counterBooking(UUID id, boolean retry) {
        if (!SecurityUtils.hasAnyRole("STAFF", "OWNER", "ADMIN")) {
            throw new AccessDeniedException("Access denied");
        }
        Booking booking = bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        if (booking.getPaymentStatus() == PaymentStatus.PAID) {
            if (!"CASH".equals(booking.getPaymentMethod())) {
                throw new ConflictException("Lịch hẹn đã được thanh toán trực tuyến. Không thu thêm tiền mặt.");
            }
            if (!retry) throw new ConflictException("Lịch hẹn đã thu tiền mặt. Không thu lại.");
            return booking;
        }
        if (Set.of(BookingStatus.CANCELLED, BookingStatus.NO_SHOW).contains(booking.getStatus())) {
            throw new BusinessException("Không thể thu tiền cho lịch đã hủy hoặc khách không đến.");
        }

        var summary = paymentLedger.summary(booking);
        if (booking.getPaymentStatus() != PaymentStatus.UNPAID
                || summary.paidAmount().signum() > 0 || summary.reviewRequired()) {
            throw new ConflictException("Đã có giao dịch chuyển khoản hoặc khoản cần đối soát. Không thu lại toàn bộ bằng tiền mặt.");
        }
        counterPayments.requireAvailable(id, invoiceRepository.findByBookingId(id).map(invoice -> invoice.getId()).orElse(null));
        return booking;
    }

    @Transactional
    public BigDecimal checkCounterPayment(UUID id) {
        return counterBooking(id, false).getTotalAmount();
    }

    @Transactional
    public BookingResponse markPaidAtCounter(UUID userId, UUID id) {
        Booking booking = counterBooking(id, true);
        if (booking.getPaymentStatus() == PaymentStatus.PAID) return toResponses(List.of(booking)).getFirst();
        paymentLedger.receive(booking, "CASH:" + id, booking.getTotalAmount());
        boolean autoConfirm = applyPayment(booking, userId, "CASH", null, clock.instant());
        BookingResponse response = toResponses(List.of(booking)).get(0);
        if (autoConfirm) {
            recordEvent(response, RabbitMQQueues.BOOKING_CONFIRMED, null);
        }
        recordEvent(response, RabbitMQQueues.BOOKING_PAID, null);
        return response;
    }

    /**
     * Applies a {@code payment.completed} event from the payment service.
     * Compatibility entry point for an event without a separate cumulative receipt.
     */
    @Transactional
    public boolean applyOnlinePayment(UUID id, String orderCode, BigDecimal amount, Instant paidAt) {
        return receiveOnlinePayment(id, orderCode, amount, amount, paidAt);
    }

    @Transactional
    public boolean receiveOnlinePayment(UUID id, String orderCode, BigDecimal expectedAmount,
                                        BigDecimal receivedAmount, Instant paidAt) {
        if (orderCode == null || orderCode.isBlank() || orderCode.length() > 50
                || receivedAmount == null || receivedAmount.signum() <= 0 || expectedAmount == null
                || expectedAmount.signum() <= 0) throw new IllegalArgumentException("Invalid payment receipt");
        Booking booking = bookingRepository.findByIdForUpdate(id).orElse(null);
        if (booking == null) {
            log.warn("payment.completed for unknown booking {}", id);
            return false;
        }
        paymentLedger.receive(booking, orderCode, receivedAmount);
        var receipt = paymentLedger.receipts(id).stream().filter(r -> r.reference().equals(orderCode)).findFirst().orElseThrow();
        BigDecimal net = receipt.receivedAmount().subtract(receipt.refundedAmount());
        boolean closed = Set.of(BookingStatus.CANCELLED, BookingStatus.NO_SHOW).contains(booking.getStatus());
        boolean sameOrder = orderCode.equals(booking.getPaymentOrderCode());
        boolean eligible = expectedAmount.compareTo(booking.getTotalAmount()) == 0
                && !closed && booking.getPaymentStatus() != PaymentStatus.REFUNDED
                && !"CASH".equals(booking.getPaymentMethod())
                && (booking.getPaymentOrderCode() == null || sameOrder);
        boolean alreadyPaid = booking.getPaymentStatus() == PaymentStatus.PAID;
        BigDecimal allocation = (eligible || (sameOrder && alreadyPaid && booking.getStatus() != BookingStatus.CANCELLED))
                ? booking.getTotalAmount() : BigDecimal.ZERO;
        paymentLedger.review(booking, orderCode, allocation,
                closed ? "CANCELLED_PAYMENT" : eligible ? "EXTRA_PAYMENT" : "DUPLICATE_OR_MISMATCH");
        if (!eligible || alreadyPaid || net.signum() == 0) return false;
        if (net.compareTo(booking.getTotalAmount()) < 0) {
            booking.setPaymentStatus(PaymentStatus.PARTIALLY_PAID);
            booking.setPaymentMethod("ONLINE");
            booking.setPaymentOrderCode(orderCode);
            invoiceRepository.findByBookingId(id).ifPresent(i -> i.setStatus(InvoiceStatus.PARTIALLY_PAID));
            return false;
        }

        Instant paidTime = paidAt != null ? paidAt : clock.instant();
        boolean autoConfirm = applyPayment(
                booking, booking.getCustomerId(), "ONLINE", orderCode, paidTime);
        BookingResponse response = toResponses(List.of(booking)).get(0);
        if (autoConfirm) {
            recordEvent(response, RabbitMQQueues.BOOKING_CONFIRMED, null);
        }
        recordEvent(response, RabbitMQQueues.BOOKING_PAID, null);
        return true;
    }

    @Transactional(readOnly = true)
    public List<BookingPaymentLedger.Review> paymentReviews() {
        requireFinance();
        return paymentLedger.pending();
    }

    @Transactional
    public BookingResponse recordRefund(UUID actor, UUID id, String reference, BigDecimal expectedAmount,
                                        String refundReference, String note) {
        requireFinance();
        Booking booking = bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        paymentLedger.recordRefund(booking, actor, reference, expectedAmount, refundReference, note);
        if (paymentLedger.summary(booking).paidAmount().signum() == 0
                && booking.getPaymentStatus() != PaymentStatus.UNPAID) {
            booking.setPaymentStatus(PaymentStatus.REFUNDED);
            invoiceRepository.findByBookingId(id).ifPresent(i -> i.setStatus(InvoiceStatus.REFUNDED));
        }
        return toResponses(List.of(booking)).getFirst();
    }

    private void requireFinance() {
        if (!SecurityUtils.hasAnyRole("STAFF", "OWNER", "ADMIN") || !SecurityUtils.hasPermission("booking:update"))
            throw new AccessDeniedException("Access denied");
    }

    @Transactional
    public BookingResponse reportIssue(UUID customerId, UUID id, String message) {
        Booking booking = lockVisit(id);
        if (!booking.getCustomerId().equals(customerId)) throw new AccessDeniedException("Access denied");
        bookingMessages.append(id, message.strip());
        return toResponses(List.of(booking)).get(0);
    }

    private boolean applyPayment(Booking booking, UUID actorId, String method,
                                 String orderCode, Instant paidAt) {
        boolean autoConfirm = booking.getStatus() == BookingStatus.PENDING;
        booking.setPaymentStatus(PaymentStatus.PAID);
        booking.setPaymentMethod(method);
        booking.setPaidAt(paidAt);
        booking.setPaymentOrderCode(orderCode);
        if (autoConfirm) {
            booking.setStatus(BookingStatus.CONFIRMED);
            itemRepository.findByBookingId(booking.getId())
                    .forEach(i -> i.setStatus(BookingStatus.CONFIRMED));
            historyRepository.save(new BookingStatusHistory(
                    booking.getId(), BookingStatus.PENDING, BookingStatus.CONFIRMED,
                    actorId, null));
        }
        invoiceRepository.findByBookingId(booking.getId()).ifPresent(invoice -> {
            if (invoice.getStatus() != InvoiceStatus.PAID) {
                invoice.setStatus(InvoiceStatus.PAID);
                invoiceRepository.save(invoice);
            }
        });
        bookingRepository.save(booking);
        promotionService.consume(booking.getId());
        syncCompletedBookingLoyalty(booking);

        return autoConfirm;
    }

    @Transactional
    public BookingResponse walkIn(UUID receptionist, UUID customer, CreateBookingRequest request) {
        if (request.items().size() > 1 && request.schedulingMode() != CreateBookingRequest.SchedulingMode.SEQUENTIAL)
            throw new BusinessException("Các dịch vụ tại quầy phải được thực hiện liên tiếp.");
        BookingResponse created = create(customer, request, true);
        for (ItemResponse item : created.items()) checkIn(receptionist, created.id(), item.id(), item.timeSlotId());
        return get(receptionist, created.id());
    }

    private Booking lockVisit(UUID id) {
        return bookingRepository.findByIdForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("Booking", id));
    }

    private BookingItem visitItem(List<BookingItem> items, UUID itemId) {
        return items.stream().filter(i -> i.getId().equals(itemId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Booking item", itemId));
    }

    @Transactional
    public void checkIn(UUID userId, UUID id, UUID itemId, UUID expectedSlot) {
        Booking booking = lockVisit(id);
        BookingItem item = visitItem(itemRepository.findByBookingId(id), itemId);
        if (!expectedSlot.equals(item.getTimeSlotId()) || item.getStatus() == BookingStatus.CANCELLED) {
            throw new ConflictException("Lịch đã thay đổi. Vui lòng tải lại hàng đợi.");
        }
        if (item.getStaffId() == null) throw new ConflictException("Cần phân công trước khi tiếp đón.");
        if (item.getCheckedInAt() != null) return;
        if (!Set.of(BookingStatus.PENDING, BookingStatus.CONFIRMED).contains(item.getStatus())) {
            throw new ConflictException("Dịch vụ đã bắt đầu hoặc kết thúc.");
        }
        TimeSlot slot = timeSlotRepository.findById(expectedSlot)
                .orElseThrow(() -> new ResourceNotFoundException("Time slot", expectedSlot));
        if (!slot.getStartTime().atZone(ZONE).toLocalDate().equals(LocalDate.ofInstant(clock.instant(), ZONE))) {
            throw new BusinessException("Chỉ tiếp đón vào ngày đã hẹn.");
        }
        if (booking.getStatus() == BookingStatus.PENDING) {
            transition(userId, id, BookingStatus.CONFIRMED, null);
        }
        item.setCheckedInAt(clock.instant());
        item.setCheckedInBy(userId);
    }

    @Transactional
    public void attend(UUID userId, UUID id, UUID itemId, boolean complete, String careResult) {
        Booking booking = lockVisit(id);
        List<BookingItem> items = itemRepository.findByBookingId(id);
        BookingItem item = visitItem(items, itemId);
        if (item.getStaffId() == null || staffRepository.findByIdAndActiveTrue(item.getStaffId())
                .filter(s -> userId.equals(s.getUserId())).isEmpty()) {
            throw new AccessDeniedException("Bạn chưa được phân công dịch vụ này.");
        }
        BookingStatus next = complete ? BookingStatus.COMPLETED : BookingStatus.IN_PROGRESS;
        String note = careResult == null || careResult.isBlank() ? null : careResult.strip();
        if (item.getStatus() == next) {
            if (complete && note != null && !note.equals(item.getCareResult())) {
                throw new ConflictException("Dịch vụ đã hoàn tất. Ghi nhận mới chưa được lưu.");
            }
            return;
        }
        if (complete) {
            if (item.getStatus() != BookingStatus.IN_PROGRESS) throw new ConflictException("Dịch vụ chưa bắt đầu.");
            item.setCompletedAt(clock.instant());
            item.setCareResult(note);
        } else {
            if (item.getStatus() != BookingStatus.CONFIRMED || item.getCheckedInAt() == null) {
                throw new ConflictException("Lễ tân cần xác nhận khách đã đến trước khi bắt đầu.");
            }
            TimeSlot slot = timeSlotRepository.findById(item.getTimeSlotId())
                    .orElseThrow(() -> new ResourceNotFoundException("Time slot", item.getTimeSlotId()));
            Instant now = clock.instant();
            if (slot.getStartTime().isAfter(now)) reserveEarlyStart(booking, items, item, slot, now);
            item.setStartedAt(now);
        }
        item.setStatus(next);
        BookingStatus from = booking.getStatus();
        if (from == next || (complete && items.stream().anyMatch(i -> i.getStatus() != BookingStatus.COMPLETED))) return;
        booking.setStatus(next);
        historyRepository.save(new BookingStatusHistory(id, from, next, userId, null));
        if (complete) syncCompletedBookingLoyalty(booking);
        recordEvent(toResponses(List.of(booking)).getFirst(), routingKeyFor(next), null);
    }

    private void reserveEarlyStart(Booking booking, List<BookingItem> items, BookingItem item, TimeSlot anchor, Instant now) {
        petRepository.lockForBooking(booking.getPetId()).orElseThrow();
        var shift = scheduleRepository.lockForUpdate(anchor.getScheduleId())
                .filter(s -> s.isAvailable() && s.getStaffId().equals(item.getStaffId())
                        && s.getWorkDate().equals(now.atZone(ZONE).toLocalDate()))
                .orElseThrow(() -> new ConflictException("Chưa có ca làm phù hợp để bắt đầu sớm."));
        if (itemRepository.existsByStaffIdAndStatus(item.getStaffId(), BookingStatus.IN_PROGRESS))
            throw new ConflictException("Bạn đang thực hiện dịch vụ khác.");

        var original = timeSlotRepository.findAllById(reservedSlots(item));
        var plannedEnd = original.stream().map(TimeSlot::getEndTime).max(Instant::compareTo).orElseThrow();
        var end = now.plus(Duration.between(anchor.getStartTime(), plannedEnd));
        if (!ServiceHours.contains(now, end))
            throw new BusinessException("Không đủ thời gian thực hiện dịch vụ trong giờ phục vụ.");
        // The original reservation already covers the portion after the scheduled start.
        var until = end.isBefore(anchor.getStartTime()) ? end : anchor.getStartTime();
        if (!timeSlotRepository.busySlotsForPet(booking.getPetId(), now, until, item.getId()).isEmpty())
            throw new ConflictException("Thú cưng đang có lịch dịch vụ khác trong khoảng giờ này.");
        var completed = items.stream().filter(i -> i.getStatus() == BookingStatus.COMPLETED)
                .flatMap(i -> reservedSlots(i).stream()).collect(Collectors.toSet());
        var extra = new ArrayList<UUID>();
        var cursor = now;
        for (var slot : timeSlotRepository.findByScheduleIdInOrderByStartTimeAsc(List.of(shift.getId()))) {
            if (!slot.getEndTime().isAfter(cursor) || !Objects.equals(slot.getResourceId(), anchor.getResourceId())) continue;
            if (slot.getStartTime().isAfter(cursor)) break;
            if (!completed.contains(slot.getId())) extra.add(slot.getId());
            cursor = slot.getEndTime();
            if (!cursor.isBefore(until)) break;
        }
        if (cursor.isBefore(until)) throw new ConflictException("Ca làm không đủ thời gian để bắt đầu sớm.");
        extra.stream().sorted().forEach(id -> {
            if (timeSlotRepository.markBooked(id) == 0)
                throw new ConflictException("Bạn có lịch khác trong khoảng giờ này. Chưa thể bắt đầu sớm.");
        });
        item.getReservedSlotIds().add(anchor.getId());
        item.getReservedSlotIds().addAll(extra);
    }

    private BookingResponse transition(UUID userId, UUID id, BookingStatus to, String reason) {
        Booking booking = bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));

        boolean clinic = isClinicSide() || (SecurityUtils.hasRole("VETERINARIAN")
                && (to == BookingStatus.IN_PROGRESS || to == BookingStatus.COMPLETED));
        if (!clinic && !booking.getCustomerId().equals(userId)) {
            throw new ResourceNotFoundException("Booking", id);
        }

        BookingStatus from = booking.getStatus();
        List<BookingItem> items = itemRepository.findByBookingId(id);
        if (items.size() > 1 && (to == BookingStatus.IN_PROGRESS || to == BookingStatus.COMPLETED)) {
            if (!clinic) throw new AccessDeniedException("Access denied");
            return advanceAssignedItems(userId, booking, items, to == BookingStatus.COMPLETED);
        }
        if (!ALLOWED.getOrDefault(from, Set.of()).contains(to)) {
            throw new ConflictException("BOOKING_INVALID_TRANSITION");
        }
        // Khách hàng chỉ được hủy; xác nhận, bắt đầu, hoàn thành là việc của phòng khám
        if (to != BookingStatus.CANCELLED && !clinic) {
            throw new AccessDeniedException("Access denied");
        }

        if (to == BookingStatus.IN_PROGRESS || to == BookingStatus.COMPLETED) {
            if (items.stream().anyMatch(i -> i.getStaffId() == null)) {
                throw new ConflictException("Cần phân công trước khi bắt đầu dịch vụ.");
            }
            boolean assignedWorker = SecurityUtils.hasAnyRole("VETERINARIAN", "STAFF") && !SecurityUtils.hasAnyRole("OWNER", "ADMIN");
            if (assignedWorker || items.stream().anyMatch(i -> i.getCheckedInAt() != null)) {
                attend(userId, id, items.getFirst().getId(), to == BookingStatus.COMPLETED, null);
                return toResponses(List.of(booking)).getFirst();
            }
        }
        List<UUID> slotIds = items.stream()
                .flatMap(i -> reservedSlots(i).stream())
                .distinct()
                .toList();
        Instant earliest = timeSlotRepository.findAllById(slotIds).stream()
                .map(TimeSlot::getStartTime)
                .min(Comparator.naturalOrder())
                .orElse(null);

        if (to == BookingStatus.IN_PROGRESS && earliest != null && earliest.isAfter(clock.instant())) {
            throw new BusinessException("Cannot start before the appointment time");
        }

        if (to == BookingStatus.CANCELLED) {
            if (from == BookingStatus.IN_PROGRESS && !SecurityUtils.hasRole("ADMIN")) {
                throw new AccessDeniedException("Access denied");
            }
            if (!clinic && !BookingCancellationPolicy.canCustomerCancel(earliest, clock.instant())) {
                throw new BusinessException("Cancellation is only allowed at least 30 minutes before the appointment");
            }
            if (!clinic && items.stream().anyMatch(item -> item.getCheckedInAt() != null)) {
                throw new BusinessException("Bé đã được tiếp đón. Vui lòng liên hệ lễ tân để hủy lịch.");
            }
        }

        booking.setStatus(to);
        items.forEach(i -> i.setStatus(to));
        if (to == BookingStatus.COMPLETED || from == BookingStatus.COMPLETED) syncCompletedBookingLoyalty(booking);
        historyRepository.save(new BookingStatusHistory(
                id, from, to, userId, to == BookingStatus.CANCELLED ? reason : null));

        if (to == BookingStatus.CANCELLED) {
            paymentLedger.cancelled(booking);
            if (!slotIds.isEmpty()) {
                timeSlotRepository.release(slotIds);
            }
            promotionService.release(id);
        }
        BookingResponse response = toResponses(List.of(booking)).get(0);
        recordEvent(response, routingKeyFor(to), reason);
        return response;
    }

    private BookingResponse advanceAssignedItems(UUID userId, Booking booking, List<BookingItem> items, boolean complete) {
        var mine = items.stream().filter(item -> item.getStaffId() != null && staffRepository.findByIdAndActiveTrue(item.getStaffId())
                .filter(staff -> staff.getUserId().equals(userId)).isPresent()).toList();
        if (mine.isEmpty()) throw new AccessDeniedException("Bạn chưa được phân công dịch vụ này.");
        if (!Set.of(BookingStatus.CONFIRMED, BookingStatus.IN_PROGRESS, BookingStatus.COMPLETED).contains(booking.getStatus()))
            throw new ConflictException("BOOKING_INVALID_TRANSITION");
        var ready = mine.stream().filter(item -> complete ? item.getStatus() == BookingStatus.IN_PROGRESS
                : item.getStatus() == BookingStatus.CONFIRMED && item.getCheckedInAt() != null
                    && !timeSlotRepository.findById(item.getTimeSlotId()).orElseThrow().getStartTime().isAfter(clock.instant())).toList();
        if (ready.isEmpty() && !complete && mine.stream().noneMatch(i -> i.getStatus() == BookingStatus.IN_PROGRESS)) {
            ready = mine.stream().filter(i -> i.getStatus() == BookingStatus.CONFIRMED && i.getCheckedInAt() != null)
                    .min(Comparator.comparing(i -> timeSlotRepository.findById(i.getTimeSlotId()).orElseThrow().getStartTime()))
                    .stream().toList();
        }
        if (ready.isEmpty()) {
            boolean alreadyApplied = complete ? mine.stream().allMatch(i -> i.getStatus() == BookingStatus.COMPLETED)
                    : mine.stream().anyMatch(i -> i.getStatus() == BookingStatus.IN_PROGRESS);
            if (!alreadyApplied) throw new ConflictException("Chưa có dịch vụ được giao đủ điều kiện cập nhật. Kiểm tra tiếp đón và giờ hẹn.");
        }
        for (var item : ready) attend(userId, booking.getId(), item.getId(), complete, null);
        return toResponses(List.of(booking)).getFirst();
    }

    private void syncCompletedBookingLoyalty(Booking booking) {
        if (booking.getStatus() == BookingStatus.COMPLETED && booking.getPaymentStatus() == PaymentStatus.PAID) {
            bookingRepository.flush();
            loyaltyService.getOrCreateAccount(booking.getCustomerId());
        }
    }
    

    // ─── Hàm phụ ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<BookingResponse> forShift(UUID shiftId) {
        return toResponses(bookingRepository.findAllById(itemRepository.openBookingIdsForShift(shiftId,
                Set.of(BookingStatus.PENDING, BookingStatus.CONFIRMED))));
    }

    private record MoveContext(BookingItem item, Set<UUID> held, int minutes, UUID petId) {}

    private MoveContext prepareMove(Booking booking, UUID userId, UUID itemId) {
        boolean operator = isClinicSide() && SecurityUtils.hasPermission("booking:update");
        if (!operator && !booking.getCustomerId().equals(userId)) {
            throw new ResourceNotFoundException("Booking", booking.getId());
        }
        if (!Set.of(BookingStatus.PENDING, BookingStatus.CONFIRMED).contains(booking.getStatus())) {
            throw new ConflictException("Chỉ có thể đổi lịch đang chờ hoặc đã xác nhận.");
        }
        List<BookingItem> items = itemRepository.findByBookingId(booking.getId());
        BookingItem item = items.stream().filter(i -> i.getId().equals(itemId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Booking item", itemId));
        if (item.getCheckedInAt() != null) throw new ConflictException("Dịch vụ đã được tiếp đón.");
        Set<UUID> held = Set.copyOf(reservedSlots(item));
        List<TimeSlot> original = timeSlotRepository.findAllById(held);
        Instant start = original.stream().map(TimeSlot::getStartTime).min(Instant::compareTo)
                .orElseThrow(() -> new BusinessException("Lịch hẹn thiếu khung giờ gốc."));
        Instant now = clock.instant();
        if (!start.isAfter(now)) throw new BusinessException("Dịch vụ này đã đến giờ hẹn.");
        if (!operator && !BookingCancellationPolicy.canCustomerCancel(start, now)) {
            throw new BusinessException("Vui lòng liên hệ lễ tân để đổi lịch trong vòng 30 phút trước buổi hẹn.");
        }
        int minutes = Math.toIntExact(original.stream()
                .mapToLong(s -> Duration.between(s.getStartTime(), s.getEndTime()).toMinutes()).sum());
        return new MoveContext(item, held, minutes, booking.getPetId());
    }

    private AvailableSlotsResponse choices(MoveContext move, LocalDate date, UUID staffId) {
        var result = scheduleService.moveSlots(date, staffId, move.item().getServiceId(),
                move.minutes(), move.held(), move.petId(), move.item().getId());
        List<StaffSlots> staff = new ArrayList<>();
        for (StaffSlots group : result.staff()) {
            var slots = group.slots().stream().filter(slot -> !slot.slotId().equals(move.item().getTimeSlotId())).toList();
            if (!slots.isEmpty()) staff.add(new StaffSlots(group.staffId(), group.scheduleId(), group.staffName(),
                    group.workStart(), group.workEnd(), slots));
        }
        return new AvailableSlotsResponse(date, result.timezone(), staff);
    }

    @Transactional(readOnly = true)
    public AvailableSlotsResponse moveOptions(UUID userId, UUID id, UUID itemId, LocalDate date) {
        Booking booking = bookingRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        return choices(prepareMove(booking, userId, itemId), date, null);
    }

    @Transactional
    public BookingResponse reschedule(UUID userId, UUID id, UUID itemId, UUID expectedSlotId, UUID targetId) {
        Booking booking = bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        MoveContext move = prepareMove(booking, userId, itemId);
        BookingItem item = move.item();
        if (!expectedSlotId.equals(item.getTimeSlotId())) {
            throw new ConflictException("Lịch hẹn đã thay đổi. Vui lòng tải lại lịch hẹn.");
        }
        petRepository.lockForBooking(move.petId()).orElseThrow(() -> new ResourceNotFoundException("Pet", move.petId()));
        TimeSlot target = timeSlotRepository.findById(targetId)
                .orElseThrow(() -> new ResourceNotFoundException("Time slot", targetId));
        if (target.getScheduleId() == null) throw new BusinessException("Khung giờ chưa được phân ca.");
        Schedule shift = scheduleRepository.lockForBooking(target.getScheduleId())
                .orElseThrow(() -> new ResourceNotFoundException("Schedule", target.getScheduleId()));
        boolean offered = choices(move, shift.getWorkDate(), shift.getStaffId()).staff().stream()
                .flatMap(group -> group.slots().stream()).anyMatch(slot -> slot.slotId().equals(targetId));
        if (!offered) throw new ConflictException("Khung giờ này không còn khả dụng.");

        List<UUID> next = SlotWindow.covering(
                timeSlotRepository.findByScheduleIdInOrderByStartTimeAsc(List.of(shift.getId())), target,
                move.minutes()).stream().map(TimeSlot::getId).toList();
        replaceWindows(List.of(item), List.of(next));
        if (!isClinicSide()) {
            item.setStaffId(null);
            item.setPreferredStaffId(shift.getStaffId());
        } else if (item.getStaffId() != null) {
            boolean needsConsent = item.getPreferredStaffId() != null && !item.getStaffId().equals(shift.getStaffId())
                    && !item.getPreferredStaffId().equals(shift.getStaffId());
            item.setStaffId(needsConsent ? null : shift.getStaffId());
        }
        BookingStatus previousStatus = booking.getStatus();
        booking.setReminderRevision(UUID.randomUUID());
        if (!isClinicSide() && previousStatus == BookingStatus.CONFIRMED) {
            booking.setStatus(BookingStatus.PENDING);
            itemRepository.findByBookingId(id).forEach(bookingItem -> bookingItem.setStatus(BookingStatus.PENDING));
        }
        historyRepository.save(new BookingStatusHistory(id, previousStatus, booking.getStatus(), userId,
                "Reschedule " + itemId + ": " + expectedSlotId + " -> " + targetId));
        BookingResponse response = toResponses(List.of(booking)).getFirst();
        var changed = response.items().stream().filter(i -> i.id().equals(itemId)).findFirst().orElseThrow();
        recordEvent(response, "booking.rescheduled", changed.staffName(), List.of(changed));
        return response;
    }

    private void replaceWindows(List<BookingItem> items, List<List<UUID>> portions) {
        // Acquire all new slots in a consistent order before releasing any of the old ones.
        var old = items.stream().flatMap(i -> reservedSlots(i).stream()).collect(Collectors.toSet());
        var next = portions.stream().flatMap(List::stream).collect(Collectors.toSet());
        next.stream().filter(slot -> !old.contains(slot)).sorted().forEach(slot -> {
            if (timeSlotRepository.markBooked(slot) == 0) throw new ConflictException("Khung giờ vừa có người đặt.");
        });
        List<UUID> release = old.stream().filter(slot -> !next.contains(slot)).toList();
        if (!release.isEmpty()) timeSlotRepository.release(release);
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var ids = portions.get(i);
            item.setTimeSlotId(ids.getFirst());
            item.getReservedSlotIds().clear();
            item.getReservedSlotIds().addAll(ids);
        }
    }

    private record Window(UUID scheduleId, UUID staffId, String name, List<List<UUID>> portions) {
        List<UUID> ids() {
            return portions.stream().flatMap(List::stream).toList();
        }
    }
    public record WorkerOption(UUID slotId, UUID staffId, String name) {}

    private List<Window> windowsAt(Instant time, UUID resource, List<UUID> serviceIds,
                                   List<Integer> durations, Set<UUID> held, boolean forBooking) {
        int minutes = durations.stream().mapToInt(Integer::intValue).sum();
        var candidates = timeSlotRepository.candidates(time, serviceIds.getFirst()).stream()
                .filter(c -> serviceIds.stream().allMatch(id -> staffRepository.findBookable(c.getStaffId(), id).isPresent())).toList();
        if (candidates.isEmpty()) return List.of();
        var ordered = timeSlotRepository.findByScheduleIdInOrderByStartTimeAsc(
                candidates.stream().map(c -> c.getScheduleId()).distinct().toList()).stream()
                .collect(Collectors.groupingBy(TimeSlot::getScheduleId));
        List<Window> result = new ArrayList<>();
        for (var c : candidates) {
            var slots = ordered.getOrDefault(c.getScheduleId(), List.of());
            var start = slots.stream().filter(t -> t.getId().equals(c.getSlotId())).findFirst().orElse(null);
            if (start == null || (forBooking && !Objects.equals(resource, start.getResourceId()))) continue;
            var window = SlotWindow.covering(slots, start, minutes);
            if (!forBooking && window.stream().anyMatch(t -> t.isBooked() && !held.contains(t.getId()))) continue;
            var portions = SlotWindow.split(window, durations);
            if (!portions.isEmpty()) {
                result.add(new Window(c.getScheduleId(), c.getStaffId(), c.getStaffName(), portions));
            }
        }
        return result;
    }

    private record ServiceTime(BookingItem item, Instant start, Instant end) {
        int minutes() {
            return Math.toIntExact(Duration.between(start, end).toMinutes());
        }
    }

    private record AssignmentPlan(List<BookingItem> items, int requestedIndex, List<Window> options) {
        // The queue API addresses a specific item, even when it is in the middle of a visit.
        UUID targetSlot(Window window) {
            return window.portions().get(requestedIndex).getFirst();
        }
    }

    private List<ServiceTime> serviceTimes(List<BookingItem> items, BookingItem item) {
        // SEQUENTIAL is stored as adjacent item reservations. Keep separately timed or
        // explicitly different staff requests independent, including after a reschedule.
        var related = items.stream().filter(i -> i.getTimeSlotId() != null
                && i.getStatus() != BookingStatus.CANCELLED && i.getStatus() != BookingStatus.NO_SHOW
                && Objects.equals(i.getPreferredStaffId(), item.getPreferredStaffId())).toList();
        var slots = timeSlotRepository.findAllById(related.stream().flatMap(i -> reservedSlots(i).stream()).toList())
                .stream().collect(Collectors.toMap(TimeSlot::getId, s -> s));
        return related.stream().map(i -> {
            var end = reservedSlots(i).stream().map(slots::get).map(TimeSlot::getEndTime).max(Instant::compareTo).orElseThrow();
            return new ServiceTime(i, slots.get(i.getTimeSlotId()).getStartTime(), end);
        }).sorted(Comparator.comparing(ServiceTime::start)).toList();
    }

    private AssignmentPlan assignmentPlan(List<BookingItem> items, BookingItem item) {
        if (item.getStaffId() != null || !Set.of(BookingStatus.PENDING, BookingStatus.CONFIRMED).contains(item.getStatus())) {
            throw new ConflictException("Dịch vụ này không còn chờ phân công.");
        }
        if (item.getTimeSlotId() == null) throw new BusinessException("Dịch vụ chưa có khung giờ để phân công.");
        var times = serviceTimes(items, item);
        int index = times.stream().map(ServiceTime::item).toList().indexOf(item);
        int first = index, last = index;
        // Keep the existing worker on partially assigned visits. Only change pending items.
        List<UUID> assigned = new ArrayList<>();
        while (first > 0 && times.get(first - 1).end().equals(times.get(first).start())) {
            UUID staff = times.get(first - 1).item().getStaffId();
            if (staff != null) { assigned.add(staff); break; }
            first--;
        }
        while (last + 1 < times.size() && times.get(last).end().equals(times.get(last + 1).start())) {
            UUID staff = times.get(last + 1).item().getStaffId();
            if (staff != null) { assigned.add(staff); break; }
            last++;
        }
        var visit = times.subList(first, last + 1);
        var start = visit.getFirst().start();
        if (start.atZone(ZONE).toLocalDate().isBefore(LocalDate.ofInstant(clock.instant(), ZONE))) {
            throw new BusinessException("Ngày hẹn đã qua.");
        }
        var group = visit.stream().map(ServiceTime::item).toList();
        var held = group.stream().flatMap(i -> reservedSlots(i).stream()).collect(Collectors.toSet());
        var services = group.stream().map(BookingItem::getServiceId).toList();
        var durations = visit.stream().map(ServiceTime::minutes).toList();
        var options = windowsAt(start, null, services, durations, held, false);
        return new AssignmentPlan(group, index - first, options.stream()
                .filter(w -> assigned.stream().allMatch(w.staffId()::equals)).toList());
    }

    @Transactional(readOnly = true)
    public List<WorkerOption> assignmentOptions(UUID id, UUID itemId) {
        var items = itemRepository.findByBookingId(id);
        var plan = assignmentPlan(items, visitItem(items, itemId));
        return plan.options().stream().map(w -> new WorkerOption(plan.targetSlot(w), w.staffId(), w.name())).toList();
    }

    @Transactional
    public BookingResponse assign(UUID userId, UUID id, UUID itemId, UUID expected, UUID target, boolean customerAgreed,
                                  List<UUID> expectedSlotIds) {
        Booking booking = lockVisit(id);
        List<BookingItem> items = itemRepository.findByBookingId(id);
        BookingItem item = visitItem(items, itemId);
        if (!expected.equals(item.getTimeSlotId())) throw new ConflictException("Lịch hẹn đã thay đổi.");
        var plan = assignmentPlan(items, item);
        if (expectedSlotIds != null && !expectedSlotIds.equals(plan.items().stream().map(BookingItem::getTimeSlotId).toList())) {
            throw new ConflictException("Các dịch vụ hoặc giờ hẹn đã thay đổi. Vui lòng tải lại lịch hẹn.");
        }
        var window = plan.options().stream().filter(w -> plan.targetSlot(w).equals(target)).findFirst()
                .orElseThrow(() -> new ConflictException("Nhân viên không thể nhận đủ các dịch vụ trong giờ hẹn."));
        if (!window.staffId().equals(item.getPreferredStaffId()) && !customerAgreed
                && plan.options().stream().anyMatch(w -> w.staffId().equals(item.getPreferredStaffId()))) {
            throw new BusinessException("Cần trao đổi và có sự đồng ý của khách trước khi đổi người phụ trách.");
        }
        if (!scheduleRepository.lockForBooking(window.scheduleId()).orElseThrow().isAvailable()) {
            throw new ConflictException("Ca làm đã đóng.");
        }
        replaceWindows(plan.items(), window.portions());
        plan.items().forEach(part -> part.setStaffId(window.staffId()));
        var changed = plan.items().stream().map(BookingItem::getId).toList();
        historyRepository.save(new BookingStatusHistory(id, booking.getStatus(), booking.getStatus(), userId,
                "Assigned " + changed + " to " + window.staffId() + (customerAgreed ? " (customer agreed)" : "")));
        var response = booking.getStatus() == BookingStatus.PENDING && items.stream().allMatch(i -> i.getStaffId() != null)
                ? transition(userId, id, BookingStatus.CONFIRMED, null) : toResponses(List.of(booking)).getFirst();
        recordEvent(response, "booking.assigned", window.name(),
                response.items().stream().filter(i -> changed.contains(i.id())).toList());
        return response;
    }

    private boolean isClinicSide() {
        return SecurityUtils.hasAnyRole("ADMIN", "OWNER", "STAFF");
    }

    private void recordEvent(BookingResponse r, String routingKey, String reason) {
        recordEvent(r, routingKey, reason, r.items());
    }

    private void recordEvent(BookingResponse r, String routingKey, String reason, List<ItemResponse> items) {
        OffsetDateTime start = items.stream()
                .map(ItemResponse::startTime)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);
        List<String> serviceNames = items.stream()
                .map(ItemResponse::serviceName)
                .filter(Objects::nonNull)
                .toList();

        outboxService.append("Booking", r.id(), RabbitMQQueues.BOOKING_EXCHANGE, routingKey,
                new BookingEventData(r.id(), r.customerId(), r.petId(), r.status(),
                        r.totalAmount(), start, serviceNames, reason));
    }

    private String routingKeyFor(BookingStatus status) {
        return switch (status) {
            case CONFIRMED -> RabbitMQQueues.BOOKING_CONFIRMED;
            case IN_PROGRESS -> RabbitMQQueues.BOOKING_STARTED;
            case COMPLETED -> RabbitMQQueues.BOOKING_COMPLETED;
            case CANCELLED -> RabbitMQQueues.BOOKING_CANCELLED;
            default -> throw new IllegalStateException("No event for status " + status);
        };
    }

    private List<BookingResponse> toResponses(List<Booking> bookings) {
        if (bookings.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<BookingItem>> itemsByBooking = itemRepository
                .findByBookingIdIn(bookings.stream().map(Booking::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(BookingItem::getBookingId));
        List<BookingItem> all = itemsByBooking.values().stream().flatMap(List::stream).toList();

        Map<UUID, CareService> services = careServiceRepository
                .findAllById(all.stream().map(BookingItem::getServiceId).distinct().toList())
                .stream().collect(Collectors.toMap(CareService::getId, s -> s));
        Map<UUID, TimeSlot> slots = timeSlotRepository
                .findAllById(all.stream().flatMap(i -> reservedSlots(i).stream()).distinct().toList())
                .stream().collect(Collectors.toMap(TimeSlot::getId, t -> t));
        Map<UUID, Promotion> promotions = promotionRepository
                .findAllById(bookings.stream().map(Booking::getPromotionId)
                        .filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(Promotion::getId, p -> p));
        var customers = userRepository.findAllById(bookings.stream().map(Booking::getCustomerId).distinct().toList())
                .stream().collect(Collectors.toMap(com.petcare.platform.user.domain.User::getId,
                        com.petcare.platform.user.domain.User::getFullName));
        var pets = petRepository.findAllById(bookings.stream().map(Booking::getPetId).distinct().toList())
                .stream().collect(Collectors.toMap(Pet::getId, Pet::getName));

        var personIds = all.stream().flatMap(i -> java.util.stream.Stream.of(i.getStaffId(), i.getPreferredStaffId()))
                .filter(Objects::nonNull).distinct().toList();
        Map<UUID, String> names = personIds.isEmpty() ? Map.of() : staffRepository.directoryById(personIds).stream()
                .collect(Collectors.toMap(StaffRepository.DirectoryEntry::getId, StaffRepository.DirectoryEntry::getFullName));

        return bookings.stream().map(b -> {
            List<ItemResponse> itemResponses = itemsByBooking.getOrDefault(b.getId(), List.of())
                    .stream().map(i -> {
                        CareService service = services.get(i.getServiceId());
                        TimeSlot slot = i.getTimeSlotId() == null ? null : slots.get(i.getTimeSlotId());
                        Instant endTime = reservedSlots(i).stream().map(slots::get).filter(Objects::nonNull)
                                .map(TimeSlot::getEndTime).max(Instant::compareTo).orElse(null);
                        return new ItemResponse(
                                i.getId(), i.getServiceId(),
                                service == null ? null : service.getName(),
                                i.getStaffId(), i.getStaffId() == null ? null : names.get(i.getStaffId()),
                                i.getPreferredStaffId(), i.getPreferredStaffId() == null ? null : names.get(i.getPreferredStaffId()),
                                slot == null ? null : slot.getScheduleId(), i.getTimeSlotId(),
                                slot == null ? null : slot.getStartTime().atZone(ZONE).toOffsetDateTime(),
                                endTime == null ? null : endTime.atZone(ZONE).toOffsetDateTime(),
                                i.getStatus().name(), i.getCheckedInAt(), i.getUnitPrice(), i.getNotes());
                    }).sorted(Comparator.comparing(ItemResponse::startTime, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
            Promotion promotion = b.getPromotionId() == null ? null : promotions.get(b.getPromotionId());
            return new BookingResponse(b.getId(), b.getCustomerId(), customers.get(b.getCustomerId()),
                    b.getPetId(), pets.get(b.getPetId()), b.getPromotionId(),
                    promotion == null ? null : promotion.getCode(),
                    b.getStatus().name(), b.getTotalAmount(), b.getDiscountAmount(),
                    b.getPaymentStatus().name(), b.getPaymentMethod(), b.getPaidAt(),
                    b.getStaffNote(), b.getNotes(), itemResponses,
                    b.getCreatedAt(), b.getUpdatedAt(), paymentLedger.summary(b));
        }).toList();
    }

    private Set<UUID> reservedSlots(BookingItem item) {
        if (!item.getReservedSlotIds().isEmpty()) return item.getReservedSlotIds();
        return item.getTimeSlotId() == null ? Set.of() : Set.of(item.getTimeSlotId());
    }
}

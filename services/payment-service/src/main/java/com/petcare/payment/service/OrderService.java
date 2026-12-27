package com.petcare.payment.service;

import com.petcare.payment.client.PayableClient;
import com.petcare.payment.client.PayableInfo;
import com.petcare.payment.config.SepayProperties;
import com.petcare.payment.domain.Order;
import com.petcare.payment.domain.OrderStatus;
import com.petcare.payment.dto.CreatePaymentRequest;
import com.petcare.payment.dto.CreatePaymentResponse;
import com.petcare.payment.dto.OrderStatusResponse;
import com.petcare.payment.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {
    private static final Duration QR_LIFETIME = Duration.ofMinutes(15);

    private final OrderRepository orderRepository;
    private final SepayProperties properties;
    private final PayableClient payableClient;
    private final com.petcare.payment.repository.PaymentTransactionRepository transactions;

    public enum CashEligibility { AVAILABLE, BUSY, PENDING, RECEIVED }

    @Transactional
    public CashEligibility checkCash(UUID bookingId, UUID invoiceId) {
        if (!orderRepository.tryLockPayable(bookingId.toString())) return CashEligibility.BUSY;
        for (Order order : orderRepository.lockBookingOrders(bookingId, invoiceId)) {
            // Include late transfers against previously expired or cancelled codes.
            if (order.getStatus() == OrderStatus.PAID || order.getStatus() == OrderStatus.PARTIALLY_PAID
                    || transactions.received(order.getId()).signum() > 0) return CashEligibility.RECEIVED;
            if (pendingExpired(order)) order.setStatus(OrderStatus.EXPIRED);
            if (order.getStatus() == OrderStatus.PENDING) return CashEligibility.PENDING;
        }
        return CashEligibility.AVAILABLE;
    }

    private boolean pendingExpired(Order order) {
        return order.getProductOrderId() == null && order.getStatus() == OrderStatus.PENDING
                && !order.getCreatedAt().plus(QR_LIFETIME).isAfter(Instant.now());
    }

    private Optional<Order> bookingOrder(PayableInfo payable) {
        if (payable.bookingId() == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Missing booking for payment");
        }
        Order open = null;
        for (Order order : orderRepository.lockBookingOrders(payable.bookingId(), payable.invoiceId())) {
            if (pendingExpired(order)) order.setStatus(OrderStatus.EXPIRED);
            if (order.getStatus() == OrderStatus.PAID || order.getStatus() == OrderStatus.PARTIALLY_PAID
                    || order.getStatus() == OrderStatus.PENDING) {
                if (open != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment requires reconciliation");
                open = order;
            } else if (transactions.received(order.getId()).signum() > 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment requires reconciliation");
            }
        }
        return Optional.ofNullable(open);
    }

    @Transactional
    public CreatePaymentResponse create(CreatePaymentRequest request, String authorization) {
        if (java.util.stream.Stream.of(request.bookingId(), request.invoiceId(), request.orderId())
                .filter(java.util.Objects::nonNull).count() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select one payment target");
        }
        UUID target = request.orderId();
        if (target != null) {
            payableClient.productAccess(target, authorization);
        } else {
            payableClient.requireAccess(request.bookingId(), request.invoiceId(), authorization);
            PayableInfo initial = lookup(request);
            ensureUnpaid(initial);
            target = initial.bookingId() == null ? request.invoiceId() : initial.bookingId();
        }
        orderRepository.lockPayable(target.toString());
        // A counter payment or cancellation may have committed while we waited for the order lock.
        PayableInfo payable = lookup(request);
        UUID bookingId = payable.bookingId();
        BigDecimal amount = payable.amount();
        if (amount == null || amount.signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No payable balance");
        }
        ensureUnpaid(payable);
        Optional<Order> existing = request.orderId() == null ? bookingOrder(payable)
                : orderRepository.findFirstByProductOrderIdAndStatusInOrderByCreatedAtDesc(request.orderId(),
                    java.util.List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_PAID, OrderStatus.PAID));
        if (existing.isPresent()) {
            Order order = existing.get();
            if (order.getStatus() == OrderStatus.PAID) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment requires reconciliation");
            }
            // If amount changed (e.g., loyalty tier upgrade), cancel old PENDING order and create new one
            if (!sameAmount(order.getTotalAmount(), amount)) {
                if (order.getStatus() == OrderStatus.PENDING) {
                    // Keep the reference so a late bank transfer can still be reconciled.
                    order.setStatus(OrderStatus.CANCELLED);
                } else {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment requires reconciliation");
                }
            } else {
                return toCreateResponse(order);
            }
        }
        // Close any old code before inserting its replacement under the partial unique indexes.
        orderRepository.flush();
        String reference = payable.reference();
        String description = request.description();

        String orderCode = properties.paymentPrefix() + orderRepository.nextOrderCodeSequence();
        Instant now = Instant.now();

        Order order = Order.builder()
                .orderCode(orderCode)
                .bookingId(bookingId)
                .productOrderId(request.orderId())
                .invoiceId(request.invoiceId())
                .invoiceCode(reference)
                .description(description)
                .totalAmount(amount)
                .status(OrderStatus.PENDING)
                .createdAt(now)
                .updatedAt(now)
                .build();

        return toCreateResponse(orderRepository.save(order));
    }

    @Transactional(readOnly = true)
    public OrderStatusResponse getStatus(String orderCode, String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Login required");
        }
        Order order = orderRepository.findByOrderCode(orderCode)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Order not found: " + orderCode));

        var target = order.getProductOrderId() != null
                ? payableClient.productAccess(order.getProductOrderId(), authorization)
                : payableClient.accessData(order.getBookingId(),
                order.getBookingId() == null ? order.getInvoiceId() : null, authorization);
        String targetStatus = target.path("status").asText();
        String paymentStatus = target.path("paymentStatus").asText(targetStatus);
        if (target.path("payment").path("reviewRequired").asBoolean()) return closedResponse(order, "REFUND_REVIEW");
        if ("REFUNDED".equals(paymentStatus)) return closedResponse(order, "REFUNDED");
        if (java.util.Set.of("CANCELLED", "NO_SHOW").contains(targetStatus)) {
            boolean fundsReceived = transactions.received(order.getId()).signum() > 0;
            return new OrderStatusResponse(orderCode, fundsReceived ? "REFUND_REVIEW" : "CANCELLED",
                    order.getTotalAmount(), BigDecimal.ZERO, null, order.getPaidAt());
        }
        if (java.util.Set.of(OrderStatus.CANCELLED, OrderStatus.EXPIRED).contains(order.getStatus()))
            return closedResponse(order, order.getStatus().name());
        if ("PAID".equals(paymentStatus)) return closedResponse(order, "PAID");
        if (order.getStatus() == OrderStatus.PAID) return closedResponse(order, "CONFIRMING");
        if (pendingExpired(order)) return closedResponse(order, "EXPIRED");
        BigDecimal remaining = remainingAmount(order);
        return new OrderStatusResponse(order.getOrderCode(), order.getStatus().name(),
                order.getTotalAmount(), remaining, buildQrUrl(order, remaining), order.getPaidAt());
    }

    private OrderStatusResponse closedResponse(Order order, String status) {
        return new OrderStatusResponse(order.getOrderCode(), status, order.getTotalAmount(),
                BigDecimal.ZERO, null, order.getPaidAt());
    }

    private BigDecimal remainingAmount(Order order) {
        return order.getTotalAmount().subtract(transactions.received(order.getId())).max(BigDecimal.ZERO);
    }

    private String buildQrUrl(Order order, BigDecimal remaining) {
        return UriComponentsBuilder.fromHttpUrl(properties.qrBaseUrl())
                .queryParam("acc", properties.bankAccountNumber())
                .queryParam("bank", properties.bankCode())
                .queryParam("amount", remaining.toPlainString())
                .queryParam("des", order.getOrderCode())
                .build()
                .toUriString();
    }

    private PayableInfo lookup(CreatePaymentRequest request) {
        if (request.orderId() != null) return payableClient.productOrder(request.orderId());
        return request.invoiceId() == null ? payableClient.booking(request.bookingId())
                : payableClient.invoice(request.invoiceId());
    }

    private void ensureUnpaid(PayableInfo payable) {
        if (payable.alreadyPaid()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payable is already paid");
        }
    }

    private boolean sameAmount(BigDecimal left, BigDecimal right) {
        return left != null && right != null && left.compareTo(right) == 0;
    }

    private CreatePaymentResponse toCreateResponse(Order order) {
        CreatePaymentResponse.BankInfo bankInfo = new CreatePaymentResponse.BankInfo(
                properties.bankCode(),
                properties.bankAccountNumber(),
                properties.bankAccountName());

        BigDecimal remaining = remainingAmount(order);
        return new CreatePaymentResponse(order.getOrderCode(), order.getBookingId(),
                order.getInvoiceId(), remaining, order.getStatus().name(),
                bankInfo, buildQrUrl(order, remaining), order.getCreatedAt());
    }
}

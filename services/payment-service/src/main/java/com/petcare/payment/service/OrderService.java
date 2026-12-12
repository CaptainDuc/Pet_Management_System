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
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final SepayProperties properties;
    private final PayableClient payableClient;
    private final com.petcare.payment.repository.PaymentTransactionRepository transactions;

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
        var open = java.util.List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_PAID, OrderStatus.PAID);
        Optional<Order> existing = bookingId == null ? Optional.empty()
                : orderRepository.findFirstByBookingIdAndStatusInOrderByCreatedAtDesc(bookingId, open);
        if (existing.isEmpty() && request.invoiceId() != null) {
            existing = orderRepository.findFirstByInvoiceIdAndStatusInOrderByCreatedAtDesc(request.invoiceId(), open);
        }
        if (request.orderId() != null) {
            existing = orderRepository.findFirstByProductOrderIdAndStatusInOrderByCreatedAtDesc(request.orderId(), open);
        }
        if (existing.isPresent()) {
            Order order = existing.get();
            if (order.getStatus() == OrderStatus.PAID) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment requires reconciliation");
            }
            // If amount changed (e.g., loyalty tier upgrade), cancel old PENDING order and create new one
            if (!sameAmount(order.getTotalAmount(), amount)) {
                if (order.getStatus() == OrderStatus.PENDING) {
                    orderRepository.delete(order);
                } else {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment requires reconciliation");
                }
            } else {
                return toCreateResponse(order);
            }
        }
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

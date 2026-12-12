package com.petcare.platform.booking.event;

import com.petcare.platform.booking.service.BookingService;
import com.petcare.platform.common.event.RabbitMQQueues;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Consumes cumulative {@code payment.received} receipts and legacy
 * {@code payment.completed} events. BookingService records partial/extra funds
 * and applies the canonical payment under a booking row lock.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentCompletedListener {

    private final com.petcare.platform.shop.ShopOrders shopOrders;
    private final BookingService bookingService;
    private final com.petcare.platform.invoice.repository.InvoiceRepository invoiceRepository;

    @RabbitListener(queues = RabbitMQQueues.PAYMENT_COMPLETED)
    @SuppressWarnings("unchecked")
    public void onPaymentCompleted(Map<String, Object> envelope) {
        Object dataRaw = envelope.get("data");
        if (!(dataRaw instanceof Map<?, ?> data)) {
            throw new AmqpRejectAndDontRequeueException("payment.completed without data");
        }

        Object bookingIdRaw = data.get("bookingId");
        try {
            if (data.get("orderId") != null && bookingIdRaw == null && data.get("invoiceId") == null) {
                BigDecimal total = parseAmount(data.get("amount"));
                shopOrders.receive(UUID.fromString(data.get("orderId").toString()),
                        java.util.Objects.toString(data.get("orderCode"), null), total,
                        data.containsKey("receivedAmount") ? parseAmount(data.get("receivedAmount")) : total,
                        parseInstant(data.get("paidAt")));
                return;
            }
            if (bookingIdRaw == null && data.get("invoiceId") != null) {
                var invoice = invoiceRepository.findById(UUID.fromString(data.get("invoiceId").toString()));
                bookingIdRaw = invoice.orElseThrow(() ->
                        new AmqpRejectAndDontRequeueException("Unknown invoice")).getBookingId();
            }
            if (bookingIdRaw == null) return;
            UUID bookingId = UUID.fromString(bookingIdRaw.toString());
            String orderCode = data.get("orderCode") == null ? null : data.get("orderCode").toString();
            BigDecimal amount = parseAmount(data.get("amount"));
            Instant paidAt = parseInstant(data.get("paidAt"));

            BigDecimal received = data.containsKey("receivedAmount") ? parseAmount(data.get("receivedAmount")) : amount;
            boolean applied = bookingService.receiveOnlinePayment(bookingId, orderCode, amount, received, paidAt);
            log.info("payment.completed booking={} order={} applied={}", bookingId, orderCode, applied);
        } catch (IllegalArgumentException ex) {
            throw new AmqpRejectAndDontRequeueException("Malformed payment.completed event", ex);
        }
    }

    private BigDecimal parseAmount(Object raw) {
        if (raw == null) {
            return null;
        }
        return new BigDecimal(raw.toString());
    }

    private Instant parseInstant(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.toString()).toInstant();
        } catch (Exception ex) {
            return null;
        }
    }
}

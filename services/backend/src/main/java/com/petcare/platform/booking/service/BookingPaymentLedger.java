package com.petcare.platform.booking.service;

import com.petcare.platform.booking.domain.Booking;
import com.petcare.platform.booking.domain.BookingStatus;
import com.petcare.platform.booking.domain.PaymentStatus;
import com.petcare.platform.common.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** All writes run inside BookingService's transaction, under the booking row lock. */
@Service
@RequiredArgsConstructor
public class BookingPaymentLedger {
    private final JdbcTemplate jdbc;

    public record Receipt(String reference, BigDecimal receivedAmount, BigDecimal refundedAmount,
                          BigDecimal reviewAmount, String reason) {}
    public record Summary(BigDecimal paidAmount, BigDecimal refundedAmount, BigDecimal remainingAmount,
                          boolean reviewRequired, List<Receipt> receipts) {}
    public record Review(UUID bookingId, String customerName, String petName, String reference,
                         BigDecimal amount, String reason) {}

    public List<Receipt> receipts(UUID bookingId) {
        return jdbc.query("SELECT * FROM booking_payment_receipts WHERE booking_id=? ORDER BY reference",
                (rs, i) -> new Receipt(rs.getString("reference"), rs.getBigDecimal("received_amount"),
                        rs.getBigDecimal("refunded_amount"), rs.getBigDecimal("review_amount"), rs.getString("reason")), bookingId);
    }

    public Summary summary(Booking b) {
        List<Receipt> receipts = receipts(b.getId());
        BigDecimal received = receipts.stream().map(Receipt::receivedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal refunded = receipts.stream().map(Receipt::refundedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        // Old paid bookings may predate payment references; retain their recorded payment.
        if (receipts.isEmpty() && b.getPaymentStatus() == PaymentStatus.PAID) received = b.getTotalAmount();
        BigDecimal net = received.subtract(refunded);
        boolean closed = b.getStatus() == BookingStatus.CANCELLED || b.getStatus() == BookingStatus.NO_SHOW;
        BigDecimal allocated = receipts.stream().filter(r -> r.reference().equals(b.getPaymentOrderCode()))
                .map(r -> r.receivedAmount().subtract(r.refundedAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal remaining = closed || b.getPaymentStatus() == PaymentStatus.PAID || b.getPaymentStatus() == PaymentStatus.REFUNDED
                ? BigDecimal.ZERO : b.getTotalAmount().subtract(allocated).max(BigDecimal.ZERO);
        return new Summary(net, refunded, remaining,
                receipts.stream().anyMatch(r -> r.reviewAmount().signum() > 0), receipts);
    }

    public void receive(Booking b, String reference, BigDecimal received) {
        jdbc.update("""
                INSERT INTO booking_payment_receipts(reference, booking_id, received_amount) VALUES (?,?,?)
                ON CONFLICT(reference) DO UPDATE SET received_amount=greatest(booking_payment_receipts.received_amount, excluded.received_amount), updated_at=now()
                WHERE booking_payment_receipts.booking_id=excluded.booking_id
                """, reference, b.getId(), received);
        var owner = jdbc.queryForObject("SELECT booking_id FROM booking_payment_receipts WHERE reference=?", UUID.class, reference);
        if (!b.getId().equals(owner)) throw new ConflictException("Payment reference belongs to another booking");
    }

    public void review(Booking b, String reference, BigDecimal allocation, String reason) {
        jdbc.update("""
                UPDATE booking_payment_receipts SET review_amount=greatest(received_amount-refunded_amount-?,0),
                reason=?, updated_at=now() WHERE booking_id=? AND reference=?
                """, allocation, reason, b.getId(), reference);
    }

    public void cancelled(Booking b) {
        if (receipts(b.getId()).isEmpty() && b.getPaymentStatus() == PaymentStatus.PAID) {
            receive(b, ("CASH".equals(b.getPaymentMethod()) ? "CASH:" : "LEGACY:") + b.getId(), b.getTotalAmount());
        }
        jdbc.update("""
                UPDATE booking_payment_receipts SET review_amount=received_amount-refunded_amount,
                reason='CANCELLED_PAYMENT', updated_at=now() WHERE booking_id=?
                """, b.getId());
    }

    public List<Review> pending() {
        return jdbc.query("""
                SELECT b.id, u.full_name, p.name, r.reference, r.review_amount, r.reason
                FROM booking_payment_receipts r JOIN bookings b ON b.id=r.booking_id
                JOIN users u ON u.id=b.customer_id JOIN pets p ON p.id=b.pet_id
                WHERE r.review_amount>0 ORDER BY r.updated_at ASC LIMIT 200
                """, (rs, i) -> new Review(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getBigDecimal(5), rs.getString(6)));
    }

    public void recordRefund(Booking b, UUID actor, String reference, BigDecimal expectedAmount,
                             String refundReference, String note) {
        Receipt receipt = receipts(b.getId()).stream().filter(r -> r.reference().equals(reference)).findFirst()
                .orElseThrow(() -> new ConflictException("Payment receipt not found"));
        if (receipt.reviewAmount().signum() == 0 || receipt.reviewAmount().compareTo(expectedAmount) != 0)
            throw new ConflictException("Khoản cần hoàn đã thay đổi. Vui lòng tải lại trước khi xác nhận.");
        jdbc.update("""
                INSERT INTO booking_payment_refunds(reference, amount, refund_reference, note, resolved_by)
                VALUES (?,?,?,?,?)
                """, reference, receipt.reviewAmount(), refundReference.trim(), note.trim(), actor);
        jdbc.update("""
                UPDATE booking_payment_receipts SET refunded_amount=refunded_amount+review_amount,
                review_amount=0, updated_at=now() WHERE booking_id=? AND reference=?
                """, b.getId(), reference);
    }
}

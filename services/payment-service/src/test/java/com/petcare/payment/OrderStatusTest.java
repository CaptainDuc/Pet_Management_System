package com.petcare.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.payment.client.PayableClient;
import com.petcare.payment.config.SepayProperties;
import com.petcare.payment.domain.Order;
import com.petcare.payment.domain.OrderStatus;
import com.petcare.payment.repository.OrderRepository;
import com.petcare.payment.repository.PaymentTransactionRepository;
import com.petcare.payment.service.OrderService;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class OrderStatusTest {
    private void check(OrderStatus orderStatus, String bookingStatus, String paymentStatus, boolean review, String expected) {
        var orders = mock(OrderRepository.class); var core = mock(PayableClient.class);
        var ledger = mock(PaymentTransactionRepository.class);
        var id = UUID.randomUUID(); var bookingId = UUID.randomUUID();
        var order = Order.builder().id(id).bookingId(bookingId).orderCode("DH123")
                .totalAmount(new BigDecimal("150000")).status(orderStatus).build();
        when(orders.findByOrderCode("DH123")).thenReturn(Optional.of(order));
        when(ledger.received(id)).thenReturn(orderStatus == OrderStatus.PAID ? new BigDecimal("150000") : BigDecimal.ZERO);
        when(core.accessData(bookingId,null,"Bearer test")).thenReturn(new ObjectMapper().valueToTree(
                Map.of("status",bookingStatus,"paymentStatus",paymentStatus,"payment",Map.of("reviewRequired",review))));
        var properties = new SepayProperties("unused","test","TEST","Test","DH","https://example.invalid/qr");
        var result = new OrderService(orders,properties,core,ledger).getStatus("DH123","Bearer test");
        assertThat(result.status()).isEqualTo(expected);
        assertThat(result.qrUrl()).isNull();
        assertThat(result.remainingAmount()).isEqualByComparingTo(BigDecimal.ZERO);
    }
    @Test void cashPaymentClosesOldQr() { check(OrderStatus.PENDING,"CONFIRMED","PAID",false,"PAID"); }
    @Test void receivedBankMoneyWaitsForCoreConfirmation() { check(OrderStatus.PAID,"PENDING","UNPAID",false,"CONFIRMING"); }
    @Test void refundReviewTakesPriorityOverPaid() { check(OrderStatus.PAID,"CONFIRMED","PAID",true,"REFUND_REVIEW"); }
    @Test void cancelledBookingClosesQr() { check(OrderStatus.PENDING,"CANCELLED","UNPAID",false,"CANCELLED"); }
    @Test void absentCustomerCannotPayAnOldQr() { check(OrderStatus.PENDING,"NO_SHOW","UNPAID",false,"CANCELLED"); }
    @Test void refundedBookingNeverDisplaysQr() { check(OrderStatus.PAID,"CANCELLED","REFUNDED",false,"REFUNDED"); }
    @Test void additionalMoneyAfterRefundStillNeedsReview() { check(OrderStatus.PAID,"CANCELLED","REFUNDED",true,"REFUND_REVIEW"); }
    @Test void expiredOrderNeverDisplaysQr() { check(OrderStatus.EXPIRED,"CONFIRMED","UNPAID",false,"EXPIRED"); }
}

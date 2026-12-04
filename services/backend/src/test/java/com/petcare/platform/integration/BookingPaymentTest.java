package com.petcare.platform.integration;

import com.petcare.platform.booking.service.BookingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class BookingPaymentTest extends IntegrationTestBase {
    @Autowired BookingService payments;
    private UUID booking(Scenario s) {
        return idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), s.slotIds().getFirst())));
    }
    private com.fasterxml.jackson.databind.JsonNode get(Scenario s, UUID id) {
        return json(send(HttpMethod.GET, "/api/v1/bookings/"+id, s.customer().token(), null)).path("data");
    }
    private String code() { return "DH" + UUID.randomUUID(); }
    private void receive(UUID id, String code, int expected, int received) {
        payments.receiveOnlinePayment(id, code, BigDecimal.valueOf(expected), BigDecimal.valueOf(received), Instant.now());
    }
    private org.springframework.http.ResponseEntity<String> refund(Scenario s, UUID id, String reference, int amount, String token) {
        return send(HttpMethod.POST, "/api/v1/bookings/"+id+"/record-refund", token,
                Map.of("reference",reference,"expectedAmount",amount,"refundReference","BANK-TEST-001","note","Đã hoàn khoản này bên ngoài ứng dụng"));
    }
    @Test void partialTransferCannotBeCollectedAgainAtCounterAndCallbacksAreMonotonic() {
        var s = newScenario("STAFF"); var id = booking(s); var code = code();
        receive(id,code,150000,50000);
        assertThat(get(s,id).path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");
        assertThat(get(s,id).path("payment").path("remainingAmount").decimalValue()).isEqualByComparingTo("100000");
        assertThat(send(HttpMethod.POST,"/api/v1/bookings/"+id+"/mark-paid",s.admin().token(),null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        receive(id,code,150000,150000);
        receive(id,code,150000,50000);
        receive(id,code,150000,150000);
        assertThat(get(s,id).path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(get(s,id).path("payment").path("paidAmount").decimalValue()).isEqualByComparingTo("150000");
        assertThat(jdbc.queryForObject("select count(*) from outbox_events where aggregate_id=? and event_type='booking.paid'",Integer.class,id)).isEqualTo(1);
    }
    @Test void paidCancellationCreatesReviewAndOnlyStaffCanRecordAnActualRefundOnce() {
        var s = newScenario("STAFF"); var id = booking(s); var code = code();
        receive(id,code,150000,150000);
        assertThat(send(HttpMethod.POST,"/api/v1/bookings/"+id+"/cancel",s.admin().token(),Map.of("reason","Hủy thử nghiệm")).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(get(s,id).path("payment").path("reviewRequired").asBoolean()).isTrue();
        assertThat(refund(s,id,code,150000,s.customer().token()).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(refund(s,id,code,140000,s.admin().token()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(refund(s,id,code,150000,s.admin().token()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(refund(s,id,code,150000,s.admin().token()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        receive(id,code,150000,150000);
        assertThat(get(s,id).path("paymentStatus").asText()).isEqualTo("REFUNDED");
        assertThat(get(s,id).path("payment").path("reviewRequired").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from booking_payment_refunds where reference=?",Integer.class,code)).isEqualTo(1);
    }
    @Test void lateTransferAfterCashIsReviewedWithoutReplacingCashAndExtraRefundKeepsOriginalPayment() {
        var s = newScenario("STAFF"); var id = booking(s); var code = code();
        assertThat(send(HttpMethod.POST,"/api/v1/bookings/"+id+"/mark-paid",s.admin().token(),null).getStatusCode()).isEqualTo(HttpStatus.OK);
        receive(id,code,150000,150000);
        assertThat(get(s,id).path("paymentMethod").asText()).isEqualTo("CASH");
        assertThat(get(s,id).path("payment").path("reviewRequired").asBoolean()).isTrue();
        assertThat(refund(s,id,code,150000,s.admin().token()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(get(s,id).path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(get(s,id).path("payment").path("paidAmount").decimalValue()).isEqualByComparingTo("150000");
    }
    @Test void overpaymentAndWrongAmountAreVisibleAndDoNotUnderpayInvoice() {
        var s = newScenario("STAFF"); var id = booking(s); var code = code();
        receive(id,code,100000,100000);
        assertThat(get(s,id).path("paymentStatus").asText()).isEqualTo("UNPAID");
        assertThat(get(s,id).path("payment").path("reviewRequired").asBoolean()).isTrue();
        assertThat(refund(s,id,code,100000,s.admin().token()).getStatusCode()).isEqualTo(HttpStatus.OK);
        var correctCode = code(); receive(id,correctCode,150000,180000);
        assertThat(get(s,id).path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(refund(s,id,correctCode,30000,s.admin().token()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(get(s,id).path("paymentStatus").asText()).isEqualTo("PAID");
    }
    @Test void invoiceTracksPartialAndFullPaymentAndOwnershipStillApplies() {
        var s = newScenario("STAFF"); var id = completedBooking(s); var code = code();
        var invoice = idOf(send(HttpMethod.POST,"/api/v1/invoices",s.admin().token(),Map.of("bookingId",id)));
        receive(id,code,150000,50000);
        var partial = json(send(HttpMethod.GET,"/api/v1/invoices/"+invoice,s.customer().token(),null)).path("data");
        assertThat(partial.path("status").asText()).isEqualTo("PARTIALLY_PAID");
        assertThat(partial.path("payment").path("remainingAmount").decimalValue()).isEqualByComparingTo("100000");
        receive(id,code,150000,150000);
        assertThat(json(send(HttpMethod.GET,"/api/v1/invoices/by-booking/"+id,s.customer().token(),null)).path("data").path("status").asText()).isEqualTo("PAID");
        assertThat(send(HttpMethod.GET,"/api/v1/invoices/by-booking/"+id,newUser("CUSTOMER").token(),null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test void concurrentCashAndBankNeverReplaceTheFirstPaymentOrLoseTheOtherReceipt() throws Exception {
        var s = newScenario("STAFF"); var id = booking(s); var code = code();
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var latch = new java.util.concurrent.CountDownLatch(1);
            var bank = executor.submit(() -> { latch.await(); receive(id,code,150000,150000); return true; });
            var cash = executor.submit(() -> { latch.await(); return send(HttpMethod.POST,"/api/v1/bookings/"+id+"/mark-paid",s.admin().token(),null); });
            latch.countDown(); bank.get();
            assertThat(cash.get().getStatusCode()).isEqualTo(HttpStatus.OK);
        }
        var result = get(s,id);
        assertThat(result.path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(result.path("payment").path("paidAmount").decimalValue()).isEqualByComparingTo(
                result.path("paymentMethod").asText().equals("CASH") ? "300000" : "150000");
        assertThat(result.path("payment").path("reviewRequired").asBoolean()).isEqualTo(result.path("paymentMethod").asText().equals("CASH"));
        assertThat(jdbc.queryForObject("select count(*) from outbox_events where aggregate_id=? and event_type='booking.paid'",Integer.class,id)).isEqualTo(1);
    }

    @Test void moneyArrivingAfterCancellationIsRecordedWithoutReopeningBooking() {
        var s = newScenario("STAFF"); var id = booking(s); var code = code();
        assertThat(send(HttpMethod.POST,"/api/v1/bookings/"+id+"/cancel",s.customer().token(),Map.of("reason","Hủy lịch")).getStatusCode()).isEqualTo(HttpStatus.OK);
        receive(id,code,150000,50000);
        var result = get(s,id);
        assertThat(result.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(result.path("paymentStatus").asText()).isEqualTo("UNPAID");
        assertThat(result.path("payment").path("paidAmount").decimalValue()).isEqualByComparingTo("50000");
        assertThat(result.path("payment").path("reviewRequired").asBoolean()).isTrue();
        assertThat(refund(s,id,code,50000,s.admin().token()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(get(s,id).path("payment").path("refundedAmount").decimalValue()).isEqualByComparingTo("50000");
        assertThat(get(s,id).path("payment").path("reviewRequired").asBoolean()).isFalse();
    }
}

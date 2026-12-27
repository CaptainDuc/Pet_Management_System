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
    @org.springframework.beans.factory.annotation.Value("${app.internal.api-key}") String internalKey;
    private UUID booking(Scenario s) {
        return idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), s.slotIds().getFirst())));
    }
    private com.fasterxml.jackson.databind.JsonNode get(Scenario s, UUID id) {
        return json(send(HttpMethod.GET, "/api/v1/bookings/"+id, s.customer().token(), null)).path("data");
    }
    private String code() { return "DH" + UUID.randomUUID(); }

    @Test void paymentConfirmedOnlineCannotReturnCashSuccess() {
        var s = newScenario("STAFF");
        var id = booking(s);
        receive(id, code(), 150000, 150000);
        for (String action : java.util.List.of("check-cash", "mark-paid")) {
            assertThat(send(HttpMethod.POST, "/api/v1/bookings/"+id+"/"+action, s.admin().token(), null)
                    .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }
        assertThat(get(s,id).path("paymentMethod").asText()).isEqualTo("ONLINE");
        assertThat(get(s,id).at("/payment/receipts")).hasSize(1);
    }

    @Test void receiptAtPaymentServiceBlocksCashBeforeRabbitDeliveryEvenAfterAValidPreview() {
        var s = newScenario("STAFF");
        var id = completedBooking(s);
        var invoice = idOf(send(HttpMethod.POST, "/api/v1/invoices", s.admin().token(), Map.of("bookingId",id)));
        var path = "/api/v1/bookings/"+id;
        assertThat(send(HttpMethod.POST, path+"/check-cash", s.admin().token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        org.mockito.Mockito.doThrow(new com.petcare.platform.common.exception.ConflictException("RECEIVED"))
                .when(counterPayments).requireAvailable(id, invoice);
        assertThat(send(HttpMethod.POST, path+"/mark-paid", s.admin().token(), null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(get(s,id).at("/payment/receipts")).isEmpty();
        receive(id, code(), 150000, 150000);
        assertThat(get(s,id).at("/payment/paidAmount").decimalValue()).isEqualByComparingTo("150000");
        assertThat(get(s,id).at("/payment/reviewRequired").asBoolean()).isFalse();
    }

    @Test void qrLookupDuringCashCommitSeesTheFinalPaidState() throws Exception {
        var s = newScenario("STAFF");
        var id = completedBooking(s);
        var invoice = idOf(send(HttpMethod.POST,"/api/v1/invoices",s.admin().token(),Map.of("bookingId",id)));
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            entered.countDown();
            assertThat(release.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(counterPayments).requireAvailable(id, invoice);
        var headers = new org.springframework.http.HttpHeaders();
        headers.set("X-Internal-Key", internalKey);
        try (var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var cash = pool.submit(() -> send(HttpMethod.POST,"/api/v1/bookings/"+id+"/mark-paid",s.admin().token(),null));
            assertThat(entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var lookup = pool.submit(() -> rest.exchange("/api/v1/internal/invoices/"+invoice+"/payable",
                    HttpMethod.GET, new org.springframework.http.HttpEntity<>(headers), String.class));
            try {
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> lookup.get(250, java.util.concurrent.TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally {
                release.countDown();
            }
            assertThat(cash.get().getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(json(lookup.get()).path("alreadyPaid").asBoolean()).isTrue();
        }
    }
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
            var method = get(s,id).path("paymentMethod").asText();
            assertThat(cash.get().getStatusCode()).isEqualTo(method.equals("CASH") ? HttpStatus.OK : HttpStatus.CONFLICT);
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

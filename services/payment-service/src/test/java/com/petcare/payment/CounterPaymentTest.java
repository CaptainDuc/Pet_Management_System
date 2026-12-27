package com.petcare.payment;

import com.petcare.payment.client.PayableClient;
import com.petcare.payment.client.PayableInfo;
import com.petcare.payment.config.SepayProperties;
import com.petcare.payment.domain.Order;
import com.petcare.payment.domain.OrderStatus;
import com.petcare.payment.dto.CreatePaymentRequest;
import com.petcare.payment.repository.OrderRepository;
import com.petcare.payment.service.OrderService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.petcare.payment.service.OrderService.CashEligibility.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(OrderService.class)
@EnableConfigurationProperties(SepayProperties.class)
class CounterPaymentTest {
    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        PG.start();
        registry.add("spring.datasource.url", PG::getJdbcUrl);
        registry.add("spring.datasource.username", PG::getUsername);
        registry.add("spring.datasource.password", PG::getPassword);
    }
    @AfterAll static void stop() { PG.stop(); }
    @Autowired OrderService payments;
    @Autowired OrderRepository orders;
    @Autowired JdbcTemplate jdbc;
    @MockBean PayableClient core;
    private final UUID booking = UUID.randomUUID(), invoice = UUID.randomUUID();
    private final BigDecimal total = BigDecimal.valueOf(150000);

    @Test void qrAndCashCannotBothPassDuringOrderCreation() throws Exception {
        assertThat(payments.checkCash(booking, null)).isEqualTo(AVAILABLE);
        orders.lockPayable(booking.toString());
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            assertThat(pool.submit(() -> payments.checkCash(booking, invoice)).get(3, TimeUnit.SECONDS)).isEqualTo(BUSY);
        }
        var payable = new PayableInfo(booking, invoice, "TEST", total, "UNPAID", false);
        when(core.booking(booking)).thenReturn(payable);
        when(core.invoice(invoice)).thenReturn(payable);
        var qr = payments.create(new CreatePaymentRequest(null, booking, null, null, null, null), "Bearer test");
        assertThat(payments.checkCash(booking, null)).isEqualTo(PENDING);
        var second = payments.create(new CreatePaymentRequest(null, null, invoice, null, null, null), "Bearer test");
        assertThat(second.orderCode()).isEqualTo(qr.orderCode());
        var order = orders.findByOrderCode(qr.orderCode()).orElseThrow();
        order.setStatus(OrderStatus.PARTIALLY_PAID);
        assertThat(payments.checkCash(booking, invoice)).isEqualTo(RECEIVED);
        order.setStatus(OrderStatus.PAID);
        assertThat(payments.checkCash(booking, invoice)).isEqualTo(RECEIVED);
    }

    @Test void invoiceOnlyQrExpiresOnlyWithoutFundsAndLateReceiptStillBlocksCash() {
        var order = orders.saveAndFlush(Order.builder().orderCode("TESTQR").invoiceId(invoice)
                .status(OrderStatus.PENDING).totalAmount(total).createdAt(Instant.now().minusSeconds(1000)).build());
        assertThat(payments.checkCash(booking, invoice)).isEqualTo(AVAILABLE);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.EXPIRED);
        jdbc.update("insert into payment_transactions(order_id,amount,amount_in,status) values(?,10,10,'SUCCESS')",order.getId());
        assertThat(payments.checkCash(booking, invoice)).isEqualTo(RECEIVED);
    }
}

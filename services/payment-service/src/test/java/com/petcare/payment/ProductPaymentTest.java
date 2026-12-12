package com.petcare.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.payment.client.PayableClient;
import com.petcare.payment.client.PayableInfo;
import com.petcare.payment.config.SepayProperties;
import com.petcare.payment.domain.Order;
import com.petcare.payment.dto.CreatePaymentRequest;
import com.petcare.payment.dto.SepayWebhookPayload;
import com.petcare.payment.outbox.PaymentEventOutbox;
import com.petcare.payment.repository.OrderRepository;
import com.petcare.payment.repository.PaymentTransactionRepository;
import com.petcare.payment.service.OrderService;
import com.petcare.payment.service.SepayWebhookProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductPaymentTest {
    private final OrderRepository repository = mock(OrderRepository.class);
    private final PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
    private final PayableClient core = mock(PayableClient.class);
    private final OrderService service = new OrderService(repository,
            new SepayProperties("unused","test","TEST","Test","DH","https://example.invalid/qr"),core,transactions);

    @Test void neverMixShopAndBookingTargets() {
        var request = new CreatePaymentRequest(null, UUID.randomUUID(), null, UUID.randomUUID(), null, null);
        assertThatThrownBy(() -> service.create(request,"Bearer test")).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(core, repository);
    }

    @Test void useCoreAmountReusePartialQrAndRouteReceiptByProductOrderId() {
        UUID id = UUID.randomUUID();
        var total = BigDecimal.valueOf(128000);
        var request = new CreatePaymentRequest(BigDecimal.ONE,null,null,id,null,null);
        var mapper = new ObjectMapper();
        when(core.productOrder(id)).thenReturn(new PayableInfo(null,null,"SHOP-ABC",total,"UNPAID",false));
        when(repository.nextOrderCodeSequence()).thenReturn(1042L);
        when(repository.save(any())).thenAnswer(call -> {
            Order order = call.getArgument(0);
            order.setId(UUID.randomUUID());
            when(repository.findByOrderCode(order.getOrderCode())).thenReturn(Optional.of(order));
            return order;
        });
        when(transactions.received(any())).thenReturn(BigDecimal.ZERO);
        var qr = service.create(request,"Bearer test");
        verify(core).productAccess(id,"Bearer test");
        assertThat(qr.amount()).isEqualByComparingTo(total);
        assertThat(qr.qrUrl()).contains("amount=128000","des=DH1042");
        Order order = repository.findByOrderCode("DH1042").orElseThrow();
        assertThat(order.getProductOrderId()).isEqualTo(id);
        assertThat(order.getBookingId()).isNull();
        when(repository.findFirstByProductOrderIdAndStatusInOrderByCreatedAtDesc(eq(id),anyList()))
                .thenReturn(Optional.of(order));
        when(repository.findByOrderCodeForUpdate("DH1042")).thenReturn(Optional.of(order));
        var outbox = mock(PaymentEventOutbox.class);
        var processor = new SepayWebhookProcessor(repository,transactions,outbox);
        processor.process(mapper.convertValue(Map.of("id",1,"transferAmount",28000),SepayWebhookPayload.class),"DH1042","{}");
        when(transactions.received(order.getId())).thenReturn(BigDecimal.valueOf(28000));
        assertThat(service.create(request,"Bearer test").amount()).isEqualByComparingTo("100000");
        processor.process(mapper.convertValue(Map.of("id",2,"transferAmount",100000),SepayWebhookPayload.class),"DH1042","{}");
        verify(outbox).append(eq(order.getId()),eq("payment.completed"),anyString(),anyString(),
                argThat(event -> event instanceof Map<?,?> data && id.equals(data.get("orderId"))
                        && total.equals(data.get("receivedAmount")) && data.get("bookingId")==null));
        when(core.productAccess(id,"Bearer test")).thenReturn(mapper.valueToTree(Map.of("paymentStatus","PAID")));
        assertThat(service.getStatus("DH1042","Bearer test").status()).isEqualTo("PAID");
    }
}

package com.petcare.platform.integration;

import com.petcare.platform.booking.event.PaymentCompletedListener;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.*;

class ShopTest extends IntegrationTestBase {
    @Autowired PaymentCompletedListener listener;
    @Autowired org.springframework.amqp.rabbit.core.RabbitTemplate rabbit;
    private static final String SHOP="/api/v1/shop";

    @Test void confirmReceiveTwiceAndCollect() {
        var customer = newUser("CUSTOMER");
        var stranger = newUser("CUSTOMER");
        var staff = newUser("STAFF");
        var owner = newUser("OWNER");
        var catalog = send(GET,SHOP+"/catalog",customer.token(),null);
        assertThat(catalog.getStatusCode().value()).as(catalog.getBody()).isEqualTo(200);
        var product = json(catalog).at("/data/products").findValues("id");
        assertThat(product).hasSizeGreaterThanOrEqualTo(40);
        assertThat(json(catalog).at("/data/variants").size()).isGreaterThanOrEqualTo(126);
        var food = jdbc.queryForObject("select id from product_categories where code='FOOD'",UUID.class);
        var create = send(POST,SHOP+"/products",owner.token(),
                Map.of("categoryId",food,"name","Test","species","BOTH","active",true));
        assertThat(create.getStatusCode().value()).as(create.getBody()).isEqualTo(200);
        var variant = Map.of("productId",json(create).path("data").asText(),"sku","T-"+UUID.randomUUID(),
                "label","80g","price",29000,"active",true);
        assertThat(send(POST,SHOP+"/variants",customer.token(),variant).getStatusCode().value()).isEqualTo(403);
        assertThat(send(POST,SHOP+"/variants",staff.token(),variant).getStatusCode().value()).isEqualTo(403);
        var saved = send(POST,SHOP+"/variants",owner.token(),variant);
        assertThat(saved.getStatusCode().value()).as(saved.getBody()).isEqualTo(200);
        UUID id = UUID.fromString(json(saved).path("data").asText());
        var oldClient = new java.util.HashMap<String,Object>(variant);
        oldClient.put("available",false);
        assertThat(send(PUT,SHOP+"/variants/"+id,owner.token(),oldClient).getStatusCode().value()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select is_available from product_variants where id=?",Boolean.class,id)).isTrue();
        jdbc.update("update product_variants set is_available=false where id=?",id);
        String path=SHOP+"/orders";
        var body=Map.of("items",List.of(Map.of("variantId",id,"quantity",2)));
        var result=send(POST,path,customer.token(),body);
        var order=idOf(result);
        assertThat(json(result).at("/data/totalAmount").asInt()).isEqualTo(58000);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.payable(order))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(send(POST,path+"/"+order+"/confirm",customer.token(),null).getStatusCode().value()).isEqualTo(403);
        var off = new java.util.HashMap<String,Object>(variant);
        off.put("active",false);
        assertThat(send(PUT,SHOP+"/variants/"+id,owner.token(),off).getStatusCode().value()).isEqualTo(200);
        assertThat(send(POST,path,customer.token(),body).getStatusCode().is4xxClientError()).isTrue();
        assertThat(send(POST,path+"/"+order+"/confirm",staff.token(),null).getStatusCode().is4xxClientError()).isTrue();
        assertThat(send(PUT,SHOP+"/variants/"+id,owner.token(),variant).getStatusCode().value()).isEqualTo(200);
        assertThat(json(send(POST,path+"/"+order+"/confirm",staff.token(),null)).at("/data/status").asText()).isEqualTo("CONFIRMED");
        assertThat(service.payable(order).amount()).isEqualByComparingTo("58000");
        assertThat(send(GET,path+"/"+order,stranger.token(),null).getStatusCode().value()).isEqualTo(404);
        assertThat(send(POST,path+"/"+order+"/complete",staff.token(),null).getStatusCode().is4xxClientError()).isTrue();
        listener.onPaymentCompleted(Map.of("data",Map.of("orderId",order,"orderCode","TEST1",
                "amount",58000,"receivedAmount",10000)));
        assertThat(service.get(order,customer.id()).paymentStatus()).isEqualTo("PARTIALLY_PAID");
        assertThat(send(POST,path+"/"+order+"/cancel",customer.token(),null).getStatusCode().is4xxClientError()).isTrue();
        rabbit.convertAndSend("petcare.payment","payment.received",Map.of("data",Map.of("orderId",order.toString(),
                "orderCode","TEST1","amount",58000,"receivedAmount",58000)));
        eventually("Product payment via RabbitMQ", () -> "PAID".equals(service.get(order,customer.id()).paymentStatus()));
        for (int received: List.of(58000,10000)) {
            listener.onPaymentCompleted(Map.of("data",Map.of("orderId",order,"orderCode","TEST1",
                    "amount",58000,"receivedAmount",received)));
        }
        assertThat(jdbc.queryForObject("select points from loyalty_accounts where user_id=?",Long.class,customer.id())).isEqualTo(5);
        assertThat(json(send(GET,path,customer.token(),null)).at("/data/0/order/status").asText()).isEqualTo("READY_FOR_PICKUP");
        assertThat(send(POST,path+"/"+order+"/complete",customer.token(),null).getStatusCode().value()).isEqualTo(403);
        assertThat(json(send(POST,path+"/"+order+"/complete",staff.token(),null)).at("/data/status").asText()).isEqualTo("COMPLETED");
        assertThat(send(POST,path+"/"+order+"/complete",staff.token(),null).getStatusCode().is4xxClientError()).isTrue();
    }

    @Test void activeListingsIgnoreLegacyStockDuringCheckoutAndConfirmation() {
        var customer = newUser("CUSTOMER");
        var staff = newUser("STAFF");
        var ids = jdbc.queryForList("select id from product_variants where sku in ('DF03-3','CL04-M') and is_available", UUID.class);
        assertThat(ids).hasSize(2);
        var catalog = json(send(GET, SHOP+"/catalog", customer.token(), null)).at("/data/variants");
        assertThat(catalog).allMatch(v -> v.path("available").asBoolean());
        var items = ids.stream().map(id -> Map.of("variantId", id, "quantity", 1)).toList();
        var order = send(POST, SHOP+"/orders", customer.token(), Map.of("items", items));
        var id = idOf(order);
        assertThat(json(order).at("/data/totalAmount").asInt()).isEqualTo(489000);
        assertThat(json(send(POST, SHOP+"/orders/"+id+"/confirm", staff.token(), null))
                .at("/data/status").asText()).isEqualTo("CONFIRMED");
    }

    @Autowired com.petcare.platform.shop.ShopOrders service;

    @Test void independentBookingAndLateTransfer() {
        var s = newScenario("STAFF");
        String token=s.customer().token();
        UUID booking=idOf(send(POST,"/api/v1/bookings",token,bookingBody(s.petId(),s.serviceId(),s.slotIds().get(0))));
        UUID variant=jdbc.queryForObject("select id from product_variants where sku='CF10-1'",UUID.class);
        var body=Map.of("bookingId",booking,"items",List.of(Map.of("variantId",variant,"quantity",1)));
        String path=SHOP+"/orders";
        assertThat(send(POST,path,newUser("CUSTOMER").token(),body).getStatusCode().is4xxClientError()).isTrue();
        UUID id=idOf(send(POST,path,token,body));
        assertThat(service.get(id,s.customer().id()).petId()).isEqualTo(s.petId());
        assertThat(send(POST,path+"/"+id+"/cancel",token,null).getStatusCode().value()).isEqualTo(200);
        listener.onPaymentCompleted(Map.of("data",Map.of("orderId",id,"orderCode","LATE1","amount",49000)));
        assertThat(service.get(id,s.customer().id()).paymentStatus()).isEqualTo("REFUND_REVIEW");
        assertThat(jdbc.queryForObject("select payment_status from bookings where id=?",String.class,booking)).isEqualTo("UNPAID");
    }
}

package com.petcare.platform.booking.service;

import com.petcare.platform.common.exception.ConflictException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;

class CounterPaymentClientTest {
    @Test void requiresExplicitApprovalAndPassesBothIdsToPaymentService() throws Exception {
        UUID booking = UUID.randomUUID(), invoice = UUID.randomUUID();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var status = new AtomicReference<>("AVAILABLE");
        server.createContext("/internal/bookings/" + booking + "/check-cash", exchange -> {
            try (exchange) {
                if (!"POST".equals(exchange.getRequestMethod())
                        || !("invoiceId=" + invoice).equals(exchange.getRequestURI().getQuery())
                        || !"test".equals(exchange.getRequestHeaders().getFirst("X-Internal-Key"))) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                byte[] json = ("{\"status\":\"" + status.get() + "\"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, json.length);
                exchange.getResponseBody().write(json);
            }
        });
        server.start();
        var client = new CounterPaymentClient("http://127.0.0.1:" + server.getAddress().getPort(), "test");
        try {
            client.requireAvailable(booking, invoice);
            for (String blocked : new String[]{"PAID_UNKNOWN", "BUSY", "PENDING", "RECEIVED"}) {
                status.set(blocked);
                assertThatThrownBy(() -> client.requireAvailable(booking, invoice))
                        .isInstanceOf(blocked.equals("PAID_UNKNOWN") ? ResponseStatusException.class : ConflictException.class);
            }
        } finally {
            server.stop(0);
        }
        assertThatThrownBy(() -> client.requireAvailable(booking, invoice))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }
}

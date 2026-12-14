package com.petcare.notification.service;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class BookingReminderClientTest {
    @Test
    void readsProtectedCoreSnapshotAndDoesNotTreatOutageAsCancellation() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        UUID booking = UUID.randomUUID(), customer = UUID.randomUUID(), revision = UUID.randomUUID();
        var status = new java.util.concurrent.atomic.AtomicInteger(200);
        Instant start = Instant.now().plusSeconds(7200);
        server.createContext("/api/v1/internal/bookings/", exchange -> {
            int code = "test-key".equals(exchange.getRequestHeaders().getFirst("X-Internal-Key"))
                    && exchange.getRequestURI().getPath().equals("/api/v1/internal/bookings/" + booking + "/reminder-state") ? status.get() : 401;
            String json = "{\"customerId\":\"" + customer + "\",\"status\":\"CONFIRMED\",\"startTime\":\"" + start
                    + "\",\"reminderRevision\":\"" + revision + "\",\"checkedIn\":false}";
            byte[] body = json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(code, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        try {
            var client = new BookingReminderClient(org.springframework.web.client.RestClient.builder(),
                    "http://127.0.0.1:" + server.getAddress().getPort(), "test-key");
            var data = Map.<String, Object>of("startTime", start.toString(), "reminderRevision", revision, "reminderMinutes", 1440);
            assertThat(client.isCurrent(booking, customer, data)).isTrue();
            status.set(404); assertThat(client.isCurrent(booking, customer, data)).isFalse();
            status.set(503);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> client.isCurrent(booking, customer, data))
                    .isInstanceOf(org.springframework.web.client.RestClientResponseException.class);
        } finally { server.stop(0); }
    }

    @Test
    void acceptsOnlyCurrentCustomerRevisionAndLeadWindow() {
        Instant now = Instant.parse("2026-12-03T08:00:00Z");
        UUID customer = UUID.randomUUID(), revision = UUID.randomUUID();
        Instant start = now.plusSeconds(3600);
        var state = new BookingReminderClient.State(customer, "CONFIRMED", start, revision, false);
        var data = Map.<String, Object>of("startTime", start.toString(), "reminderRevision", revision, "reminderMinutes", 60);
        assertThat(BookingReminderClient.matches(state, customer, data, now)).isTrue();
        assertThat(BookingReminderClient.matches(state, UUID.randomUUID(), data, now)).isFalse();
        assertThat(BookingReminderClient.matches(state, customer, data, start)).isFalse();
        assertThat(BookingReminderClient.matches(state, customer, data, now.minusSeconds(1))).isFalse();
        assertThat(BookingReminderClient.matches(new BookingReminderClient.State(customer, "CONFIRMED", start, UUID.randomUUID(), false), customer, data, now)).isFalse();
        assertThat(BookingReminderClient.matches(new BookingReminderClient.State(customer, "CONFIRMED", start, revision, true), customer, data, now)).isFalse();
        for (String status : java.util.List.of("PENDING", "CANCELLED", "NO_SHOW", "IN_PROGRESS", "COMPLETED")) {
            assertThat(BookingReminderClient.matches(new BookingReminderClient.State(customer, status, start, revision, false), customer, data, now)).isFalse();
        }
        var tomorrow = new BookingReminderClient.State(customer, "CONFIRMED", now.plusSeconds(86400), revision, false);
        var dayData = Map.<String, Object>of("startTime", tomorrow.startTime().toString(), "reminderRevision", revision, "reminderMinutes", 1440);
        assertThat(BookingReminderClient.matches(tomorrow, customer, dayData, now)).isTrue();
        assertThat(BookingReminderClient.matches(tomorrow, customer, dayData, now.minusSeconds(1))).isFalse();
        assertThat(BookingReminderClient.matches(state, customer, Map.of(), now)).isFalse();
    }
}

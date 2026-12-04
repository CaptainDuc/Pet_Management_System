package com.petcare.notification.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Component
public class BookingReminderClient {
    private final RestClient client;

    public BookingReminderClient(RestClient.Builder builder,
            @Value("${app.core-service-url:http://localhost:8080}") String baseUrl,
            @Value("${app.internal.api-key:petcare_internal_dev_key}") String key) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        client = builder.baseUrl(baseUrl).requestFactory(factory).defaultHeader("X-Internal-Key", key).build();
    }

    public record State(UUID customerId, String status, Instant startTime, UUID reminderRevision, boolean checkedIn) {}

    public State state(UUID bookingId) {
        try {
            return client.get().uri("/api/v1/internal/bookings/{id}/reminder-state", bookingId)
                    .retrieve().body(State.class);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) return null;
            throw ex;
        }
    }

    public boolean isCurrent(UUID bookingId, UUID userId, Map<String, Object> data) {
        if (bookingId == null || data == null || data.get("reminderRevision") == null
                || data.get("reminderRevision").toString().isBlank()) return false;
        return matches(state(bookingId), userId, data, Instant.now());
    }

    static boolean matches(State state, UUID userId, Map<String, Object> data, Instant now) {
        if (state == null || !Objects.equals(state.customerId(), userId) || !"CONFIRMED".equals(state.status())
                || state.checkedIn() || state.startTime() == null || state.reminderRevision() == null) return false;
        try {
            var start = Instant.parse(data.get("startTime").toString());
            var revision = UUID.fromString(data.get("reminderRevision").toString());
            int minutes = Integer.parseInt(data.get("reminderMinutes").toString());
            return start.equals(state.startTime()) && revision.equals(state.reminderRevision()) && start.isAfter(now)
                    && (minutes == 1440 ? start.isAfter(now.plusSeconds(3600)) && !start.isAfter(now.plusSeconds(86400))
                        : minutes == 60 && !start.isAfter(now.plusSeconds(3600)));
        } catch (IllegalArgumentException | NullPointerException ex) {
            return false;
        }
    }
}

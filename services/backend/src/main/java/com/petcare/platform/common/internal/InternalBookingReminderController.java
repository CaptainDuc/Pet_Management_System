package com.petcare.platform.common.internal;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/internal/bookings")
@RequiredArgsConstructor
public class InternalBookingReminderController {
    private final JdbcClient jdbc;
    @Value("${app.internal.api-key:petcare_internal_dev_key}") private String internalKey;

    public record State(UUID customerId, String status, Instant startTime, UUID reminderRevision, boolean checkedIn) {}

    @GetMapping("/{id}/reminder-state")
    public State state(@PathVariable UUID id, @RequestHeader(value = "X-Internal-Key", required = false) String key) {
        if (key == null || !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), internalKey.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid internal API key");
        }
        return jdbc.sql("""
                select b.customer_id, b.status, min(t.start_time) as start_time, b.reminder_revision,
                       coalesce(bool_or(i.checked_in_at is not null), false) as checked_in
                from bookings b left join booking_items i on i.booking_id=b.id
                left join time_slots t on t.id=i.time_slot_id where b.id=:id group by b.id
                """).param("id", id).query((rs, row) -> new State(rs.getObject("customer_id", UUID.class),
                        rs.getString("status"), rs.getTimestamp("start_time") == null ? null : rs.getTimestamp("start_time").toInstant(),
                        rs.getObject("reminder_revision", UUID.class), rs.getBoolean("checked_in")))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found"));
    }
}

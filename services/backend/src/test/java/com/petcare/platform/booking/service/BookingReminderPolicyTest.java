package com.petcare.platform.booking.service;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class BookingReminderPolicyTest {
    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00Z");

    @Test
    void remindersAreSentOnceTheirLeadWindowBeginsButBeforeTheAppointment() {
        assertThat(BookingReminderPolicy.due24Hours(NOW.plusSeconds(24 * 60 * 60L), NOW)).isTrue();
        assertThat(BookingReminderPolicy.due24Hours(NOW.plusSeconds(23 * 60 * 60L), NOW)).isTrue();
        assertThat(BookingReminderPolicy.due24Hours(NOW.plusSeconds(29 * 60L), NOW)).isFalse();
        assertThat(BookingReminderPolicy.due24Hours(NOW.plusSeconds(60 * 60L), NOW)).isFalse();
        assertThat(BookingReminderPolicy.due24Hours(NOW.plusSeconds(24 * 60 * 60L + 1), NOW)).isFalse();
        assertThat(BookingReminderPolicy.due1Hour(NOW.plusSeconds(60 * 60L), NOW)).isTrue();
        assertThat(BookingReminderPolicy.due1Hour(NOW.plusSeconds(60 * 60L + 1), NOW)).isFalse();
        assertThat(BookingReminderPolicy.due1Hour(NOW.plusSeconds(1), NOW)).isTrue();
        assertThat(BookingReminderPolicy.due1Hour(NOW, NOW)).isFalse();
        assertThat(BookingReminderPolicy.due1Hour(null, NOW)).isFalse();
    }
}

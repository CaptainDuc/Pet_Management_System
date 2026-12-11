package com.petcare.platform.schedule.service;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;

public final class ServiceHours {
    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    public static final LocalTime OPEN = LocalTime.of(8, 0);
    public static final LocalTime BREAK = LocalTime.of(11, 30);
    public static final LocalTime RESUME = LocalTime.of(13, 0);
    public static final LocalTime CLOSE = LocalTime.of(16, 30);
    public static final int SLOT_MINUTES = 15;

    private ServiceHours() {}

    public static String displayHours() {
        return OPEN + "–" + BREAK + " và " + RESUME + "–" + CLOSE;
    }

    public static boolean contains(Instant start, Instant end) {
        var from = start.atZone(ZONE);
        var until = end.atZone(ZONE);
        return from.toLocalDate().equals(until.toLocalDate()) && contains(from.toLocalTime(), until.toLocalTime());
    }

    public static boolean contains(LocalTime start, LocalTime end) {
        return start.isBefore(end) && ((!start.isBefore(OPEN) && !end.isAfter(BREAK))
                || (!start.isBefore(RESUME) && !end.isAfter(CLOSE)));
    }

    public static boolean onGrid(LocalTime time) {
        return time.getMinute() % SLOT_MINUTES == 0 && time.getSecond() == 0 && time.getNano() == 0;
    }
}

package com.superhumans.shifthandover.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Objects;

/** Agreed local-calendar shift boundaries, not fixed 24-hour UTC durations. */
public record DailyShift(LocalDate date) {
    public static final ZoneId ZONE = ZoneId.of("Europe/Kyiv");
    private static final LocalTime START = LocalTime.of(8, 0);

    public DailyShift {
        Objects.requireNonNull(date, "date");
    }

    public Instant start() {
        return date.atTime(START).atZone(ZONE).toInstant();
    }

    public Instant end() {
        return date.plusDays(1).atTime(START).atZone(ZONE).toInstant();
    }

    public boolean contains(Instant eventTime) {
        Objects.requireNonNull(eventTime, "eventTime");
        return !eventTime.isBefore(start()) && eventTime.isBefore(end());
    }

    public DailyShift previous() {
        return new DailyShift(date.minusDays(1));
    }

    public static DailyShift containing(Instant instant) {
        var local = Objects.requireNonNull(instant, "instant").atZone(ZONE);
        return new DailyShift(local.toLocalTime().isBefore(START)
                ? local.toLocalDate().minusDays(1) : local.toLocalDate());
    }
}

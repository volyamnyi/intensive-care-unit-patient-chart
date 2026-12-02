package com.superhumans.shifthandover.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Objects;

/** Agreed local-calendar shift boundaries, not fixed 24-hour UTC durations. */
public record DailyShift(LocalDate date) {
    public static final ZoneId ZONE = ZoneId.of("Europe/Kyiv");
    /** Owner decision Р-02 (#505): the clinical day starts at 09:00 local time. */
    public static final LocalTime START = LocalTime.of(9, 0);
    /** Owner decision Р-02а (#505): duty confirmations are accepted 30 minutes either side of 09:00. */
    public static final Duration CONFIRMATION_WINDOW = Duration.ofMinutes(30);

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

    /** Earliest server instant at which this shift accepts a personal confirmation. */
    public Instant confirmationOpensAt() {
        return start().minus(CONFIRMATION_WINDOW);
    }

    /** Latest server instant (inclusive) at which this shift accepts a personal confirmation. */
    public Instant confirmationClosesAt() {
        return start().plus(CONFIRMATION_WINDOW);
    }

    /** True only inside {@code [09:00 - 30 min; 09:00 + 30 min]} of this shift date. */
    public boolean acceptsConfirmationAt(Instant eventTime) {
        Objects.requireNonNull(eventTime, "eventTime");
        return !eventTime.isBefore(confirmationOpensAt()) && !eventTime.isAfter(confirmationClosesAt());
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
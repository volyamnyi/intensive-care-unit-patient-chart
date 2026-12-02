package com.superhumans.shifthandover.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class DailyShiftTest {
    @Test
    void calendarDaysRespectBothDstTransitions() {
        assertEquals(23, Duration.between(new DailyShift(LocalDate.of(2026, 3, 28)).start(),
                new DailyShift(LocalDate.of(2026, 3, 28)).end()).toHours());
        assertEquals(25, Duration.between(new DailyShift(LocalDate.of(2026, 10, 24)).start(),
                new DailyShift(LocalDate.of(2026, 10, 24)).end()).toHours());
        var ordinary = new DailyShift(LocalDate.of(2026, 11, 27));
        assertEquals(24, Duration.between(ordinary.start(), ordinary.end()).toHours());
    }

    @Test
    void shiftStartsAtNineLocalAndConfirmationWindowIsThirtyMinutesEitherSide() {
        var shift = new DailyShift(LocalDate.of(2026, 11, 27));
        assertEquals(LocalTime.of(9, 0), shift.start().atZone(DailyShift.ZONE).toLocalTime());
        Instant opens = shift.confirmationOpensAt();
        Instant closes = shift.confirmationClosesAt();
        assertEquals(Duration.ofMinutes(30), Duration.between(opens, shift.start()));
        assertEquals(Duration.ofMinutes(30), Duration.between(shift.start(), closes));
        assertTrue(shift.acceptsConfirmationAt(opens));
        assertTrue(shift.acceptsConfirmationAt(shift.start()));
        assertTrue(shift.acceptsConfirmationAt(closes));
        assertFalse(shift.acceptsConfirmationAt(opens.minusNanos(1)));
        assertFalse(shift.acceptsConfirmationAt(closes.plusNanos(1)));
        assertEquals(new DailyShift(LocalDate.of(2026, 11, 27)),
                DailyShift.containing(Instant.parse("2026-11-27T07:00:00Z")));
        assertEquals(new DailyShift(LocalDate.of(2026, 11, 26)),
                DailyShift.containing(Instant.parse("2026-11-27T06:59:59Z")));
    }

    @Test
    void boundariesAreHalfOpenAndResolveToExactlyOneShift() {
        var shift = new DailyShift(LocalDate.of(2026, 11, 27));
        assertTrue(shift.contains(shift.start()));
        assertTrue(shift.contains(shift.end().minusNanos(1)));
        assertFalse(shift.contains(shift.end()));
        assertFalse(shift.contains(shift.start().minusNanos(1)));
        assertEquals(shift, DailyShift.containing(shift.start()));
        assertEquals(shift.previous(), DailyShift.containing(shift.start().minusNanos(1)));
        assertEquals(new DailyShift(shift.date().plusDays(1)), DailyShift.containing(shift.end()));
        assertEquals(shift.start(), shift.previous().end());
    }

    @Test
    void rejectsMissingDatesAndTimes() {
        assertThrows(NullPointerException.class, () -> new DailyShift(null));
        assertThrows(NullPointerException.class, () -> DailyShift.containing(null));
        assertThrows(NullPointerException.class,
                () -> new DailyShift(LocalDate.of(2026, 1, 1)).contains(null));
    }
}

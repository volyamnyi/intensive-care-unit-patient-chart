package com.superhumans.equipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

/**
 * Fixed-clock calculations for the #533 acceptance table. The pure method keeps
 * the boundary cases free of a Spring context and of the machine timezone.
 */
class EquipmentScheduleServiceTest {

    private static ZonedDateTime kyiv(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0,
                EquipmentScheduleService.KYIV);
    }

    private static EquipmentScheduleService.ScheduleView preview(
            ZonedDateTime now, int checkDay, int reminderDay, LocalTime time, LocalDate effective) {
        return EquipmentScheduleService.preview(time, 4, checkDay, reminderDay, effective, now);
    }

    @Test
    void mondayCheckWithTuesdayReminderUsesTodayAndTomorrow() {
        var result = preview(kyiv(2026, 12, 14, 8, 0), 1, 2, LocalTime.of(9, 0), null);
        assertThat(result.nextCheck()).isEqualTo("2026-12-14");
        assertThat(result.nextReminder()).isEqualTo("2026-12-15T09:00+02:00");
        assertThat(result.reminderFor()).isEqualTo("2026-12-14");
        assertThat(result.revision()).isEqualTo(4);
        assertThat(result.checkDay()).isEqualTo(1);
        assertThat(result.reminderDay()).isEqualTo(2);
        assertThat(result.reminderTime()).isEqualTo("09:00");
    }

    @Test
    void tuesdayBeforeNineKeepsTodaysReminderAndAfterNineMovesAWeek() {
        var before = preview(kyiv(2026, 12, 15, 8, 59), 1, 2, LocalTime.of(9, 0), null);
        assertThat(before.nextCheck()).isEqualTo("2026-12-21");
        assertThat(before.nextReminder()).isEqualTo("2026-12-15T09:00+02:00");
        assertThat(before.reminderFor()).isEqualTo("2026-12-14");

        var exactly = preview(kyiv(2026, 12, 15, 9, 0), 1, 2, LocalTime.of(9, 0), null);
        assertThat(exactly.nextCheck()).isEqualTo("2026-12-21");
        assertThat(exactly.nextReminder()).isEqualTo("2026-12-22T09:00+02:00");
        assertThat(exactly.reminderFor()).isEqualTo("2026-12-21");
    }

    @Test
    void identicalDaysAndReminderBeforeCheckFollowTheFormula() {
        var identical = preview(kyiv(2026, 12, 15, 8, 0), 2, 2, LocalTime.of(9, 0), null);
        assertThat(identical.nextCheck()).isEqualTo("2026-12-15");
        assertThat(identical.nextReminder()).isEqualTo("2026-12-15T09:00+02:00");
        assertThat(identical.reminderFor()).isEqualTo("2026-12-15");

        var before = preview(kyiv(2026, 12, 14, 8, 0), 3, 2, LocalTime.of(9, 0), null);
        assertThat(before.nextCheck()).isEqualTo("2026-12-16");
        assertThat(before.nextReminder()).isEqualTo("2026-12-15T09:00+02:00");
        assertThat(before.reminderFor()).isEqualTo("2026-12-09");
    }

    @Test
    void effectiveDateAdvancesTheCoveredCheckUntilItIsNotEarlier() {
        var result = preview(kyiv(2026, 12, 16, 8, 0), 1, 4, LocalTime.of(9, 0),
                LocalDate.of(2026, 12, 16));
        assertThat(result.nextCheck()).isEqualTo("2026-12-21");
        assertThat(result.nextReminder()).isEqualTo("2026-12-24T09:00+02:00");
        assertThat(result.reminderFor()).isEqualTo("2026-12-21");
    }

    @Test
    void bothSeasonalTransitionsKeepKyivWallClock() {
        var springBefore = preview(kyiv(2026, 3, 23, 8, 0), 1, 2, LocalTime.of(9, 0), null);
        assertThat(springBefore.nextReminder()).isEqualTo("2026-03-24T09:00+02:00");
        var springAfter = preview(kyiv(2026, 3, 30, 8, 0), 1, 2, LocalTime.of(9, 0), null);
        assertThat(springAfter.nextReminder()).isEqualTo("2026-03-31T09:00+03:00");

        var autumnBefore = preview(kyiv(2026, 10, 19, 8, 0), 1, 2, LocalTime.of(9, 0), null);
        assertThat(autumnBefore.nextReminder()).isEqualTo("2026-10-20T09:00+03:00");
        var autumnAfter = preview(kyiv(2026, 10, 26, 8, 0), 1, 2, LocalTime.of(9, 0), null);
        assertThat(autumnAfter.nextReminder()).isEqualTo("2026-10-27T09:00+02:00");
    }

    @Test
    void midnightAndLastMinuteStayOnTheReminderDay() {
        var midnight = preview(kyiv(2026, 12, 14, 8, 0), 1, 2, LocalTime.MIDNIGHT, null);
        assertThat(midnight.nextReminder()).isEqualTo("2026-12-15T00:00+02:00");
        var lastMinute = preview(kyiv(2026, 12, 14, 8, 0), 1, 2, LocalTime.of(23, 59), null);
        assertThat(lastMinute.nextReminder()).isEqualTo("2026-12-15T23:59+02:00");
    }
}
package com.sigverage.app.service

import com.sigverage.app.model.RecordingSchedule
import java.util.Calendar
import java.util.GregorianCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Window arithmetic tests for [ScheduleWindow].
 *
 * Every instant is built relative to a known Monday, so the assertions do not
 * depend on the day the suite runs and stay correct in any time zone.
 */
class ScheduleWindowTest {

    private fun schedule(
        days: Set<Int> = setOf(1, 2, 3, 4, 5),
        startHour: Int,
        endHour: Int,
        startMinute: Int = 0,
        endMinute: Int = 0,
    ) = RecordingSchedule(
        name = "test",
        daysOfWeek = days,
        startHour = startHour,
        startMinute = startMinute,
        endHour = endHour,
        endMinute = endMinute,
    )

    private val weekdays = schedule(startHour = 9, endHour = 17)
    private val overnight = schedule(startHour = 22, endHour = 6)

    /** Monday 00:00 of a fixed week. */
    private val monday: Calendar = (GregorianCalendar(2026, Calendar.JANUARY, 1) as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) add(Calendar.DAY_OF_YEAR, 1)
    }

    /** Wall clock [dayOffset] days after that Monday. */
    private fun at(dayOffset: Int, hour: Int, minute: Int = 0): Calendar =
        (monday.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

    private fun assertSameInstant(expected: Calendar?, actual: Calendar?) {
        if (expected == null) {
            assertNull(actual)
            return
        }
        assertEquals(expected.timeInMillis, actual!!.timeInMillis)
    }

    // ---- daytime window (Mon-Fri 09:00-17:00) ----

    @Test
    fun daytimeWindowEndsAtItsEndTime() {
        assertSameInstant(at(0, 17), ScheduleWindow.activeEnd(weekdays, at(0, 10)))
    }

    @Test
    fun beforeTheWindowNextStartIsToday() {
        assertNull(ScheduleWindow.activeEnd(weekdays, at(0, 8)))
        assertSameInstant(at(0, 9), ScheduleWindow.nextStart(weekdays, at(0, 8)))
    }

    @Test
    fun afterTheWindowNextStartIsTomorrow() {
        assertNull(ScheduleWindow.activeEnd(weekdays, at(0, 18)))
        assertSameInstant(at(1, 9), ScheduleWindow.nextStart(weekdays, at(0, 18)))
    }

    @Test
    fun weekendRollsOverToMonday() {
        assertNull(ScheduleWindow.activeEnd(weekdays, at(5, 12)))
        assertSameInstant(at(7, 9), ScheduleWindow.nextStart(weekdays, at(5, 12)))
    }

    /**
     * Regression: the start alarm used to leave the schedule "not active", so
     * the matching stop alarm was never armed and recording ran forever.
     */
    @Test
    fun startInstantArmsTheStopAlarm() {
        assertSameInstant(at(0, 17), ScheduleWindow.activeEnd(weekdays, at(0, 9)))
    }

    @Test
    fun startInstantIsNotReturnedAsTheNextStart() {
        assertSameInstant(at(1, 9), ScheduleWindow.nextStart(weekdays, at(0, 9)))
    }

    @Test
    fun endInstantClosesTheWindow() {
        assertNull(ScheduleWindow.activeEnd(weekdays, at(0, 17)))
    }

    @Test
    fun oneMinuteBeforeTheEndIsStillActive() {
        assertSameInstant(at(0, 17), ScheduleWindow.activeEnd(weekdays, at(0, 16, 59)))
    }

    // ---- overnight window (Mon-Fri 22:00-06:00) ----

    @Test
    fun overnightWindowIsActiveAfterMidnight() {
        assertSameInstant(at(1, 6), ScheduleWindow.activeEnd(overnight, at(1, 2)))
    }

    @Test
    fun overnightWindowEndsNextMorning() {
        assertSameInstant(at(2, 6), ScheduleWindow.activeEnd(overnight, at(1, 23)))
    }

    @Test
    fun fridayNightWindowIsStillOpenEarlySaturday() {
        assertSameInstant(at(5, 6), ScheduleWindow.activeEnd(overnight, at(5, 2)))
    }

    @Test
    fun saturdayAfterTheWindowRollsToMonday() {
        assertNull(ScheduleWindow.activeEnd(overnight, at(5, 10)))
        assertSameInstant(at(7, 22), ScheduleWindow.nextStart(overnight, at(5, 10)))
    }

    @Test
    fun overnightWindowIsNotActiveInTheEveningGap() {
        assertNull(ScheduleWindow.activeEnd(overnight, at(0, 20)))
        assertSameInstant(at(0, 22), ScheduleWindow.nextStart(overnight, at(0, 20)))
    }

    // ---- degenerate schedules ----

    @Test
    fun scheduleWithoutDaysArmsNothing() {
        val noDays = schedule(days = emptySet(), startHour = 9, endHour = 17)

        assertNull(ScheduleWindow.activeEnd(noDays, at(0, 10)))
        assertNull(ScheduleWindow.nextStart(noDays, at(0, 10)))
    }

    @Test
    fun singleDayScheduleRepeatsWeekly() {
        val mondayOnly = schedule(days = setOf(1), startHour = 9, endHour = 17)

        assertSameInstant(at(7, 9), ScheduleWindow.nextStart(mondayOnly, at(1, 12)))
        assertNull(ScheduleWindow.activeEnd(mondayOnly, at(1, 12)))
    }
}

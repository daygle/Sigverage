package com.sigverage.app.service

import com.sigverage.app.model.RecordingSchedule
import java.util.Calendar

/**
 * Pure schedule-window maths for [RecordingSchedule].
 *
 * Split out of [ScheduleManager] so the arithmetic can be unit-tested without
 * `AlarmManager`. A window opens at `startHour:startMinute` on any day listed in
 * [RecordingSchedule.daysOfWeek] and closes at `endHour:endMinute`; when the end
 * is at or before the start it closes on the following day (an overnight
 * window, e.g. 22:00 → 06:00).
 *
 * Times are compared by instant, so the caller's time zone and DST shifts are
 * handled by [Calendar] itself.
 */
object ScheduleWindow {

    /**
     * End of the window that currently contains [now], or null when no window
     * is open. Looks back up to a week so an overnight window that started
     * yesterday is still recognised.
     */
    fun activeEnd(schedule: RecordingSchedule, now: Calendar): Calendar? {
        val crossesMidnight = minutesOfDay(schedule.endHour, schedule.endMinute) <=
            minutesOfDay(schedule.startHour, schedule.startMinute)

        for (offset in 0 downTo -7) {
            val start = dayAt(now, offset, schedule.startHour, schedule.startMinute)
            // Only the most recent start at or before `now` can own it; later
            // occurrences are in the future and belong to the next window.
            if (start.after(now)) continue
            if (isoDayOf(start) !in schedule.daysOfWeek) continue
            val end = dayAt(
                now,
                offset + if (crossesMidnight) 1 else 0,
                schedule.endHour,
                schedule.endMinute,
            )
            return if (end.after(now)) end else null
        }
        return null
    }

    /**
     * First start strictly after [now] that falls on one of the schedule's
     * days, or null when [RecordingSchedule.daysOfWeek] is empty.
     */
    fun nextStart(schedule: RecordingSchedule, now: Calendar): Calendar? {
        for (offset in 0..7) {
            val candidate = dayAt(now, offset, schedule.startHour, schedule.startMinute)
            if (isoDayOf(candidate) in schedule.daysOfWeek && candidate.after(now)) {
                return candidate
            }
        }
        return null
    }

    /** [now] shifted by [dayOffset] days, set to [hour]:[minute]:00.000. */
    private fun dayAt(now: Calendar, dayOffset: Int, hour: Int, minute: Int): Calendar =
        (now.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

    private fun minutesOfDay(hour: Int, minute: Int): Int = hour * 60 + minute

    private fun isoDayOf(calendar: Calendar): Int =
        calendar.get(Calendar.DAY_OF_WEEK).toIsoDay()

    /**
     * Convert [Calendar.DAY_OF_WEEK] (1=Sun, 7=Sat) to ISO-8601
     * (1=Mon, 7=Sun).
     */
    private fun Int.toIsoDay(): Int = when (this) {
        Calendar.MONDAY -> 1
        Calendar.TUESDAY -> 2
        Calendar.WEDNESDAY -> 3
        Calendar.THURSDAY -> 4
        Calendar.FRIDAY -> 5
        Calendar.SATURDAY -> 6
        Calendar.SUNDAY -> 7
        else -> this
    }
}

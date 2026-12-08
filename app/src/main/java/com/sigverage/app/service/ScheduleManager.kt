package com.sigverage.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.sigverage.app.model.RecordingSchedule
import java.util.Calendar

/**
 * Manages [AlarmManager] alarms for recording schedules.
 *
 * Each enabled schedule produces two kinds of alarm:
 *  - [ACTION_SCHEDULE_START] at the scheduled start time
 *  - [ACTION_SCHEDULE_STOP] at the scheduled end time
 *
 * Exactly one of them is pending at a time: while no window is open the next
 * START is armed; once that fires, [ScheduleReceiver] re-evaluates the
 * schedule, sees the window is open, and arms the matching STOP. The window
 * arithmetic itself lives in [ScheduleWindow].
 *
 * An alarm's identity is `(request code, intent action)`, so cancelling has to
 * rebuild exactly the intent that was armed - an intent without the action
 * never matches and the alarm survives.
 */
object ScheduleManager {

    const val ACTION_SCHEDULE_START = "com.sigverage.app.SCHEDULE_START"
    const val ACTION_SCHEDULE_STOP = "com.sigverage.app.SCHEDULE_STOP"
    const val EXTRA_SCHEDULE_ID = "extra_schedule_id"

    /**
     * Re-register alarms for every enabled schedule. Called on boot,
     * after the database migration, and whenever a schedule is
     * created/updated/deleted.
     */
    fun rescheduleAll(context: Context, schedules: List<RecordingSchedule>) {
        cancelAll(context)
        for (schedule in schedules) {
            if (!schedule.enabled) continue
            registerNextAlarm(context, schedule)
        }
    }

    /**
     * Cancel every pending alarm for the given schedule, then
     * re-register if it is enabled.
     */
    suspend fun rescheduleOne(context: Context, schedule: RecordingSchedule) {
        cancelOne(context, schedule)
        if (schedule.enabled) {
            registerNextAlarm(context, schedule)
        }
    }

    /**
     * Cancel all pending schedule alarms.
     *
     * Sweeps the request-code space used by [scheduleRequestCode] with both
     * actions, which covers schedules deleted or disabled while no list of them
     * was at hand. Ids beyond [SWEEP_MAX_SCHEDULE_ID] are cancelled
     * individually by [cancelOne].
     */
    fun cancelAll(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (id in 1L..SWEEP_MAX_SCHEDULE_ID) {
            cancelPending(am, context, id, ACTION_SCHEDULE_START)
            cancelPending(am, context, id, ACTION_SCHEDULE_STOP)
        }
    }

    /** Cancel all pending alarms for one schedule. */
    fun cancelOne(context: Context, schedule: RecordingSchedule) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelPending(am, context, schedule.id, ACTION_SCHEDULE_START)
        cancelPending(am, context, schedule.id, ACTION_SCHEDULE_STOP)
    }

    // ---- internal ----

    private fun cancelPending(
        am: AlarmManager,
        context: Context,
        scheduleId: Long,
        action: String,
    ) {
        val existing: PendingIntent? = PendingIntent.getBroadcast(
            context,
            scheduleRequestCode(scheduleId, isStart = action == ACTION_SCHEDULE_START),
            alarmIntent(context, scheduleId, action),
            PendingIntentFlags.noCreateImmutable(),
        )
        if (existing != null) am.cancel(existing)
    }

    private fun alarmIntent(context: Context, scheduleId: Long, action: String): Intent =
        Intent(context, ScheduleReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_SCHEDULE_ID, scheduleId)
        }

    /**
     * Arm the alarm that is due next for [schedule]: the STOP if a window is
     * currently open, otherwise the next START. Does nothing when the schedule
     * has no days selected.
     */
    private fun registerNextAlarm(context: Context, schedule: RecordingSchedule) {
        val now = Calendar.getInstance()

        val activeEnd = ScheduleWindow.activeEnd(schedule, now)
        if (activeEnd != null) {
            setAlarm(context, schedule.id, ACTION_SCHEDULE_STOP, activeEnd)
            return
        }

        val nextStart = ScheduleWindow.nextStart(schedule, now) ?: return
        setAlarm(context, schedule.id, ACTION_SCHEDULE_START, nextStart)
    }

    private fun setAlarm(
        context: Context,
        scheduleId: Long,
        action: String,
        triggerAt: Calendar,
    ) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            scheduleRequestCode(scheduleId, isStart = action == ACTION_SCHEDULE_START),
            alarmIntent(context, scheduleId, action),
            PendingIntentFlags.updateCurrentImmutable(),
        )
        val triggerAtMillis = triggerAt.timeInMillis
        // Without the exact-alarm grant only an inexact alarm is allowed; the
        // schedule still fires, just possibly a little late.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    /**
     * Stable request code derived from schedule id. Even codes are start
     * alarms, odd codes are stop alarms, so a start and a stop for the same
     * schedule can never collide.
     */
    private fun scheduleRequestCode(scheduleId: Long, isStart: Boolean): Int {
        return (scheduleId.toInt() * 2) + (if (isStart) 0 else 1)
    }

    /** Highest schedule id reached by the [cancelAll] sweep. */
    private const val SWEEP_MAX_SCHEDULE_ID = 200L
}

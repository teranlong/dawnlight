package com.dawnlight.smartalarm.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.wear.tiles.TileService
import com.dawnlight.smartalarm.data.Alarm
import com.dawnlight.smartalarm.data.AppStore
import com.dawnlight.smartalarm.service.SleepTrackingService
import com.dawnlight.smartalarm.sleep.WakeReason
import com.dawnlight.smartalarm.tile.NextAlarmTileService
import com.dawnlight.smartalarm.ui.MainActivity

/**
 * Registers OS alarms for every enabled alarm:
 *  - a *hard* `setAlarmClock` at the occurrence deadline (always rings, survives Doze), and
 *  - for smart alarms, an exact wake-up `preRoll` minutes before the window to start sleep monitoring.
 * The monitoring service may ring earlier and then marks the occurrence handled, which moves
 * the hard alarm on to the next occurrence.
 */
object AlarmScheduler {
    private const val TAG = "AlarmScheduler"
    const val ACTION_RING = "com.dawnlight.smartalarm.action.RING"
    const val ACTION_START_TRACKING = "com.dawnlight.smartalarm.action.START_TRACKING"
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_DEADLINE = "deadline"
    const val EXTRA_TARGET = "target"
    const val EXTRA_REASON = "reason"

    fun rescheduleAll(context: Context) {
        val store = AppStore.get(context)
        val data = store.current
        val now = System.currentTimeMillis()
        for (alarm in data.alarms) schedule(context, alarm, now, data.settings.preRollMinutes)
        try {
            TileService.getUpdater(context).requestUpdate(NextAlarmTileService::class.java)
        } catch (e: Exception) {
            Log.w(TAG, "Tile update failed", e)
        }
    }

    private fun schedule(context: Context, alarm: Alarm, now: Long, preRollMinutes: Int) {
        val am = context.getSystemService(AlarmManager::class.java)
        val occ = AlarmMath.nextOccurrence(alarm, now)
        if (occ == null) {
            cancel(context, alarm.id)
            return
        }
        Reliability.noteArmed(context, alarm.id, occ.deadline)
        val reason = if (occ.isSmart) WakeReason.DEADLINE else WakeReason.EXACT
        val ring = ringIntent(context, alarm.id, occ.deadline, occ.target, reason)
        if (canScheduleExact(am)) {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(occ.deadline, showIntent(context)), ring)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, occ.deadline, ring)
        }

        val track = trackingIntent(context, alarm.id)
        if (occ.isSmart) {
            val trackAt = occ.windowStart - preRollMinutes * 60_000L
            // Always start through AlarmManager: a phone sync runs in the background, where
            // Android may refuse a direct foreground-service start.
            if (trackAt > now || !SleepTrackingService.status.value.running) {
                val at = maxOf(trackAt, now + 2_000L)
                if (canScheduleExact(am)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, track)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, track)
            }
        } else {
            am.cancel(track)
        }
    }

    fun cancel(context: Context, alarmId: Int) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(ringIntent(context, alarmId, 0, 0, WakeReason.EXACT))
        am.cancel(trackingIntent(context, alarmId))
        Reliability.clearArmed(context, alarmId)
    }

    fun scheduleSnooze(context: Context, alarmId: Int, minutes: Int): Long {
        val at = System.currentTimeMillis() + minutes * 60_000L
        Reliability.noteSnooze(context, alarmId, at)
        armSnooze(context, alarmId, at)
        return at
    }

    fun armSnooze(context: Context, alarmId: Int, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = snoozeIntent(context, alarmId)
        if (canScheduleExact(am)) am.setAlarmClock(AlarmManager.AlarmClockInfo(at, showIntent(context)), pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun cancelSnooze(context: Context, alarmId: Int) {
        context.getSystemService(AlarmManager::class.java).cancel(snoozeIntent(context, alarmId))
        Reliability.clearSnooze(context, alarmId)
    }

    private fun snoozeIntent(context: Context, alarmId: Int) =
        PendingIntent.getBroadcast(
            context, alarmId * 4 + 2,
            Intent(context, AlarmReceiver::class.java).setAction(ACTION_RING)
                .putExtra(EXTRA_ALARM_ID, alarmId).putExtra(EXTRA_REASON, WakeReason.SNOOZE.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Called whenever an occurrence rings (smart, deadline or exact). */
    fun markHandled(context: Context, alarmId: Int, deadline: Long) {
        AppStore.get(context).updateAlarm(alarmId) {
            it.copy(
                handledUntil = maxOf(it.handledUntil, deadline),
                enabled = if (it.days.isEmpty()) false else it.enabled,
            )
        }
        rescheduleAll(context)
    }

    fun canScheduleExact(am: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()

    private fun ringIntent(context: Context, alarmId: Int, deadline: Long, target: Long, reason: WakeReason) =
        PendingIntent.getBroadcast(
            context, alarmId * 4,
            Intent(context, AlarmReceiver::class.java).setAction(ACTION_RING)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_DEADLINE, deadline)
                .putExtra(EXTRA_TARGET, target)
                .putExtra(EXTRA_REASON, reason.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun trackingIntent(context: Context, alarmId: Int) =
        PendingIntent.getBroadcast(
            context, alarmId * 4 + 1,
            Intent(context, AlarmReceiver::class.java).setAction(ACTION_START_TRACKING)
                .putExtra(EXTRA_ALARM_ID, alarmId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun showIntent(context: Context) =
        PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

package com.dawnlight.smartalarm.sync

import com.dawnlight.smartalarm.alarm.AlarmMath
import com.dawnlight.smartalarm.alarm.Occurrence
import com.dawnlight.smartalarm.data.Alarm
import java.time.Instant
import java.time.ZoneId

data class Backup(val alarmId: Int, val date: String, val at: Long)

/**
 * When the phone must ring in case the watch does not. The default is to ring: only a
 * DISMISSED report from the watch cancels an occurrence.
 */
object BackupPlanner {
    const val GRACE_MILLIS = 10 * 60_000L

    fun next(
        alarms: List<Alarm>,
        synced: Boolean,
        events: List<RingEvent>,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Backup? = alarms.mapNotNull { forAlarm(it, synced, events, now, zone) }.minByOrNull { it.at }

    private fun forAlarm(alarm: Alarm, synced: Boolean, events: List<RingEvent>, now: Long, zone: ZoneId): Backup? {
        val delay = if (synced) GRACE_MILLIS else 0L
        // Look back by the delay (and by a snooze) so a deadline that just passed is still covered.
        var probe = alarm.copy(handledUntil = 0L)
        var from = now - GRACE_MILLIS - 60 * 60_000L
        while (true) {
            val occ: Occurrence = AlarmMath.nextOccurrence(probe, from, zone) ?: return null
            val date = Instant.ofEpochMilli(occ.target).atZone(zone).toLocalDate().toString()
            val last = events.filter { it.alarmId == alarm.id && it.date == date }.maxByOrNull { it.at }
            val at = when (last?.status) {
                RingStatus.DISMISSED -> null
                RingStatus.SNOOZED -> last.until + GRACE_MILLIS
                // Once the deadline has passed, losing sync must not drop the pending backup.
                else -> occ.deadline + if (occ.deadline <= now) GRACE_MILLIS else delay
            }
            if (at != null && at > now) return Backup(alarm.id, date, at)
            probe = probe.copy(handledUntil = occ.deadline)
            from = maxOf(from, occ.deadline)
        }
    }
}

/** Drops events older than the last timing edit of their alarm. */
fun eventsSince(events: List<RingEvent>, editedAt: Map<Int, Long>): List<RingEvent> =
    events.filter { it.at >= (editedAt[it.alarmId] ?: 0L) }

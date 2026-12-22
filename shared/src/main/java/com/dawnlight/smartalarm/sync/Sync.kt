package com.dawnlight.smartalarm.sync

import com.dawnlight.smartalarm.data.Alarm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId

/** Data Layer paths and payload key shared by both apps. */
object SyncPaths {
    const val CONFIG = "/dawnlight/config"
    const val STATE = "/dawnlight/state"
    const val KEY = "json"
}

val SyncJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Phone to watch: the complete alarm list. A missing alarm means deleted. */
@Serializable
data class Snapshot(val sourceId: String, val revision: Long, val alarms: List<Alarm>)

@Serializable
enum class RingStatus { RINGING, SNOOZED, DISMISSED, TIMED_OUT }

/** What happened to one occurrence, identified by alarm id and local date. */
@Serializable
data class RingEvent(val alarmId: Int, val date: String, val status: RingStatus, val at: Long, val until: Long = 0L)

/** Watch to phone. */
@Serializable
data class WatchState(
    val sourceId: String? = null,
    val appliedRevision: Long = 0L,
    val events: List<RingEvent> = emptyList(),
    val problems: List<String> = emptyList(),
)

fun shouldApply(currentSource: String?, currentRevision: Long, incoming: Snapshot): Boolean =
    incoming.sourceId != currentSource || incoming.revision > currentRevision

data class Merge(val alarms: List<Alarm>, val cancelIds: Set<Int>)

/** Takes the phone's alarms, keeping the watch's "already rung" marker while timing is unchanged. */
fun merge(current: List<Alarm>, incoming: List<Alarm>): Merge {
    val old = current.associateBy { it.id }
    val alarms = incoming.map { new ->
        val prev = old[new.id]
        new.copy(handledUntil = if (prev != null && prev.sameTiming(new)) prev.handledUntil else 0L)
    }
    val live = incoming.filter { it.enabled }.map { it.id }.toSet()
    return Merge(alarms, old.keys - live)
}

private fun Alarm.sameTiming(o: Alarm) = hour == o.hour && minute == o.minute && days == o.days &&
    date == o.date && windowMinutes == o.windowMinutes && windowMode == o.windowMode

/** The next date on which [hour]:[minute] is still ahead. */
fun nextDate(hour: Int, minute: Int, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val t = Instant.ofEpochMilli(now).atZone(zone)
    val today = t.toLocalDate().atTime(hour, minute).atZone(zone)
    return (if (today.isAfter(t)) t.toLocalDate() else t.toLocalDate().plusDays(1)).toString()
}

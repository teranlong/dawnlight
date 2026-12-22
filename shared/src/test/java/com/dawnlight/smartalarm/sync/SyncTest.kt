package com.dawnlight.smartalarm.sync

import com.dawnlight.smartalarm.alarm.AlarmMath
import com.dawnlight.smartalarm.data.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SyncTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private fun at(d: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toInstant().toEpochMilli()
    private val daily = Alarm(id = 1, hour = 7, minute = 0, days = (1..7).toSet(), windowMinutes = 30)

    private fun backup(
        alarms: List<Alarm> = listOf(daily),
        synced: Boolean = true,
        events: List<RingEvent> = emptyList(),
        now: Long = at(22, 22, 0),
    ) = BackupPlanner.next(alarms, synced, events, now, zone)

    @Test fun datedOneShotNeverMovesToTomorrow() {
        val once = Alarm(id = 1, hour = 7, minute = 0, date = "2026-12-23")
        assertEquals(at(23, 7, 0), AlarmMath.nextOccurrence(once, at(22, 22, 0), zone)!!.target)
        assertNull(AlarmMath.nextOccurrence(once, at(23, 7, 1), zone))
    }

    @Test fun nextDateIsTodayIfStillAheadElseTomorrow() {
        assertEquals("2026-12-22", nextDate(23, 0, at(22, 22, 0), zone))
        assertEquals("2026-12-23", nextDate(7, 0, at(22, 22, 0), zone))
    }

    @Test fun appliesOnlyNewerRevisionOrNewPhone() {
        val snap = Snapshot(sourceId = "a", revision = 5, alarms = emptyList())
        assertTrue(shouldApply(null, 0, snap))
        assertTrue(shouldApply("a", 4, snap))
        assertFalse(shouldApply("a", 5, snap))
        assertTrue(shouldApply("b", 99, snap))
    }

    @Test fun mergeKeepsHandledUntilWhenTimingIsUnchanged() {
        val merged = merge(listOf(daily.copy(handledUntil = 500)), listOf(daily.copy(label = "gym")))
        assertEquals(500, merged.alarms.single().handledUntil)
    }

    @Test fun mergeResetsHandledUntilWhenTimingChanges() {
        val merged = merge(listOf(daily.copy(handledUntil = 500)), listOf(daily.copy(hour = 8)))
        assertEquals(0, merged.alarms.single().handledUntil)
    }

    @Test fun mergeCancelsRemovedAndDisabled() {
        val merged = merge(
            listOf(daily, daily.copy(id = 2), daily.copy(id = 3)),
            listOf(daily, daily.copy(id = 2, enabled = false)),
        )
        assertEquals(setOf(2, 3), merged.cancelIds)
    }

    @Test fun backupWaitsAfterDeadlineWhenWatchIsSynced() {
        assertEquals(at(23, 7, 10), backup()!!.at)
    }

    @Test fun backupRingsOnTimeWhenWatchIsNotSynced() {
        assertEquals(at(23, 7, 0), backup(synced = false)!!.at)
    }

    @Test fun backupStillPendingJustAfterTheDeadline() {
        assertEquals(at(23, 7, 10), backup(now = at(23, 7, 5))!!.at)
    }

    @Test fun dismissedOccurrenceMovesBackupToTheNextDay() {
        val events = listOf(RingEvent(1, "2026-12-23", RingStatus.DISMISSED, at(23, 6, 40)))
        assertEquals(at(24, 7, 10), backup(events = events, now = at(23, 6, 41))!!.at)
    }

    @Test fun snoozeMovesBackupPastTheSnooze() {
        val events = listOf(RingEvent(1, "2026-12-23", RingStatus.SNOOZED, at(23, 7, 0), until = at(23, 7, 9)))
        assertEquals(at(23, 7, 19), backup(events = events, now = at(23, 7, 1))!!.at)
    }

    @Test fun ringingOrTimedOutDoesNotCancelTheBackup() {
        for (status in listOf(RingStatus.RINGING, RingStatus.TIMED_OUT)) {
            val events = listOf(RingEvent(1, "2026-12-23", status, at(23, 6, 40)))
            assertEquals(at(23, 7, 10), backup(events = events, now = at(23, 6, 45))!!.at)
        }
    }

    @Test fun losingSyncAfterTheDeadlineKeepsThePendingBackup() {
        assertEquals(at(23, 7, 10), backup(synced = false, now = at(23, 7, 5))!!.at)
    }

    @Test fun eventsFromBeforeAnEditAreIgnored() {
        val events = listOf(RingEvent(1, "2026-12-23", RingStatus.DISMISSED, at = 100))
        assertEquals(emptyList<RingEvent>(), eventsSince(events, mapOf(1 to 200L)))
        assertEquals(events, eventsSince(events, mapOf(1 to 100L, 2 to 900L)))
    }

    @Test fun disabledAlarmsHaveNoBackup() {
        assertNull(backup(alarms = listOf(daily.copy(enabled = false))))
    }
}

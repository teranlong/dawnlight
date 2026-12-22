package com.dawnlight.smartalarm.phone

import android.content.Context
import android.net.Uri
import android.util.Log
import com.dawnlight.smartalarm.data.Alarm
import com.dawnlight.smartalarm.sync.RingStatus
import com.dawnlight.smartalarm.sync.Snapshot
import com.dawnlight.smartalarm.sync.SyncJson
import com.dawnlight.smartalarm.sync.SyncPaths
import com.dawnlight.smartalarm.sync.WatchState
import com.dawnlight.smartalarm.sync.nextDate
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService

/** Every alarm change goes through here: store, send to the watch, re-arm the phone backup. */
object Alarms {
    private const val TAG = "Alarms"

    /** Inserts (id 0) or replaces. [window] null follows the default. */
    fun save(context: Context, alarm: Alarm, window: Int?) = edit(context) { d ->
        val id = if (alarm.id == 0) d.nextId else alarm.id
        val stored = alarm.copy(
            id = id,
            windowMinutes = window ?: d.defaultWindow,
            date = if (alarm.days.isEmpty()) nextDate(alarm.hour, alarm.minute, System.currentTimeMillis()) else null,
        )
        val old = d.alarms.firstOrNull { it.id == id }
        val retimed = old == null || old.hour != stored.hour || old.minute != stored.minute ||
            old.days != stored.days || old.windowMinutes != stored.windowMinutes
        d.copy(
            editedAt = if (retimed) d.editedAt + (id to System.currentTimeMillis()) else d.editedAt,
            alarms = (d.alarms.filterNot { it.id == id } + stored).sortedBy { it.hour * 60 + it.minute },
            nextId = maxOf(d.nextId, id + 1),
            windowOverrides = if (window == null) d.windowOverrides - id else d.windowOverrides + (id to window),
        )
    }

    fun delete(context: Context, id: Int) = edit(context) { d ->
        d.copy(alarms = d.alarms.filterNot { it.id == id }, windowOverrides = d.windowOverrides - id)
    }

    fun setDefaultWindow(context: Context, minutes: Int) = edit(context) { d ->
        d.copy(
            defaultWindow = minutes,
            alarms = d.alarms.map { if (it.id in d.windowOverrides) it else it.copy(windowMinutes = minutes) },
        )
    }

    private fun edit(context: Context, change: (PhoneData) -> PhoneData) {
        PhoneStore.get(context).update { d -> change(d).copy(revision = d.revision + 1) }
        publish(context)
        Backup.reschedule(context)
    }

    private fun publish(context: Context) {
        val d = PhoneStore.get(context).current
        val snapshot = Snapshot(d.sourceId, d.revision, d.alarms)
        val request = PutDataMapRequest.create(SyncPaths.CONFIG).apply {
            dataMap.putString(SyncPaths.KEY, SyncJson.encodeToString(Snapshot.serializer(), snapshot))
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context.applicationContext).putDataItem(request)
            .addOnFailureListener { Log.w(TAG, "Could not send alarms to the watch", it) }
    }

    fun refresh(context: Context) {
        val app = context.applicationContext
        publish(app)
        Backup.reschedule(app)
        Wearable.getDataClient(app).getDataItems(Uri.Builder().scheme("wear").path(SyncPaths.STATE).build())
            .addOnSuccessListener { items ->
                items.forEach { read(app, it) }
                items.release()
            }
            .addOnFailureListener { Log.w(TAG, "Could not read watch state", it) }
    }

    fun read(context: Context, item: DataItem) {
        if (item.uri.path != SyncPaths.STATE) return
        val state = try {
            val json = DataMapItem.fromDataItem(item).dataMap.getString(SyncPaths.KEY) ?: return
            SyncJson.decodeFromString(WatchState.serializer(), json)
        } catch (e: Exception) {
            Log.e(TAG, "Bad watch payload", e)
            return
        }
        val data = PhoneStore.get(context).update { it.copy(watch = state) }
        val dismissed = data.events.filter { it.status == RingStatus.DISMISSED }
        BackupRingService.stopIfDismissed(dismissed)
        // A one-shot that was dismissed on the watch is finished: show it as off.
        val done = data.alarms.filter { a ->
            a.enabled && a.days.isEmpty() && dismissed.any { it.alarmId == a.id && it.date == a.date }
        }.map { it.id }.toSet()
        if (done.isEmpty()) {
            Backup.reschedule(context)
        } else {
            edit(context) { d -> d.copy(alarms = d.alarms.map { if (it.id in done) it.copy(enabled = false) else it }) }
        }
    }
}

class WatchListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        events.filter { it.type == DataEvent.TYPE_CHANGED }.forEach { Alarms.read(this, it.dataItem) }
    }
}

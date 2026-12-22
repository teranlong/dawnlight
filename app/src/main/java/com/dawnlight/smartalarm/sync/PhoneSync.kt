package com.dawnlight.smartalarm.sync

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import com.dawnlight.smartalarm.alarm.AlarmScheduler
import com.dawnlight.smartalarm.alarm.Reliability
import com.dawnlight.smartalarm.data.AppStore
import com.dawnlight.smartalarm.service.SleepTrackingService
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.serialization.builtins.ListSerializer
import java.time.Instant
import java.time.ZoneId

/** Watch side of the phone companion: applies the phone's alarm list and reports back. */
object PhoneSync {
    private const val TAG = "PhoneSync"
    private const val PREFS = "sync"
    private const val KEY_EVENTS = "events"
    private const val MAX_EVENTS = 20

    @Synchronized
    fun apply(context: Context, snapshot: Snapshot) {
        var cancelIds = emptySet<Int>()
        var applied = false
        AppStore.get(context).update { d ->
            if (!shouldApply(d.sourceId, d.revision, snapshot)) {
                d
            } else {
                val merged = merge(d.alarms, snapshot.alarms)
                cancelIds = merged.cancelIds
                applied = true
                d.copy(
                    alarms = merged.alarms.sortedBy { it.hour * 60 + it.minute },
                    nextId = maxOf(d.nextId, (snapshot.alarms.maxOfOrNull { it.id } ?: 0) + 1),
                    sourceId = snapshot.sourceId,
                    revision = snapshot.revision,
                )
            }
        }
        if (applied) {
            cancelIds.forEach {
                AlarmScheduler.cancel(context, it)
                AlarmScheduler.cancelSnooze(context, it)
            }
            AlarmScheduler.rescheduleAll(context)
            Reliability.log(context, "applied phone revision ${snapshot.revision}")
        }
        publish(context)
    }

    /** Reads the latest phone list (in case a change event was missed) and republishes our state. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        val uri = Uri.Builder().scheme("wear").path(SyncPaths.CONFIG).build()
        Wearable.getDataClient(app).getDataItems(uri)
            .addOnSuccessListener { items ->
                items.forEach { item -> read(app, item) }
                items.release()
                publish(app)
            }
            .addOnFailureListener { Log.w(TAG, "Could not read phone alarms", it) }
    }

    fun read(context: Context, item: DataItem) {
        if (item.uri.path != SyncPaths.CONFIG) return
        try {
            val json = DataMapItem.fromDataItem(item).dataMap.getString(SyncPaths.KEY) ?: return
            apply(context, SyncJson.decodeFromString(Snapshot.serializer(), json))
        } catch (e: Exception) {
            Log.e(TAG, "Bad phone payload", e)
        }
    }

    /** Records what happened to a ringing occurrence, so the phone knows whether to ring its backup. */
    fun report(context: Context, alarmId: Int, status: RingStatus, target: Long?, until: Long = 0L) {
        if (alarmId < 0) return
        val now = System.currentTimeMillis()
        val date = Instant.ofEpochMilli(target ?: now).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        val events = (events(context) + RingEvent(alarmId, date, status, now, until)).takeLast(MAX_EVENTS)
        prefs(context).edit()
            .putString(KEY_EVENTS, SyncJson.encodeToString(ListSerializer(RingEvent.serializer()), events))
            .apply()
        publish(context)
    }

    fun publish(context: Context) {
        val data = AppStore.get(context).current
        val state = WatchState(data.sourceId, data.revision, events(context), problems(context))
        val request = PutDataMapRequest.create(SyncPaths.STATE).apply {
            dataMap.putString(SyncPaths.KEY, SyncJson.encodeToString(WatchState.serializer(), state))
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context.applicationContext).putDataItem(request)
            .addOnFailureListener { Log.w(TAG, "Could not publish watch state", it) }
    }

    private fun events(context: Context): List<RingEvent> = try {
        prefs(context).getString(KEY_EVENTS, null)
            ?.let { SyncJson.decodeFromString(ListSerializer(RingEvent.serializer()), it) } ?: emptyList()
    } catch (e: Exception) {
        Log.w(TAG, "Bad event log", e)
        emptyList()
    }

    private fun problems(context: Context): List<String> = buildList {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) add("Watch notifications are off")
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) add("Watch full-screen alarm is off")
        if (!SleepTrackingService.hasHeartRatePermission(context)) add("Watch heart rate is off (motion only)")
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

class PhoneListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        events.filter { it.type == DataEvent.TYPE_CHANGED }.forEach { PhoneSync.read(this, it.dataItem) }
    }
}

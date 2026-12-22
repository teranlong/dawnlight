package com.dawnlight.smartalarm.phone

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.dawnlight.smartalarm.data.Alarm
import com.dawnlight.smartalarm.sync.RingEvent
import com.dawnlight.smartalarm.sync.SyncJson
import com.dawnlight.smartalarm.sync.WatchState
import com.dawnlight.smartalarm.sync.eventsSince
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID

@Serializable
data class PhoneData(
    val sourceId: String = UUID.randomUUID().toString(),
    val revision: Long = 1L,
    val alarms: List<Alarm> = emptyList(),
    val nextId: Int = 1,
    val defaultWindow: Int = 30,
    /** Alarm id to its own window, for alarms that do not follow the default. */
    val windowOverrides: Map<Int, Int> = emptyMap(),
    val watch: WatchState = WatchState(),
    /** Backup alarms dismissed or snoozed on the phone. */
    val phoneEvents: List<RingEvent> = emptyList(),
    /** Alarm id to when its timing last changed; older ring events no longer apply. */
    val editedAt: Map<Int, Long> = emptyMap(),
) {
    val events: List<RingEvent> get() = eventsSince(watch.events + phoneEvents, editedAt)

    /** True once the watch has confirmed this exact alarm list. */
    val synced: Boolean get() = watch.sourceId == sourceId && watch.appliedRevision == revision
}

/** Kept in device-protected storage so the backup alarm can be re-armed before the first unlock. */
class PhoneStore private constructor(dir: File) {
    private val file = AtomicFile(File(dir, "phone.json"))
    private val _data = MutableStateFlow(load())
    val data: StateFlow<PhoneData> = _data.asStateFlow()
    val current: PhoneData get() = _data.value

    @Synchronized
    fun update(transform: (PhoneData) -> PhoneData): PhoneData {
        val next = transform(_data.value)
        if (next != _data.value) {
            _data.value = next
            save(next)
        }
        return next
    }

    private fun load(): PhoneData {
        if (file.baseFile.exists()) {
            try {
                return SyncJson.decodeFromString(PhoneData.serializer(), String(file.readFully()))
            } catch (e: Exception) {
                Log.e("PhoneStore", "Corrupt store, starting fresh", e)
            }
        }
        return PhoneData().also { save(it) } // persist the new sourceId
    }

    private fun save(data: PhoneData) {
        val out = file.startWrite()
        try {
            out.write(SyncJson.encodeToString(PhoneData.serializer(), data).toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Log.e("PhoneStore", "Save failed", e)
        }
    }

    companion object {
        @Volatile private var instance: PhoneStore? = null
        fun get(context: Context): PhoneStore = instance ?: synchronized(this) {
            instance ?: PhoneStore(context.applicationContext.createDeviceProtectedStorageContext().filesDir)
                .also { instance = it }
        }
    }
}

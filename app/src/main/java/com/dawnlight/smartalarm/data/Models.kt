package com.dawnlight.smartalarm.data

import com.dawnlight.smartalarm.sleep.EpochRecord
import com.dawnlight.smartalarm.sleep.Sensitivity
import com.dawnlight.smartalarm.sleep.SleepStage
import com.dawnlight.smartalarm.sleep.WakeReason
import kotlinx.serialization.Serializable

@Serializable
data class Settings(
    val preRollMinutes: Int = 40,
    val sensitivity: Sensitivity = Sensitivity.BALANCED,
    val onboardingDone: Boolean = false,
    /** Personal night-time HR baseline, learned across nights. */
    val baselineHr: Float? = null,
    val baselineHrScale: Float? = null,
)

@Serializable
data class AppData(
    val alarms: List<Alarm> = emptyList(),
    val settings: Settings = Settings(),
    val nextId: Int = 1,
    /** Id of the phone that manages these alarms; null = managed on the watch. */
    val sourceId: String? = null,
    /** Last phone revision applied. */
    val revision: Long = 0L,
)

@Serializable
data class SleepSession(
    val start: Long,
    val end: Long,
    val epochs: List<EpochRecord>,
    val alarmTarget: Long? = null,
    val windowStart: Long? = null,
    val deadline: Long? = null,
    val wakeAt: Long? = null,
    val wakeReason: WakeReason? = null,
    val wakeStage: SleepStage? = null,
    val modelVersion: String = "",
    /** True when the night was cut short (watch restarted or app killed) and recovered from a checkpoint. */
    val interrupted: Boolean = false,
)

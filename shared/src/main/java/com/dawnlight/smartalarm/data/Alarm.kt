package com.dawnlight.smartalarm.data

import kotlinx.serialization.Serializable

@Serializable
enum class WindowMode {
    /** Window ends at the set time: never wakes you later. */
    BEFORE,
    /** Window spans the set time ± size. */
    AROUND,
}

@Serializable
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val label: String = "",
    val enabled: Boolean = true,
    /** ISO day-of-week values (1 = Monday … 7 = Sunday). Empty = one-shot. */
    val days: Set<Int> = emptySet(),
    /** ISO date for a one-shot set from the phone. Stops a re-synced, already-rung alarm ringing tomorrow. */
    val date: String? = null,
    /** 0 = exact alarm. */
    val windowMinutes: Int = 20,
    val windowMode: WindowMode = WindowMode.BEFORE,
    val vibrate: Boolean = true,
    val sound: Boolean = true,
    val snoozeMinutes: Int = 9,
    /** Occurrences whose deadline is ≤ this instant have already rung. */
    val handledUntil: Long = 0L,
) {
    val isSmart: Boolean get() = windowMinutes > 0
}

package com.oriolgomez.launchtype.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

/** One entry of `alarms.json`, schema-compatible with the desktop app. */
@Serializable
data class AlarmDef(
    val id: String = UUID.randomUUID().toString(),
    @SerialName("type") val kind: String = "alarm",
    val title: String,
    val description: String = "",
    val hour: Int,
    val minute: Int,
    val sound: String? = null,
    /** Absent in a file means off, as it does on the desktop. */
    val enabled: Boolean = false,
) {
    /** The desktop list label: `"wake - 07:05 (on)"`. */
    val label: String
        get() {
            val hh = if (hour < 10) "0$hour" else "$hour"
            val mm = if (minute < 10) "0$minute" else "$minute"
            val state = if (enabled) "on" else "off"
            return "$title - $hh:$mm ($state)"
        }
}

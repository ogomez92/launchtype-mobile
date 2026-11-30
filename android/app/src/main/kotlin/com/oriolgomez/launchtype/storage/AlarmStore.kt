package com.oriolgomez.launchtype.storage

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oriolgomez.launchtype.model.AlarmDef
import com.oriolgomez.launchtype.services.NotificationScheduler
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * Alarms: `alarms.json` persistence plus exact-alarm scheduling. There is no
 * in-app minute poller: a scheduled alarm rings whether the app is up or
 * not, and the receiver replays the cue in the foreground.
 */
class AlarmStore(
    documents: File,
    private val scheduler: NotificationScheduler,
) {
    private val file = File(documents, "alarms.json")

    var alarms: List<AlarmDef> by mutableStateOf(emptyList())
        private set

    init {
        alarms = AtomicJson.load(ListSerializer(AlarmDef.serializer()), file, emptyList())
        for (alarm in alarms) {
            if (alarm.enabled) {
                scheduler.scheduleAlarm(alarm)
            }
        }
    }

    /** Rebuild from disk, after a backup import replaced `alarms.json`. All
     * pending alarms are rescheduled to match the new definitions. */
    fun reload() {
        for (alarm in alarms) {
            scheduler.cancelAlarm(alarm.id)
        }
        alarms = AtomicJson.load(ListSerializer(AlarmDef.serializer()), file, emptyList())
        for (alarm in alarms) {
            if (alarm.enabled) {
                scheduler.scheduleAlarm(alarm)
            }
        }
    }

    /** Add a new alarm or replace an edited one, keyed by id, and reschedule
     * it to match. */
    fun upsert(alarm: AlarmDef) {
        scheduler.cancelAlarm(alarm.id)
        val index = alarms.indexOfFirst { it.id == alarm.id }
        alarms = if (index >= 0) alarms.toMutableList().also { it[index] = alarm } else alarms + alarm
        save()
        if (alarm.enabled) {
            scheduler.scheduleAlarm(alarm)
        }
    }

    fun delete(id: String) {
        scheduler.cancelAlarm(id)
        alarms = alarms.filterNot { it.id == id }
        save()
    }

    /** Toggle an alarm's activation state and return the new enabled state. */
    fun toggle(alarmId: String): Boolean? {
        val index = alarms.indexOfFirst { it.id == alarmId }
        if (index < 0) {
            return null
        }
        val toggled = alarms[index].copy(enabled = !alarms[index].enabled)
        alarms = alarms.toMutableList().also { it[index] = toggled }
        save()
        if (toggled.enabled) {
            scheduler.scheduleAlarm(toggled)
        } else {
            scheduler.cancelAlarm(alarmId)
        }
        return toggled.enabled
    }

    fun alarm(id: String): AlarmDef? = alarms.firstOrNull { it.id == id }

    private fun save() {
        AtomicJson.save(ListSerializer(AlarmDef.serializer()), alarms, file)
    }
}

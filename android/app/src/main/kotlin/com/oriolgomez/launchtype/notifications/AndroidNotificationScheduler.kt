package com.oriolgomez.launchtype.notifications

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.oriolgomez.launchtype.model.AlarmDef
import com.oriolgomez.launchtype.model.TimerDef
import com.oriolgomez.launchtype.services.NotificationScheduler
import java.io.File

/**
 * Exact alarms through [android.app.AlarmManager], so timers and alarms
 * ring with the app in the background or not running at all. Permission to
 * post notifications is requested lazily, the first time a timer starts or
 * an alarm is enabled, never during launch, where a surprise permission
 * dialog would steal focus from the search field.
 */
class AndroidNotificationScheduler(
    private val context: Context,
    @Suppress("unused") private val soundsDirectory: File,
) : NotificationScheduler {
    /** Set by the activity, which is the only thing that can show the
     * permission dialog. */
    var permissionRequester: (() -> Unit)? = null
    private var permissionRequested = false

    override fun scheduleTimer(timer: TimerDef, remainingMillis: Long) {
        requestPermissionIfNeeded()
        val intent = Alerts.intent(context, Alerts.KIND_TIMER, timer.id)
            .putExtra(Alerts.EXTRA_TITLE, timer.title)
            .putExtra(Alerts.EXTRA_BODY, timer.description)
            .putExtra(Alerts.EXTRA_SOUND, timer.sound ?: "")
            .putExtra(Alerts.EXTRA_REPEATING, timer.isRepeating)
            .putExtra(Alerts.EXTRA_STOPWATCH, timer.isStopwatch)
            .putExtra(Alerts.EXTRA_PERIOD_MILLIS, timer.periodMillis)
        val at = System.currentTimeMillis() + maxOf(remainingMillis, 1_000L)
        Alerts.schedule(context, at, intent, asAlarmClock = false)
    }

    override fun cancelTimer(id: String) {
        Alerts.cancel(context, Alerts.KIND_TIMER, id)
    }

    override fun scheduleAlarm(alarm: AlarmDef) {
        requestPermissionIfNeeded()
        val intent = Alerts.intent(context, Alerts.KIND_ALARM, alarm.id)
            .putExtra(Alerts.EXTRA_TITLE, alarm.title)
            .putExtra(Alerts.EXTRA_BODY, alarm.description)
            .putExtra(Alerts.EXTRA_SOUND, alarm.sound ?: "")
            .putExtra(Alerts.EXTRA_HOUR, alarm.hour)
            .putExtra(Alerts.EXTRA_MINUTE, alarm.minute)
        val at = Alerts.nextOccurrence(alarm.hour, alarm.minute, System.currentTimeMillis())
        Alerts.schedule(context, at, intent, asAlarmClock = true)
    }

    override fun cancelAlarm(id: String) {
        Alerts.cancel(context, Alerts.KIND_ALARM, id)
    }

    private fun requestPermissionIfNeeded() {
        if (permissionRequested || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return
        }
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            permissionRequested = true
            return
        }
        val requester = permissionRequester ?: return
        permissionRequested = true
        requester()
    }
}

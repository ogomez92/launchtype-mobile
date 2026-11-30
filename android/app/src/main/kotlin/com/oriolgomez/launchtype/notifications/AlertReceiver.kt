package com.oriolgomez.launchtype.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.oriolgomez.launchtype.LaunchtypeApp

/**
 * A timer or alarm has come due. On screen, the app plays its own cue and
 * speaks its own announcement, so the notification is held back; off
 * screen, the notification is the whole event. Repeating timers and daily
 * alarms are re-armed here, from the moment they fired.
 */
class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra(Alerts.EXTRA_KIND) ?: return
        val id = intent.getStringExtra(Alerts.EXTRA_ID) ?: return
        val title = intent.getStringExtra(Alerts.EXTRA_TITLE) ?: ""
        var body = intent.getStringExtra(Alerts.EXTRA_BODY) ?: ""
        val sound = intent.getStringExtra(Alerts.EXTRA_SOUND)
        val app = context.applicationContext as LaunchtypeApp
        val now = System.currentTimeMillis()

        when (kind) {
            Alerts.KIND_TIMER -> {
                if (intent.getBooleanExtra(Alerts.EXTRA_STOPWATCH, false)) {
                    // A stopwatch only exists while this process remembers
                    // when it was started; without that there is nothing true
                    // to say, and nothing left to stop it from the list.
                    // On screen, the tick loop sounds and speaks it itself.
                    val message = if (app.isInForeground) {
                        if (app.model.timerStore.isActive(id)) "" else null
                    } else {
                        app.model.timerStore.backgroundTickMessage(id)
                    }
                    if (message == null) {
                        Alerts.cancel(context, kind, id)
                        return
                    }
                    body = message
                }
                if (intent.getBooleanExtra(Alerts.EXTRA_REPEATING, false)) {
                    val period = intent.getLongExtra(Alerts.EXTRA_PERIOD_MILLIS, 60_000L)
                    Alerts.schedule(context, now + maxOf(period, 1_000L), Intent(intent), asAlarmClock = false)
                }
            }
            Alerts.KIND_ALARM -> {
                val hour = intent.getIntExtra(Alerts.EXTRA_HOUR, 0)
                val minute = intent.getIntExtra(Alerts.EXTRA_MINUTE, 0)
                // Strictly after this minute, so the same ring is not re-armed
                // for a moment ago.
                Alerts.schedule(context, Alerts.nextOccurrence(hour, minute, now + 60_000L), Intent(intent), asAlarmClock = true)
            }
            else -> return
        }

        if (app.isInForeground) {
            if (kind == Alerts.KIND_ALARM) {
                app.model.notificationArrivedInForeground(id)
            } else {
                app.model.timerFiredInForeground(id)
            }
            return
        }
        Alerts.post(context, kind, id, title, body, sound, app.model.directories.sounds)
    }
}

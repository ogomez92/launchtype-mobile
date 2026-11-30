package com.oriolgomez.launchtype.notifications

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.oriolgomez.launchtype.MainActivity
import com.oriolgomez.launchtype.R
import com.oriolgomez.launchtype.services.SoundFiles
import java.io.File
import java.util.Calendar

/**
 * The plumbing shared by the scheduler and the receiver: how a timer or
 * alarm becomes an exact alarm, and how one becomes a notification.
 */
object Alerts {
    const val KIND_TIMER = "timer"
    const val KIND_ALARM = "alarm"

    const val EXTRA_KIND = "kind"
    const val EXTRA_ID = "id"
    const val EXTRA_TITLE = "title"
    const val EXTRA_BODY = "body"
    const val EXTRA_SOUND = "sound"
    const val EXTRA_REPEATING = "repeating"
    const val EXTRA_STOPWATCH = "stopwatch"
    const val EXTRA_PERIOD_MILLIS = "period"
    const val EXTRA_HOUR = "hour"
    const val EXTRA_MINUTE = "minute"

    fun intent(context: Context, kind: String, id: String): Intent =
        Intent(context, AlertReceiver::class.java)
            .setAction("com.oriolgomez.launchtype.ALERT")
            // The data uri is what makes one pending intent per timer rather
            // than one shared by all of them.
            .setData(Uri.parse("launchtype://alert/$kind/$id"))
            .putExtra(EXTRA_KIND, kind)
            .putExtra(EXTRA_ID, id)

    fun pendingIntent(context: Context, intent: Intent): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Fire [intent] at [triggerAtMillis], exactly when the device allows
     * it and as close as it can otherwise. Alarms show in the status bar as
     * alarm clocks; timers ring through doze without the badge. */
    fun schedule(context: Context, triggerAtMillis: Long, intent: Intent, asAlarmClock: Boolean) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context, intent)
        val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
        try {
            if (exactAllowed && asAlarmClock) {
                val show = PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                manager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMillis, show), pending)
            } else if (exactAllowed) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            }
        } catch (error: SecurityException) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
        }
    }

    fun cancel(context: Context, kind: String, id: String) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        manager.cancel(pendingIntent(context, intent(context, kind, id)))
    }

    /** The next time the clock reads [hour]:[minute], strictly after [now]. */
    fun nextOccurrence(hour: Int, minute: Int, now: Long): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (calendar.timeInMillis <= now) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar.timeInMillis
    }

    /** Post the notification for a fired timer or alarm, with its own sound
     * when the file is there and the system default otherwise. */
    fun post(context: Context, kind: String, id: String, title: String, body: String, soundName: String?, soundsDirectory: File) {
        val notifications = context.getSystemService(NotificationManager::class.java) ?: return
        val soundUri = soundUri(context, soundsDirectory, soundName, if (kind == KIND_ALARM) "alarm.flac" else "timer.wav")
        val channelId = ensureChannel(notifications, kind, soundUri)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(if (kind == KIND_ALARM) Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        notifications.notify(id.hashCode(), notification)
    }

    /** One channel per kind and sound: a channel's sound is fixed once it
     * exists, so a different sound means a different channel. */
    private fun ensureChannel(notifications: NotificationManager, kind: String, soundUri: Uri?): String {
        val suffix = soundUri?.lastPathSegment?.lowercase()?.replace(Regex("[^a-z0-9.]"), "-") ?: "default"
        val channelId = "$kind-$suffix"
        if (notifications.getNotificationChannel(channelId) != null) {
            return channelId
        }
        val name = if (kind == KIND_ALARM) "Alarms" else "Timers"
        val channel = NotificationChannel(channelId, name, NotificationManager.IMPORTANCE_HIGH)
        channel.enableVibration(true)
        val usage = if (kind == KIND_ALARM) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION_EVENT
        val attributes = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        if (soundUri != null) {
            channel.setSound(soundUri, attributes)
        }
        notifications.createNotificationChannel(channel)
        return channelId
    }

    /** A content URI the system can play for a sound in `Documents/sounds`,
     * or null when the file (and the fallback) is not there, which leaves the
     * channel on the system default tone. */
    private fun soundUri(context: Context, soundsDirectory: File, name: String?, fallback: String): Uri? {
        val file = SoundFiles.resolve(soundsDirectory, name)
            ?: SoundFiles.resolve(soundsDirectory, fallback)
            ?: return null
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            // The system UI is what plays a channel's sound, so it needs to
            // be let in to the file.
            context.grantUriPermission("com.android.systemui", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            uri
        } catch (error: IllegalArgumentException) {
            null
        }
    }
}

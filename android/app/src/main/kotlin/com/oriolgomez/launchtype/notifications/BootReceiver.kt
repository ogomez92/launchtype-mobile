package com.oriolgomez.launchtype.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Exact alarms do not survive a reboot. Receiving the boot broadcast starts
 * the process, and starting the process builds the stores, which re-arm
 * every enabled alarm and repeating timer; there is nothing left to do here.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) {
            return
        }
        // Touching the application is enough; its onCreate did the work.
        context.applicationContext
    }
}

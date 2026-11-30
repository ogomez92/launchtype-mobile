package com.oriolgomez.launchtype.services

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager

/**
 * TalkBack speech. An announcement is sent through the window's root view;
 * a high-priority one first interrupts whatever is being spoken, so a mode
 * switch or a confirmation is never queued behind stale narration.
 *
 * `announceForAccessibility` is the one announcement mechanism that speaks
 * arbitrary text reliably on every current TalkBack; Compose live regions
 * only announce when their text changes and cannot repeat a phrase, which
 * the result narration needs to do constantly.
 */
class AndroidAnnouncer(context: Context) : Announcer {
    private val manager = context.getSystemService(AccessibilityManager::class.java)

    /** The activity's root view, set while the screen is up. Nothing is
     * spoken without one, which is also what keeps a timer firing into a
     * background process quiet. */
    @Volatile
    var view: View? = null

    override fun say(text: String, high: Boolean) {
        val target = view ?: return
        if (manager == null || !manager.isEnabled) {
            return
        }
        if (high) {
            manager.interrupt()
        }
        @Suppress("DEPRECATION")
        target.announceForAccessibility(text)
    }
}

package com.oriolgomez.launchtype.services

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * The system clipboard. A vault secret is flagged sensitive, which keeps it
 * out of the clipboard preview and off the clipboard history and sync on
 * the versions that have them, and is cleared again by the model once it
 * has had long enough to be pasted, provided nothing else was copied since.
 */
class AndroidPasteboard(context: Context) : Pasteboard {
    private val manager = context.getSystemService(ClipboardManager::class.java)

    /** Whether the clipboard still holds our secret. Our own write bumps the
     * clip-changed callback once; any change after that is someone else's. */
    private var secretOnClipboard = false
    private var ownWritePending = false

    init {
        manager?.addPrimaryClipChangedListener {
            if (ownWritePending) {
                ownWritePending = false
            } else {
                secretOnClipboard = false
            }
        }
    }

    override fun copy(text: String) {
        secretOnClipboard = false
        ownWritePending = true
        manager?.setPrimaryClip(ClipData.newPlainText(LABEL, text))
    }

    override fun copySecret(secret: String) {
        val clip = ClipData.newPlainText(SECRET_LABEL, secret)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        ownWritePending = true
        secretOnClipboard = true
        manager?.setPrimaryClip(clip)
    }

    override fun clearSecretIfStillPresent() {
        val manager = manager ?: return
        if (!secretOnClipboard) {
            return
        }
        // When the description is readable (the app is in front), it is the
        // final word; when it is not, the change tracking above decides.
        val label = try {
            manager.primaryClipDescription?.label
        } catch (error: SecurityException) {
            null
        }
        if (label != null && label != SECRET_LABEL) {
            secretOnClipboard = false
            return
        }
        secretOnClipboard = false
        ownWritePending = true
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                manager.clearPrimaryClip()
            } else {
                manager.setPrimaryClip(ClipData.newPlainText(LABEL, ""))
            }
        } catch (error: Exception) {
            ownWritePending = false
        }
    }

    private companion object {
        const val LABEL = "Launchtype"
        const val SECRET_LABEL = "Launchtype secret"
    }
}

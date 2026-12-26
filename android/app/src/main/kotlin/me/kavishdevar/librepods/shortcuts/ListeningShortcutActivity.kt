package me.kavishdevar.librepods.shortcuts

import android.app.Activity
import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.os.Bundle
import android.widget.Toast
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R

internal const val LISTENING_SHORTCUT_ID = "toggle_listening_mode"
internal const val LISTENING_SHORTCUT_ACTION = "me.kavishdevar.librepods.action.TOGGLE_LISTENING_MODE"

/** Invoked by the launcher as the publisher. Never accept a device or mode from the intent. */
class ListeningShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent?.action == LISTENING_SHORTCUT_ACTION && isUnlockedAndInteractive()) {
            val service = (application as LibrePodsApplication).activeService.value
            if (service == null) {
                Toast.makeText(this, R.string.airpods_not_connected, Toast.LENGTH_SHORT).show()
            } else service.toggleFromLauncher()
        }
        finish()
    }
}

internal fun requestListeningShortcutPin(context: Context): Boolean = try {
    val manager = context.getSystemService(ShortcutManager::class.java)
    manager.isRequestPinShortcutSupported &&
        manager.requestPinShortcut(ShortcutInfo.Builder(context, LISTENING_SHORTCUT_ID).build(), null)
} catch (_: RuntimeException) {
    false
}

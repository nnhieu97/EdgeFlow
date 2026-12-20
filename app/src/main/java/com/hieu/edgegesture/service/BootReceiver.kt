package com.hieu.edgegesture.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.hieu.edgegesture.data.GesturePrefs

/** Restarts EdgeFlow automatically after device reboot or app update when enabled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val prefs = GesturePrefs(context)
            if (prefs.serviceEnabled && Settings.canDrawOverlays(context)) {
                EdgeGestureService.syncRunningState(context)
            }
        }
    }
}

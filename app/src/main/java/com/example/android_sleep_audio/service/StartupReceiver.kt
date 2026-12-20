package com.example.android_sleep_audio.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.android_sleep_audio.data.SettingsStore

/**
 * Restores Extra quiet after a reboot or an app update, so it stays on without opening the app.
 * Both broadcasts are allowed to start a foreground service.
 */
class StartupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!SettingsStore(context).enabled) return
        try {
            AudioControlService.start(context)
        } catch (e: RuntimeException) {
            Log.w("StartupReceiver", "Could not start Extra quiet after ${intent.action}", e)
        }
    }
}

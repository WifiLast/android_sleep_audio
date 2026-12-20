package com.example.android_sleep_audio.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.example.android_sleep_audio.MainActivity

/** Quick Settings tile to toggle the extra-quiet mode without opening the app. */
class QuietTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (AudioControlService.state.value.running) {
            AudioControlService.stop(this)
        } else {
            try {
                AudioControlService.start(this)
            } catch (e: RuntimeException) {
                // Some Android versions block starting a foreground service from here; open the app instead.
                Log.w(TAG, "Could not start service from tile", e)
                openApp()
            }
        }
        refresh(!AudioControlService.state.value.running)
    }

    private fun refresh(running: Boolean = AudioControlService.state.value.running) {
        val tile = qsTile ?: return
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (running) AudioControlService.formatDb(AudioControlService.state.value.gainDb) else null
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val TAG = "QuietTileService"

        fun requestUpdate(context: Context) {
            requestListeningState(context, ComponentName(context, QuietTileService::class.java))
        }
    }
}

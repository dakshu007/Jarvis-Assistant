package com.jarvis.assistant

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import com.jarvis.service.JarvisCoordinator
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

class JarvisQuickSettingsTileService : TileService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface TileDeps {
        fun coordinator(): JarvisCoordinator
    }

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            label = "Ask JARVIS"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = "Voice Ready"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra("extra_open_voice_mode", true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val wrapper = PendingIntentActivityWrapper(
            this,
            901,
            intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            false
        )
        TileServiceCompat.startActivityAndCollapse(this, wrapper)
    }
}

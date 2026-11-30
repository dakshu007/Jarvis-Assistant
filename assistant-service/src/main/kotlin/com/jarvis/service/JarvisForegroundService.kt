package com.jarvis.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.VoiceEngineStage
import com.jarvis.voice.VoiceAudioEngine
import com.jarvis.wakeword.WakeWordController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class JarvisForegroundService : LifecycleService() {

    @Inject lateinit var wakeWordController: WakeWordController
    @Inject lateinit var jarvisCoordinator: JarvisCoordinator
    @Inject lateinit var voiceAudioEngine: VoiceAudioEngine
    @Inject lateinit var settingsRepository: SettingsRepository

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP_ALL -> {
                jarvisCoordinator.stopCurrentTurn()
                wakeWordController.stopListening()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TRIGGER_VOICE -> {
                startForegroundSafe("Listening for your command...")
                jarvisCoordinator.triggerInteractiveVoiceTurn(speakGreeting = false)
                return START_STICKY
            }
            ACTION_PAUSE_WAKE -> {
                wakeWordController.stopListening()
                startForegroundSafe("Wake-word standby paused")
                return START_STICKY
            }
            else -> {
                startForegroundSafe("Standing by for \"Jarvis\" wake word")
                lifecycleScope.launch {
                    val res = wakeWordController.startListening { _ ->
                        jarvisCoordinator.triggerInteractiveVoiceTurn(speakGreeting = true)
                    }
                    res.onSuccess {
                        voiceAudioEngine.updateStage(VoiceEngineStage.WAKE_STANDBY, "Listening for 'Jarvis'")
                        updateNotification("Always-ready wake word active (on-device)")
                    }.onFailure { err ->
                        updateNotification(err.message ?: "Tap Speak to talk to JARVIS")
                    }
                }
                return START_STICKY
            }
        }
    }

    private fun startForegroundSafe(statusText: String) {
        val notification = buildNotification(statusText)
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        wakeWordController.setForegroundRunning(true)
    }

    private fun updateNotification(statusText: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun buildNotification(statusText: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setContentTitle("J.A.R.V.I.S. Standby")
        .setContentText(statusText)
        .setOngoing(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .addAction(
            android.R.drawable.ic_btn_speak_now,
            "Speak",
            PendingIntent.getService(
                this, 1,
                Intent(this, JarvisForegroundService::class.java).setAction(ACTION_TRIGGER_VOICE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        .addAction(
            android.R.drawable.ic_media_pause,
            "Pause",
            PendingIntent.getService(
                this, 2,
                Intent(this, JarvisForegroundService::class.java).setAction(ACTION_PAUSE_WAKE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        .addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Stop",
            PendingIntent.getService(
                this, 3,
                Intent(this, JarvisForegroundService::class.java).setAction(ACTION_STOP_ALL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        .build()

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "JARVIS Wake-Word & Voice Service", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onDestroy() {
        wakeWordController.stopListening()
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? = super.onBind(intent)

    companion object {
        const val CHANNEL_ID = "jarvis_foreground_service"
        const val NOTIFICATION_ID = 7001
        const val ACTION_START_STANDBY = "com.jarvis.action.START_STANDBY"
        const val ACTION_TRIGGER_VOICE = "com.jarvis.action.TRIGGER_VOICE"
        const val ACTION_PAUSE_WAKE = "com.jarvis.action.PAUSE_WAKE"
        const val ACTION_STOP_ALL = "com.jarvis.action.STOP_ALL"

        fun startStandby(context: Context) {
            val intent = Intent(context, JarvisForegroundService::class.java).setAction(ACTION_START_STANDBY)
            ContextCompat.startForegroundService(context, intent)
        }

        fun triggerVoice(context: Context) {
            val intent = Intent(context, JarvisForegroundService::class.java).setAction(ACTION_TRIGGER_VOICE)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopAll(context: Context) {
            val intent = Intent(context, JarvisForegroundService::class.java).setAction(ACTION_STOP_ALL)
            context.startService(intent)
        }
    }
}

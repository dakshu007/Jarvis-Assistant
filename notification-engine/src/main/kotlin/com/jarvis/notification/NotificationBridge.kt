package com.jarvis.notification

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.jarvis.core.database.NotificationDigestEntity
import com.jarvis.core.database.ProductivityDao
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.security.PromptInjectionGuard
import com.jarvis.core.security.SecretRedactor
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

data class ActiveMediaTrack(
    val packageName: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean
)

data class ReplyableAction(
    val key: String,
    val appName: String,
    val action: Notification.Action,
    val remoteInputs: Array<RemoteInput>
)

@Singleton
class NotificationAndMediaBridge @Inject constructor(
    @ApplicationContext private val context: Context,
    private val productivityDao: ProductivityDao
) {
    private val replyCache = ConcurrentHashMap<String, ReplyableAction>()

    fun observeActiveDigests(): Flow<List<NotificationDigestEntity>> =
        productivityDao.observeActiveNotifications()

    suspend fun getRecentDigests(limit: Int = 12): List<NotificationDigestEntity> =
        productivityDao.getActiveNotificationsOnce().take(limit)

    fun registerReplyAction(key: String, appName: String, action: Notification.Action, remoteInputs: Array<RemoteInput>) {
        replyCache[key] = ReplyableAction(key, appName, action, remoteInputs)
    }

    fun unregisterKey(key: String) {
        replyCache.remove(key)
    }

    fun sendNotificationReply(key: String, replyText: String): Result<String> {
        val target = replyCache[key]
            ?: return Result.failure(IllegalStateException("No active replyable notification found for key."))
        val remoteInput = target.remoteInputs.firstOrNull()
            ?: return Result.failure(IllegalStateException("Notification lacks a RemoteInput reply field."))
        return runCatching {
            val bundle = Bundle().apply { putCharSequence(remoteInput.resultKey, replyText) }
            val fillIntent = Intent()
            RemoteInput.addResultsToIntent(target.remoteInputs, fillIntent, bundle)
            target.action.actionIntent.send(context, 0, fillIntent)
            "Reply sent to ${target.appName}."
        }
    }

    fun activeMediaController(): MediaController? {
        return runCatching {
            val msm = context.getSystemService(MediaSessionManager::class.java) ?: return null
            val component = ComponentName(context, JarvisNotificationListenerService::class.java)
            val controllers = msm.getActiveSessions(component)
            controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: controllers.firstOrNull()
        }.getOrNull()
    }

    fun currentMediaMetadata(): ActiveMediaTrack? {
        val ctrl = activeMediaController() ?: return null
        val meta = ctrl.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        val playing = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
        return ActiveMediaTrack(
            packageName = ctrl.packageName,
            title = title.ifBlank { "Active media (${ctrl.packageName})" },
            artist = artist,
            isPlaying = playing
        )
    }

    fun controlMedia(command: String): Result<String> {
        val ctrl = activeMediaController()
            ?: return Result.failure(IllegalStateException("No active MediaSession (grant Notification Access or start a player)."))
        val controls = ctrl.transportControls
        when (command.lowercase()) {
            "play", "resume" -> controls.play()
            "pause" -> controls.pause()
            "next", "skip" -> controls.skipToNext()
            "previous", "prev" -> controls.skipToPrevious()
            "stop" -> controls.stop()
            else -> return Result.failure(IllegalArgumentException("Unsupported media command: $command"))
        }
        return Result.success("Executed '$command' on ${ctrl.packageName}.")
    }

    suspend fun summarizeImportantLocally(): String {
        val items = getRecentDigests(10)
        if (items.isEmpty()) return "No unread notifications captured."
        return buildString {
            appendLine("Recent notifications (${items.size}):")
            items.forEach { n ->
                val safeTitle = PromptInjectionGuard.wrapUntrustedData(n.appName, "${n.title}: ${n.body}")
                val preview = SecretRedactor.redact("${n.title} — ${n.body}").take(140)
                appendLine("• [${n.appName}] $preview${if (safeTitle.injectionDetected) " [flagged untrusted pattern]" else ""}")
            }
        }.trim()
    }
}

class JarvisNotificationListenerService : NotificationListenerService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ListenerDeps {
        fun productivityDao(): ProductivityDao
        fun settingsRepository(): SettingsRepository
        fun bridge(): NotificationAndMediaBridge
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        // Never capture passwords or OTP messages silently
        if (SecretRedactor.containsSensitiveSecretOrCredential("$title $text")) return

        val deps = EntryPointAccessors.fromApplication(applicationContext, ListenerDeps::class.java)
        val appName = runCatching {
            val pm = applicationContext.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName)

        // Check for RemoteInput reply action
        notification.actions?.forEach { action ->
            val inputs = action.remoteInputs
            if (!inputs.isNullOrEmpty()) {
                deps.bridge().registerReplyAction(sbn.key, appName, action, inputs)
            }
        }

        scope.launch {
            val settings = deps.settingsRepository().current()
            if (settings.privacyMode) return@launch
            val allowlist = settings.notificationAllowlistPackages
            if (allowlist.isNotEmpty() && !allowlist.contains(sbn.packageName)) return@launch

            deps.productivityDao().upsertNotification(
                NotificationDigestEntity(
                    key = sbn.key,
                    packageName = sbn.packageName,
                    appName = appName,
                    title = SecretRedactor.redact(title),
                    body = SecretRedactor.redact(text),
                    postedAtMs = sbn.postTime,
                    dismissed = false
                )
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        val deps = EntryPointAccessors.fromApplication(applicationContext, ListenerDeps::class.java)
        deps.bridge().unregisterKey(key)
        scope.launch {
            deps.productivityDao().dismissNotification(key)
        }
    }
}

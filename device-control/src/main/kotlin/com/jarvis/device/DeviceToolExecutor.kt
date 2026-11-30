package com.jarvis.device

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.Telephony
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.jarvis.core.database.AuditAndUsageDao
import com.jarvis.core.database.AuditLogEntity
import com.jarvis.core.database.NoteOrTaskEntity
import com.jarvis.core.database.ProductivityDao
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.ActionStatus
import com.jarvis.core.model.MemoryCategory
import com.jarvis.core.model.RiskLevel
import com.jarvis.core.model.ToolContract
import com.jarvis.core.model.ToolExecutionRequest
import com.jarvis.core.model.ToolExecutionResult
import com.jarvis.core.network.WebSearchService
import com.jarvis.core.permissions.JarvisPermissionManager
import com.jarvis.core.security.AuthorizationTokenManager
import com.jarvis.core.security.BiometricAuthManager
import com.jarvis.core.security.PolicyDecision
import com.jarvis.core.security.PromptInjectionGuard
import com.jarvis.core.security.RiskPolicyEngine
import com.jarvis.core.security.SecretRedactor
import com.jarvis.memory.MemoryRepository
import com.jarvis.notification.NotificationAndMediaBridge
import com.jarvis.vision.VisionProcessor
import com.jarvis.voice.VoiceAudioEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Bridge exposed to :assistant-service's optional JarvisAccessibilityService and Focus coordinator.
 */
object RuntimeServiceHooks {
    @Volatile
    var accessibilityDispatcher: ((action: String, targetText: String?) -> Pair<Boolean, String>)? = null

    @Volatile
    var focusStarter: ((minutes: Int, label: String) -> String)? = null

    @Volatile
    var emergencyStopHandler: (() -> Unit)? = null

    @Volatile
    var screenCaptureRequester: (() -> Unit)? = null
}

data class ContactMatch(
    val displayName: String,
    val phoneNumber: String,
    val lookupKey: String?
)

@Singleton
class DeviceToolExecutor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionManager: JarvisPermissionManager,
    private val policyEngine: RiskPolicyEngine,
    private val tokenManager: AuthorizationTokenManager,
    private val biometricAuthManager: BiometricAuthManager,
    private val settingsRepository: SettingsRepository,
    private val memoryRepository: MemoryRepository,
    private val notificationBridge: NotificationAndMediaBridge,
    private val visionProcessor: VisionProcessor,
    private val voiceAudioEngine: VoiceAudioEngine,
    private val productivityDao: ProductivityDao,
    private val auditAndUsageDao: AuditAndUsageDao,
    private val webSearchService: WebSearchService,
    private val json: Json
) {
    private var torchEnabled: Boolean = false

    fun issueAuthorizationToken(toolId: String, argsJson: String): String =
        tokenManager.issueToken(toolId, argsJson)

    suspend fun execute(
        request: ToolExecutionRequest,
        fromBackgroundOrUntrusted: Boolean = false
    ): ToolExecutionResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val contract = ToolRegistry.find(request.toolId)
            ?: return@withContext ToolExecutionResult(
                callId = request.callId,
                toolId = request.toolId,
                status = ActionStatus.FAILED,
                summary = "Unknown tool '${request.toolId}' rejected by registry.",
                errorCode = "UNKNOWN_TOOL"
            )

        val settings = settingsRepository.current()
        val policy = policyEngine.evaluate(
            contract = contract,
            request = request,
            biometricRequiredForSensitive = settings.biometricForSensitiveActions,
            biometricHardwareAvailable = biometricAuthManager.canAuthenticate(),
            fromBackgroundOrUntrusted = fromBackgroundOrUntrusted
        )

        when (policy) {
            is PolicyDecision.Deny -> {
                val res = ToolExecutionResult(
                    callId = request.callId,
                    toolId = contract.id,
                    status = ActionStatus.FAILED,
                    summary = policy.reason,
                    errorCode = policy.code,
                    riskLevel = contract.riskLevel,
                    durationMs = System.currentTimeMillis() - started
                )
                recordAudit(contract, res, request)
                return@withContext res
            }
            is PolicyDecision.RequireConfirmation -> {
                val res = ToolExecutionResult(
                    callId = request.callId,
                    toolId = contract.id,
                    status = ActionStatus.NEEDS_CONFIRMATION,
                    summary = policy.reason,
                    structuredData = mapOf(
                        "requireBiometric" to policy.requireBiometric.toString(),
                        "argsJson" to request.arguments.toString()
                    ),
                    riskLevel = policy.riskLevel,
                    durationMs = System.currentTimeMillis() - started
                )
                recordAudit(contract, res, request)
                return@withContext res
            }
            PolicyDecision.Allow -> Unit
        }

        val result = runCatching {
            dispatchTool(contract, request)
        }.getOrElse { err ->
            ToolExecutionResult(
                callId = request.callId,
                toolId = contract.id,
                status = ActionStatus.FAILED,
                summary = SecretRedactor.redact(err.message ?: "Execution error in ${contract.id}"),
                errorCode = "EXECUTION_EXCEPTION",
                riskLevel = contract.riskLevel
            )
        }.copy(durationMs = System.currentTimeMillis() - started, riskLevel = contract.riskLevel)

        recordAudit(contract, result, request)
        result
    }

    private suspend fun dispatchTool(contract: ToolContract, req: ToolExecutionRequest): ToolExecutionResult {
        val args = req.arguments
        fun str(k: String): String = args[k]?.jsonPrimitive?.content.orEmpty().trim()
        fun int(k: String, def: Int): Int = args[k]?.jsonPrimitive?.intOrNull ?: def
        fun bool(k: String, def: Boolean): Boolean = args[k]?.jsonPrimitive?.booleanOrNull ?: def

        return when (contract.id) {
            "search_contacts" -> executeSearchContacts(req.callId, str("query"))
            "call_contact" -> executeCallContact(req.callId, str("query"), bool("speakerphone", false))
            "save_contact_alias" -> {
                memoryRepository.saveAlias(str("alias"), str("display_name"), str("phone_number"))
                ToolExecutionResult(
                    req.callId, contract.id, ActionStatus.COMPLETED,
                    summary = "Saved contact alias '${str("alias")}' -> ${str("display_name")} (${str("phone_number")}).",
                    verificationNote = "Stored in encrypted local contact aliases."
                )
            }
            "read_call_log" -> executeReadCallLog(req.callId, int("limit", 8).coerceIn(1, 20))
            "send_sms" -> executeSendSms(req.callId, str("recipient"), str("body"))
            "read_recent_sms" -> executeReadRecentSms(req.callId, int("limit", 5).coerceIn(1, 15))
            "open_messaging_chat" -> executeOpenMessagingChat(req.callId, str("app"), str("recipient"), str("subject"), str("body"))
            "reply_notification" -> executeReplyNotification(req.callId, str("notification_key"), str("reply_text"))
            "open_app" -> executeOpenApp(req.callId, str("app_name"))
            "open_website" -> executeOpenWebsite(req.callId, str("url"))
            "ui_interact" -> executeUiInteract(req.callId, str("action"), str("target_text").ifBlank { null })
            "toggle_flashlight" -> executeFlashlight(req.callId, bool("enabled", true))
            "adjust_volume" -> executeAdjustVolume(req.callId, str("direction"), str("stream").ifBlank { "media" }, int("percent", -1))
            "set_dnd" -> executeSetDnd(req.callId, bool("enabled", true))
            "open_settings_panel" -> executeOpenSettingsPanel(req.callId, str("panel"))
            "get_device_status" -> executeGetDeviceStatus(req.callId)
            "set_alarm" -> executeSetAlarm(req.callId, int("hour", 7), int("minute", 0), str("message").ifBlank { "JARVIS Alarm" })
            "set_timer" -> executeSetTimer(req.callId, int("seconds", 60), str("label").ifBlank { "JARVIS Timer" })
            "read_calendar_events" -> executeReadCalendar(req.callId, int("days_ahead", 3).coerceIn(1, 14))
            "create_calendar_event" -> executeCreateCalendarEvent(req.callId, str("title"), str("start_iso_or_epoch"), int("duration_minutes", 30), str("location"))
            "save_note_or_reminder" -> executeSaveNoteOrReminder(req.callId, str("kind").ifBlank { "NOTE" }, str("title"), str("body"), int("delay_minutes", 0))
            "list_notes_and_tasks" -> executeListNotesAndTasks(req.callId, str("kind").ifBlank { "ALL" })
            "media_control" -> executeMediaControl(req.callId, str("action"))
            "play_media_search" -> executePlayMediaSearch(req.callId, str("query"), str("provider").ifBlank { "spotify" })
            "navigate_to" -> executeNavigateTo(req.callId, str("destination"), str("mode").ifBlank { "directions" })
            "open_ride_app" -> executeOpenRideApp(req.callId, str("provider").ifBlank { "uber" })
            "read_notifications" -> {
                val summary = notificationBridge.summarizeImportantLocally()
                ToolExecutionResult(req.callId, contract.id, ActionStatus.COMPLETED, summary = summary, verificationNote = "Read from local allowlisted notification cache.")
            }
            "search_knowledge_vault" -> {
                val hits = memoryRepository.searchKnowledgeVault(str("query"))
                val txt = if (hits.isEmpty()) "No matching passages found in your Knowledge Vault." else {
                    hits.joinToString("\n\n") { "[${it.docTitle}] ${it.snippet}" }
                }
                ToolExecutionResult(req.callId, contract.id, ActionStatus.COMPLETED, summary = txt, verificationNote = "${hits.size} source snippets matched.")
            }
            "search_web" -> executeSearchWeb(req.callId, str("query"))
            "save_memory_fact" -> executeSaveMemory(req.callId, str("category"), str("key"), str("value"))
            "analyze_screen" -> executeAnalyzeScreen(req.callId)
            "start_focus_session" -> {
                val mins = int("minutes", 50).coerceIn(5, 180)
                val label = str("label").ifBlank { "Deep Focus" }
                val hook = RuntimeServiceHooks.focusStarter
                val msg = hook?.invoke(mins, label) ?: "Focus session '$label' ($mins min) queued."
                ToolExecutionResult(req.callId, contract.id, ActionStatus.COMPLETED, summary = msg, verificationNote = "Focus Guardian timer active.")
            }
            "stop_everything" -> {
                voiceAudioEngine.interruptSpeaking()
                voiceAudioEngine.stopListening()
                RuntimeServiceHooks.emergencyStopHandler?.invoke()
                ToolExecutionResult(req.callId, contract.id, ActionStatus.COMPLETED, summary = "Stopped active speech, microphone capture, and ongoing automation.", verificationNote = "Audio & active tasks halted.")
            }
            "explain_last_action" -> executeExplainLastAction(req.callId)
            else -> ToolExecutionResult(req.callId, contract.id, ActionStatus.FAILED, "Unhandled tool ${contract.id}")
        }
    }

    private suspend fun executeSearchContacts(callId: String, query: String): ToolExecutionResult {
        val alias = memoryRepository.findAlias(query)
        val matches = queryContacts(query)
        if (!permissionManager.hasContacts() && alias == null) {
            return ToolExecutionResult(
                callId, "search_contacts", ActionStatus.NEEDS_USER_ACTION,
                summary = "Contacts permission is missing.",
                missingPermissions = listOf("android.permission.READ_CONTACTS"),
                manualFallbackHint = "Grant Contacts permission or provide a direct phone number."
            )
        }
        val combined = buildList {
            if (alias != null) add("Alias '${alias.alias}': ${alias.displayName} (${alias.phoneNumber})")
            matches.forEach { add("${it.displayName} (${it.phoneNumber})") }
        }.distinct()
        return ToolExecutionResult(
            callId, "search_contacts", ActionStatus.COMPLETED,
            summary = if (combined.isEmpty()) "No contacts matched '$query'." else combined.joinToString("\n"),
            verificationNote = "Queried local aliases and ContactsContract."
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun executeCallContact(callId: String, query: String, speakerphone: Boolean): ToolExecutionResult {
        if (query.isBlank()) {
            return ToolExecutionResult(callId, "call_contact", ActionStatus.NEEDS_USER_ACTION, "Who would you like me to call?")
        }
        // 1. Direct phone number?
        val isRawNumber = query.all { it.isDigit() || it in setOf('+', '-', ' ', '(', ')') } && query.count { it.isDigit() } >= 3
        val aliasMatch = memoryRepository.findAlias(query)

        val resolved: ContactMatch? = when {
            isRawNumber -> ContactMatch(query, query, null)
            aliasMatch != null -> ContactMatch(aliasMatch.displayName, aliasMatch.phoneNumber, aliasMatch.contactLookupKey)
            else -> {
                if (!permissionManager.hasContacts()) {
                    return ToolExecutionResult(
                        callId, "call_contact", ActionStatus.NEEDS_USER_ACTION,
                        summary = "Contacts permission is needed to look up '$query'.",
                        missingPermissions = listOf("android.permission.READ_CONTACTS"),
                        manualFallbackHint = "Grant Contacts permission in Settings or say the phone number."
                    )
                }
                val candidates = queryContacts(query)
                if (candidates.isEmpty()) {
                    return ToolExecutionResult(
                        callId, "call_contact", ActionStatus.FAILED,
                        summary = "I couldn't find '$query' in your contacts or aliases.",
                        errorCode = "CONTACT_NOT_FOUND"
                    )
                }
                val distinctPeople = candidates.distinctBy { "${it.displayName.lowercase()}|${it.phoneNumber.filter { c -> c.isDigit() }.takeLast(10)}" }
                if (distinctPeople.size > 1) {
                    val list = distinctPeople.take(5).joinToString(", ") { "${it.displayName} (${it.phoneNumber})" }
                    return ToolExecutionResult(
                        callId, "call_contact", ActionStatus.NEEDS_USER_ACTION,
                        summary = "Multiple contacts match '$query': $list. Please specify which one.",
                        verificationNote = "Ambiguous contact prevented accidental call."
                    )
                }
                distinctPeople.first()
            }
        }

        val target = resolved ?: return ToolExecutionResult(callId, "call_contact", ActionStatus.FAILED, "Unable to resolve contact.")
        val telUri = Uri.parse("tel:${Uri.encode(target.phoneNumber)}")

        if (permissionManager.hasCallPhone()) {
            val intent = Intent(Intent.ACTION_CALL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            if (speakerphone) {
                val am = context.getSystemService(AudioManager::class.java)
                @Suppress("DEPRECATION")
                am?.isSpeakerphoneOn = true
            }
            return ToolExecutionResult(
                callId, "call_contact", ActionStatus.INITIATED,
                summary = "Calling ${target.displayName} (${target.phoneNumber}).",
                structuredData = mapOf("displayName" to target.displayName, "phoneNumber" to target.phoneNumber),
                verificationNote = "Dialer call initiated via Telecom ACTION_CALL (connection state managed by system phone app)."
            )
        } else {
            val dialIntent = Intent(Intent.ACTION_DIAL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(dialIntent)
            return ToolExecutionResult(
                callId, "call_contact", ActionStatus.NEEDS_USER_ACTION,
                summary = "Opened phone dialer for ${target.displayName} (${target.phoneNumber}). Grant Call Phone permission for direct calling.",
                missingPermissions = listOf("android.permission.CALL_PHONE"),
                verificationNote = "ACTION_DIAL fallback opened; tap Call in the dialer to connect."
            )
        }
    }

    private fun queryContacts(query: String): List<ContactMatch> {
        if (!permissionManager.hasContacts()) return emptyList()
        val out = mutableListOf<ContactMatch>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%$query%")
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            selection,
            args,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )?.use { c ->
            val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val keyIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY)
            while (c.moveToNext() && out.size < 12) {
                val name = c.getString(nameIdx).orEmpty()
                val num = c.getString(numIdx).orEmpty()
                val key = if (keyIdx >= 0) c.getString(keyIdx) else null
                if (name.isNotBlank() && num.isNotBlank()) out.add(ContactMatch(name, num, key))
            }
        }
        return out
    }

    private fun executeReadCallLog(callId: String, limit: Int): ToolExecutionResult {
        if (!permissionManager.hasReadCallLog()) {
            return ToolExecutionResult(
                callId, "read_call_log", ActionStatus.NEEDS_USER_ACTION,
                "Call Log permission not granted.", missingPermissions = listOf("android.permission.READ_CALL_LOG")
            )
        }
        val rows = mutableListOf<String>()
        val proj = arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE)
        context.contentResolver.query(CallLog.Calls.CONTENT_URI, proj, null, null, "${CallLog.Calls.DATE} DESC")?.use { c ->
            while (c.moveToNext() && rows.size < limit) {
                val name = c.getString(0).orEmpty().ifBlank { c.getString(1).orEmpty() }
                val type = when (c.getInt(2)) {
                    CallLog.Calls.INCOMING_TYPE -> "Incoming"
                    CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                    CallLog.Calls.MISSED_TYPE -> "Missed"
                    else -> "Call"
                }
                val time = SimpleDateFormat("MMM d h:mm a", Locale.getDefault()).format(Date(c.getLong(3)))
                rows.add("$type: $name ($time)")
            }
        }
        return ToolExecutionResult(
            callId, "read_call_log", ActionStatus.COMPLETED,
            summary = if (rows.isEmpty()) "Call log is empty." else rows.joinToString("\n"),
            verificationNote = "Read from Android CallLog provider."
        )
    }

    private suspend fun executeSendSms(callId: String, recipientQuery: String, body: String): ToolExecutionResult {
        if (recipientQuery.isBlank() || body.isBlank()) {
            return ToolExecutionResult(callId, "send_sms", ActionStatus.FAILED, "Recipient and message body are required.")
        }
        val alias = memoryRepository.findAlias(recipientQuery)
        val number = when {
            recipientQuery.any { it.isDigit() } && recipientQuery.count { it.isDigit() } >= 3 -> recipientQuery
            alias != null -> alias.phoneNumber
            else -> queryContacts(recipientQuery).firstOrNull()?.phoneNumber
        } ?: return ToolExecutionResult(callId, "send_sms", ActionStatus.FAILED, "Could not resolve recipient '$recipientQuery'.")

        if (permissionManager.hasSendSms()) {
            val smsManager = context.getSystemService(SmsManager::class.java)
            if (smsManager != null) {
                val parts = smsManager.divideMessage(body)
                smsManager.sendMultipartTextMessage(number, null, parts, null, null)
                return ToolExecutionResult(
                    callId, "send_sms", ActionStatus.INITIATED,
                    summary = "SMS sent to $recipientQuery ($number).",
                    verificationNote = "Handed to Android SmsManager carrier queue."
                )
            }
        }
        val draft = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(draft)
        return ToolExecutionResult(
            callId, "send_sms", ActionStatus.NEEDS_USER_ACTION,
            summary = "Opened SMS app with pre-filled draft to $number.",
            missingPermissions = listOf("android.permission.SEND_SMS"),
            verificationNote = "SEND_SMS not granted; tap Send in messaging app."
        )
    }

    private fun executeReadRecentSms(callId: String, limit: Int): ToolExecutionResult {
        if (!permissionManager.hasReadSms()) {
            return ToolExecutionResult(
                callId, "read_recent_sms", ActionStatus.NEEDS_USER_ACTION,
                "READ_SMS permission not granted.", missingPermissions = listOf("android.permission.READ_SMS")
            )
        }
        val items = mutableListOf<String>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            null,
            null,
            "${Telephony.Sms.DATE} DESC"
        )?.use { c ->
            while (c.moveToNext() && items.size < limit) {
                val from = c.getString(0).orEmpty()
                val rawBody = c.getString(1).orEmpty()
                val body = if (SecretRedactor.containsSensitiveSecretOrCredential(rawBody)) {
                    "[Sensitive OTP/credential message hidden for security]"
                } else {
                    PromptInjectionGuard.wrapUntrustedData("sms:$from", rawBody.take(160)).wrappedText
                }
                items.add("From $from: $body")
            }
        }
        return ToolExecutionResult(
            callId, "read_recent_sms", ActionStatus.COMPLETED,
            summary = if (items.isEmpty()) "No recent SMS messages." else items.joinToString("\n"),
            verificationNote = "Read from SMS Inbox with OTP/credential redaction."
        )
    }

    private fun executeOpenMessagingChat(
        callId: String,
        app: String,
        recipient: String,
        subject: String,
        body: String
    ): ToolExecutionResult {
        val intent = when (app.lowercase()) {
            "whatsapp" -> {
                val digits = recipient.filter { it.isDigit() || it == '+' }.removePrefix("+")
                val url = if (digits.isNotBlank()) {
                    "https://wa.me/$digits?text=${URLEncoder.encode(body, "UTF-8")}"
                } else "https://wa.me/?text=${URLEncoder.encode(body, "UTF-8")}"
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            "telegram" -> {
                val handle = recipient.removePrefix("@")
                val uri = if (handle.isNotBlank()) Uri.parse("https://t.me/$handle") else Uri.parse("tg://msg?text=${URLEncoder.encode(body, "UTF-8")}")
                Intent(Intent.ACTION_VIEW, uri)
            }
            "email" -> {
                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(recipient)}")).apply {
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    putExtra(Intent.EXTRA_TEXT, body)
                }
            }
            else -> {
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(recipient)}")).apply {
                    putExtra("sms_body", body)
                }
            }
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return runCatching {
            context.startActivity(intent)
            ToolExecutionResult(callId, "open_messaging_chat", ActionStatus.INITIATED, "Opened $app composer/chat.", verificationNote = "Activity launched via official deep link.")
        }.getOrElse {
            ToolExecutionResult(callId, "open_messaging_chat", ActionStatus.FAILED, "Unable to open $app (${it.message}).")
        }
    }

    private fun executeReplyNotification(callId: String, key: String, replyText: String): ToolExecutionResult {
        if (!permissionManager.isNotificationListenerEnabled()) {
            return ToolExecutionResult(
                callId, "reply_notification", ActionStatus.NEEDS_USER_ACTION,
                "Notification Access is not enabled.",
                manualFallbackHint = "Enable JARVIS in Settings -> Notification access."
            )
        }
        return notificationBridge.sendNotificationReply(key, replyText).fold(
            onSuccess = { msg -> ToolExecutionResult(callId, "reply_notification", ActionStatus.INITIATED, msg, verificationNote = "Sent via Notification RemoteInput.") },
            onFailure = { err -> ToolExecutionResult(callId, "reply_notification", ActionStatus.FAILED, err.message ?: "Reply failed") }
        )
    }

    private fun executeOpenApp(callId: String, appName: String): ToolExecutionResult {
        if (appName.isBlank()) return ToolExecutionResult(callId, "open_app", ActionStatus.FAILED, "App name is required.")
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val q = appName.lowercase(Locale.ROOT)
        val exact = apps.firstOrNull { it.loadLabel(pm).toString().equals(appName, ignoreCase = true) }
        val contains = exact ?: apps.firstOrNull {
            val label = it.loadLabel(pm).toString().lowercase(Locale.ROOT)
            label.contains(q) || q.contains(label) || it.activityInfo.packageName.lowercase().contains(q)
        }
        if (contains == null) {
            return ToolExecutionResult(
                callId, "open_app", ActionStatus.FAILED,
                summary = "I couldn't find an installed app matching '$appName'.",
                errorCode = "APP_NOT_FOUND"
            )
        }
        val pkg = contains.activityInfo.packageName
        val label = contains.loadLabel(pm).toString()
        val launch = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return ToolExecutionResult(callId, "open_app", ActionStatus.FAILED, "$label does not expose a launchable activity.")
        context.startActivity(launch)
        return ToolExecutionResult(
            callId, "open_app", ActionStatus.INITIATED,
            summary = "Opening $label.",
            structuredData = mapOf("packageName" to pkg, "label" to label),
            verificationNote = "Launched $pkg via PackageManager."
        )
    }

    private fun executeOpenWebsite(callId: String, rawUrl: String): ToolExecutionResult {
        val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ToolExecutionResult(callId, "open_website", ActionStatus.INITIATED, "Opening $normalized in browser.")
    }

    private fun executeUiInteract(callId: String, action: String, targetText: String?): ToolExecutionResult {
        if (!permissionManager.isAccessibilityServiceEnabled()) {
            return ToolExecutionResult(
                callId, "ui_interact", ActionStatus.NEEDS_USER_ACTION,
                "Optional Accessibility Service is disabled. Enable it in Settings if you want UI automation.",
                manualFallbackHint = "Opening Accessibility settings is safer than silent control."
            )
        }
        val dispatcher = RuntimeServiceHooks.accessibilityDispatcher
            ?: return ToolExecutionResult(callId, "ui_interact", ActionStatus.FAILED, "Accessibility service is not bound right now.")
        val (ok, msg) = dispatcher(action, targetText)
        return ToolExecutionResult(
            callId, "ui_interact",
            status = if (ok) ActionStatus.COMPLETED else ActionStatus.FAILED,
            summary = msg,
            verificationNote = "Bounded AccessibilityService action executed."
        )
    }

    private fun executeFlashlight(callId: String, enable: Boolean): ToolExecutionResult {
        val cm = context.getSystemService(CameraManager::class.java)
            ?: return ToolExecutionResult(callId, "toggle_flashlight", ActionStatus.FAILED, "CameraManager unavailable.")
        val cameraId = cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return ToolExecutionResult(callId, "toggle_flashlight", ActionStatus.FAILED, "No hardware flashlight found on this device.")

        cm.setTorchMode(cameraId, enable)
        torchEnabled = enable
        return ToolExecutionResult(
            callId, "toggle_flashlight", ActionStatus.COMPLETED,
            summary = if (enable) "Flashlight turned on." else "Flashlight turned off.",
            structuredData = mapOf("torch" to enable.toString(), "cameraId" to cameraId),
            verificationNote = "CameraManager.setTorchMode($cameraId, $enable) succeeded."
        )
    }

    private fun executeAdjustVolume(callId: String, direction: String, stream: String, percent: Int): ToolExecutionResult {
        val am = context.getSystemService(AudioManager::class.java)
            ?: return ToolExecutionResult(callId, "adjust_volume", ActionStatus.FAILED, "AudioManager unavailable.")
        val streamType = when (stream.lowercase()) {
            "ring" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            else -> AudioManager.STREAM_MUSIC
        }
        val max = am.getStreamMaxVolume(streamType).coerceAtLeast(1)
        val before = am.getStreamVolume(streamType)
        when (direction.lowercase()) {
            "up" -> am.adjustStreamVolume(streamType, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "down" -> am.adjustStreamVolume(streamType, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "mute" -> am.setStreamVolume(streamType, 0, AudioManager.FLAG_SHOW_UI)
            "set" -> {
                val target = ((percent.coerceIn(0, 100) / 100.0) * max).toInt()
                am.setStreamVolume(streamType, target, AudioManager.FLAG_SHOW_UI)
            }
        }
        val after = am.getStreamVolume(streamType)
        val afterPct = (after * 100) / max
        return ToolExecutionResult(
            callId, "adjust_volume", ActionStatus.COMPLETED,
            summary = "$stream volume set to $afterPct% ($after/$max).",
            structuredData = mapOf("before" to before.toString(), "after" to after.toString(), "max" to max.toString()),
            verificationNote = "Verified stream volume readback: $before -> $after/$max."
        )
    }

    private fun executeSetDnd(callId: String, enable: Boolean): ToolExecutionResult {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return ToolExecutionResult(callId, "set_dnd", ActionStatus.FAILED, "NotificationManager unavailable.")
        if (!nm.isNotificationPolicyAccessGranted) {
            context.startActivity(permissionManager.settingsIntentForKey("dnd_policy"))
            return ToolExecutionResult(
                callId, "set_dnd", ActionStatus.NEEDS_USER_ACTION,
                summary = "Do Not Disturb policy access is not granted. Opened DND Access settings.",
                manualFallbackHint = "Allow JARVIS Do Not Disturb access and retry."
            )
        }
        val filter = if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
        nm.setInterruptionFilter(filter)
        val actual = nm.currentInterruptionFilter
        return ToolExecutionResult(
            callId, "set_dnd", ActionStatus.COMPLETED,
            summary = if (enable) "Do Not Disturb enabled." else "Do Not Disturb disabled.",
            verificationNote = "Verified currentInterruptionFilter=$actual."
        )
    }

    private fun executeOpenSettingsPanel(callId: String, panel: String): ToolExecutionResult {
        val intent = when (panel.lowercase()) {
            "wifi" -> Intent(Settings.Panel.ACTION_WIFI)
            "internet" -> Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            "volume" -> Intent(Settings.Panel.ACTION_VOLUME)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "airplane" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "battery" -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
            "storage" -> Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ToolExecutionResult(
            callId, "open_settings_panel", ActionStatus.NEEDS_USER_ACTION,
            summary = "Opened Android $panel settings panel — toggle the setting manually as required by Android.",
            verificationNote = "Official Android Settings panel opened."
        )
    }

    private fun executeGetDeviceStatus(callId: String): ToolExecutionResult {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val statusInt = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = statusInt == BatteryManager.BATTERY_STATUS_CHARGING || statusInt == BatteryManager.BATTERY_STATUS_FULL
        val pm = context.getSystemService(PowerManager::class.java)
        val powerSave = pm?.isPowerSaveMode == true

        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val net = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi connected"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular connected"
            else -> "Online"
        }

        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = String.format(Locale.US, "%.1f", stat.availableBytes / (1024.0 * 1024.0 * 1024.0))

        val summary = "Battery is $pct% (${if (charging) "charging" else "discharging"}${if (powerSave) ", Battery Saver ON" else ""}). Network: $net. Free storage: ${freeGb} GB."
        return ToolExecutionResult(
            callId, "get_device_status", ActionStatus.COMPLETED,
            summary = summary,
            structuredData = mapOf("batteryPercent" to pct.toString(), "charging" to charging.toString(), "network" to net, "freeGb" to freeGb),
            verificationNote = "Read live BatteryManager, ConnectivityManager, and StatFs telemetry."
        )
    }

    private fun executeSetAlarm(callId: String, hour: Int, minute: Int, message: String): ToolExecutionResult {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            putExtra(AlarmClock.EXTRA_MESSAGE, message)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            val formatted = String.format(Locale.getDefault(), "%02d:%02d", h, m)
            ToolExecutionResult(callId, "set_alarm", ActionStatus.INITIATED, "Setting alarm '$message' for $formatted.", verificationNote = "Dispatched AlarmClock.ACTION_SET_ALARM.")
        }.getOrElse {
            ToolExecutionResult(callId, "set_alarm", ActionStatus.FAILED, "Clock app did not accept alarm intent: ${it.message}")
        }
    }

    private fun executeSetTimer(callId: String, seconds: Int, label: String): ToolExecutionResult {
        val s = seconds.coerceAtLeast(1)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, s)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolExecutionResult(callId, "set_timer", ActionStatus.INITIATED, "Timer '$label' set for $s seconds.", verificationNote = "Dispatched AlarmClock.ACTION_SET_TIMER.")
        }.getOrElse {
            ToolExecutionResult(callId, "set_timer", ActionStatus.FAILED, "Clock app did not accept timer intent: ${it.message}")
        }
    }

    private fun executeReadCalendar(callId: String, daysAhead: Int): ToolExecutionResult {
        if (!permissionManager.hasPermission(android.Manifest.permission.READ_CALENDAR)) {
            return ToolExecutionResult(
                callId, "read_calendar_events", ActionStatus.NEEDS_USER_ACTION,
                "Calendar read permission not granted.", missingPermissions = listOf("android.permission.READ_CALENDAR")
            )
        }
        val startMs = System.currentTimeMillis()
        val endMs = startMs + daysAhead * 86_400_000L
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .let { ContentUris.appendId(it, startMs); ContentUris.appendId(it, endMs); it.build() }
        val events = mutableListOf<String>()
        val fmt = SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault())
        context.contentResolver.query(
            uri,
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.EVENT_LOCATION),
            null, null, "${CalendarContract.Instances.BEGIN} ASC"
        )?.use { c ->
            while (c.moveToNext() && events.size < 12) {
                val title = c.getString(0).orEmpty()
                val begin = c.getLong(1)
                val loc = c.getString(2).orEmpty()
                events.add("• $title (${fmt.format(Date(begin))})${if (loc.isNotBlank()) " @ $loc" else ""}")
            }
        }
        return ToolExecutionResult(
            callId, "read_calendar_events", ActionStatus.COMPLETED,
            summary = if (events.isEmpty()) "No events scheduled in the next $daysAhead days." else events.joinToString("\n"),
            verificationNote = "Queried CalendarContract.Instances."
        )
    }

    private fun executeCreateCalendarEvent(
        callId: String,
        title: String,
        startStr: String,
        durationMinutes: Int,
        location: String
    ): ToolExecutionResult {
        val startMs = startStr.toLongOrNull() ?: (System.currentTimeMillis() + 3_600_000L)
        val endMs = startMs + durationMinutes.coerceAtLeast(5) * 60_000L
        if (permissionManager.hasPermission(android.Manifest.permission.WRITE_CALENDAR)) {
            val calId = findPrimaryCalendarId()
            if (calId != null) {
                val values = ContentValues().apply {
                    put(CalendarContract.Events.DTSTART, startMs)
                    put(CalendarContract.Events.DTEND, endMs)
                    put(CalendarContract.Events.TITLE, title)
                    put(CalendarContract.Events.EVENT_LOCATION, location)
                    put(CalendarContract.Events.CALENDAR_ID, calId)
                    put(CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
                }
                val inserted = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                if (inserted != null) {
                    return ToolExecutionResult(callId, "create_calendar_event", ActionStatus.COMPLETED, "Calendar event '$title' added.", verificationNote = "Inserted URI $inserted.")
                }
            }
        }
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            if (location.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, location)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ToolExecutionResult(
            callId, "create_calendar_event", ActionStatus.NEEDS_USER_ACTION,
            summary = "Opened Calendar app with pre-filled event '$title'.",
            verificationNote = "Handed to system Calendar insert UI."
        )
    }

    private fun findPrimaryCalendarId(): Long? {
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY),
            "${CalendarContract.Calendars.VISIBLE} = 1",
            null,
            null
        )?.use { c ->
            var fallback: Long? = null
            while (c.moveToNext()) {
                val id = c.getLong(0)
                if (fallback == null) fallback = id
                if (c.getInt(1) == 1) return id
            }
            return fallback
        }
        return null
    }

    private suspend fun executeSaveNoteOrReminder(
        callId: String,
        kind: String,
        title: String,
        body: String,
        delayMinutes: Int
    ): ToolExecutionResult {
        if (title.isBlank()) return ToolExecutionResult(callId, "save_note_or_reminder", ActionStatus.FAILED, "Title cannot be empty.")
        val now = System.currentTimeMillis()
        val dueAt = if (delayMinutes > 0) now + delayMinutes * 60_000L else null
        val id = UUID.randomUUID().toString()
        productivityDao.upsertItem(
            NoteOrTaskEntity(
                id = id,
                kind = kind.uppercase(),
                title = title,
                body = body,
                completed = false,
                dueAtMs = dueAt,
                createdAtMs = now,
                updatedAtMs = now
            )
        )
        if (dueAt != null) {
            val work = OneTimeWorkRequestBuilder<ReminderNotificationWorker>()
                .setInitialDelay(delayMinutes.toLong(), TimeUnit.MINUTES)
                .setInputData(Data.Builder().putString("title", title).putString("id", id).build())
                .build()
            WorkManager.getInstance(context).enqueue(work)
        }
        val suffix = if (dueAt != null) " (reminder scheduled in $delayMinutes min)" else ""
        return ToolExecutionResult(
            callId, "save_note_or_reminder", ActionStatus.COMPLETED,
            summary = "Saved $kind: '$title'$suffix.",
            verificationNote = "Persisted in local Room database."
        )
    }

    private suspend fun executeListNotesAndTasks(callId: String, kind: String): ToolExecutionResult {
        val items = if (kind == "ALL") {
            productivityDao.getOpenByKind("NOTE") +
                productivityDao.getOpenByKind("TASK") +
                productivityDao.getOpenByKind("SHOPPING") +
                productivityDao.getOpenByKind("REMINDER")
        } else {
            productivityDao.getOpenByKind(kind.uppercase())
        }
        val txt = if (items.isEmpty()) "No open items found." else {
            items.take(20).joinToString("\n") { "• [${it.kind}] ${it.title}" }
        }
        return ToolExecutionResult(callId, "list_notes_and_tasks", ActionStatus.COMPLETED, summary = txt, verificationNote = "${items.size} open items.")
    }

    private fun executeMediaControl(callId: String, action: String): ToolExecutionResult {
        if (action == "status") {
            val meta = notificationBridge.currentMediaMetadata()
            return if (meta != null) {
                ToolExecutionResult(
                    callId, "media_control", ActionStatus.COMPLETED,
                    summary = "${if (meta.isPlaying) "Playing" else "Paused"}: ${meta.title} ${if (meta.artist.isNotBlank()) "by ${meta.artist}" else ""} (${meta.packageName})."
                )
            } else {
                ToolExecutionResult(callId, "media_control", ActionStatus.UNVERIFIED, "No active MediaSession detected.")
            }
        }

        val sessionRes = notificationBridge.controlMedia(action)
        if (sessionRes.isSuccess) {
            return ToolExecutionResult(
                callId, "media_control", ActionStatus.COMPLETED,
                summary = sessionRes.getOrThrow(),
                verificationNote = "Controlled active MediaSession transport."
            )
        }

        val keyCode = when (action.lowercase()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val am = context.getSystemService(AudioManager::class.java)
        am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return ToolExecutionResult(
            callId, "media_control", ActionStatus.INITIATED,
            summary = "Dispatched media '$action' key event.",
            verificationNote = "Sent via AudioManager.dispatchMediaKeyEvent (MediaSession access unavailable)."
        )
    }

    private fun executePlayMediaSearch(callId: String, query: String, provider: String): ToolExecutionResult {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val uri = if (provider.lowercase() == "youtube") {
            Uri.parse("https://www.youtube.com/results?search_query=$encoded")
        } else {
            Uri.parse("https://open.spotify.com/search/$encoded")
        }
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return ToolExecutionResult(
            callId, "play_media_search", ActionStatus.INITIATED,
            summary = "Opened $provider search for '$query'.",
            verificationNote = "Launched $provider deep link."
        )
    }

    private fun executeNavigateTo(callId: String, destination: String, mode: String): ToolExecutionResult {
        val encoded = URLEncoder.encode(destination, "UTF-8")
        val uri = if (mode == "search") {
            Uri.parse("geo:0,0?q=$encoded")
        } else {
            Uri.parse("google.navigation:q=$encoded")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            ToolExecutionResult(callId, "navigate_to", ActionStatus.INITIATED, "Opening Maps for '$destination'.")
        }.getOrElse {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=$encoded")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ToolExecutionResult(callId, "navigate_to", ActionStatus.INITIATED, "Opened browser Maps for '$destination'.")
        }
    }

    private fun executeOpenRideApp(callId: String, provider: String): ToolExecutionResult {
        val uri = when (provider.lowercase()) {
            "ola" -> Uri.parse("olacabs://app/launch")
            "lyft" -> Uri.parse("lyft://")
            else -> Uri.parse("uber://")
        }
        return runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ToolExecutionResult(callId, "open_ride_app", ActionStatus.INITIATED, "Opened $provider app for you to review and confirm ride booking.")
        }.getOrElse {
            ToolExecutionResult(callId, "open_ride_app", ActionStatus.FAILED, "$provider app is not installed.")
        }
    }

    private suspend fun executeSearchWeb(callId: String, query: String): ToolExecutionResult {
        val settings = settingsRepository.current()
        if (settings.offlineMode || settings.privacyMode) {
            return ToolExecutionResult(
                callId, "search_web", ActionStatus.FAILED,
                summary = "Web search is disabled while Offline or Privacy Mode is active."
            )
        }
        return webSearchService.instantAnswer(query).fold(
            onSuccess = { ans ->
                val safe = PromptInjectionGuard.wrapUntrustedData("web_search", ans)
                ToolExecutionResult(callId, "search_web", ActionStatus.COMPLETED, summary = safe.wrappedText, verificationNote = "Retrieved from instant answer provider.")
            },
            onFailure = { err ->
                ToolExecutionResult(callId, "search_web", ActionStatus.FAILED, err.message ?: "Web search failed")
            }
        )
    }

    private suspend fun executeSaveMemory(callId: String, categoryStr: String, key: String, value: String): ToolExecutionResult {
        val cat = runCatching { MemoryCategory.valueOf(categoryStr.uppercase()) }.getOrDefault(MemoryCategory.PREFERENCE)
        return memoryRepository.saveFact(cat, key, value, source = "assistant").fold(
            onSuccess = { fact ->
                ToolExecutionResult(callId, "save_memory_fact", ActionStatus.COMPLETED, "Remembered: ${fact.value}", verificationNote = "Saved in Memory Center (${cat.label}).")
            },
            onFailure = { err ->
                ToolExecutionResult(callId, "save_memory_fact", ActionStatus.FAILED, err.message ?: "Unable to store memory.")
            }
        )
    }

    private suspend fun executeAnalyzeScreen(callId: String): ToolExecutionResult {
        if (!visionProcessor.hasActiveScreenCaptureGrant()) {
            RuntimeServiceHooks.screenCaptureRequester?.invoke()
            return ToolExecutionResult(
                callId, "analyze_screen", ActionStatus.NEEDS_USER_ACTION,
                summary = "Screen capture requires your permission first. Approve the Android screen capture prompt, then repeat your question.",
                verificationNote = "MediaProjection consent requested."
            )
        }
        delay(250)
        return visionProcessor.captureAndAnalyzeScreen(includeBase64ForCloud = false).fold(
            onSuccess = { res ->
                ToolExecutionResult(
                    callId, "analyze_screen", ActionStatus.COMPLETED,
                    summary = res.extractedText.ifBlank { "No readable text detected on screen." },
                    structuredData = mapOf("sanitizedContext" to res.sanitizedPromptContext, "injectionFlagged" to res.injectionFlagged.toString()),
                    verificationNote = "Captured frame locally and ran on-device ML Kit OCR."
                )
            },
            onFailure = { err ->
                ToolExecutionResult(callId, "analyze_screen", ActionStatus.FAILED, err.message ?: "Screen capture failed.")
            }
        )
    }

    private suspend fun executeExplainLastAction(callId: String): ToolExecutionResult {
        val recent = auditAndUsageDao.getRecentAuditLogs(5).filter { it.toolId != "explain_last_action" }
        if (recent.isEmpty()) {
            return ToolExecutionResult(callId, "explain_last_action", ActionStatus.COMPLETED, "No prior device actions have been logged yet.")
        }
        val text = recent.take(3).joinToString("\n") { log ->
            "• ${log.actionTitle} [${log.status}] — ${log.summary} (${log.verificationNote})"
        }
        return ToolExecutionResult(
            callId, "explain_last_action", ActionStatus.COMPLETED,
            summary = "Recent actions:\n$text",
            verificationNote = "Read from tamper-visible local audit log."
        )
    }

    private suspend fun recordAudit(contract: ToolContract, result: ToolExecutionResult, request: ToolExecutionRequest) {
        auditAndUsageDao.insertAuditLog(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                toolId = contract.id,
                actionTitle = "${contract.domain.displayName}: ${contract.id}",
                status = result.status.name,
                riskLevel = contract.riskLevel.name,
                permissionsUsedJson = json.encodeToString(contract.requiredPermissions),
                summary = SecretRedactor.redact(result.summary.take(300)),
                verificationNote = result.verificationNote,
                replayArgumentsJson = if (contract.riskLevel != RiskLevel.CRITICAL_RESTRICTED) request.arguments.toString() else null,
                timestampMs = System.currentTimeMillis()
            )
        )
    }
}

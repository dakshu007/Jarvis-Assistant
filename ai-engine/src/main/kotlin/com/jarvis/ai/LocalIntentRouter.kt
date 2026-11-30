package com.jarvis.ai

import com.jarvis.core.model.CommandIntentKind
import com.jarvis.core.model.PersonalityConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed interface LocalRouteDecision {
    data class InstantReply(val text: String, val kind: CommandIntentKind) : LocalRouteDecision
    data class DirectTool(
        val toolId: String,
        val arguments: JsonObject,
        val kind: CommandIntentKind,
        val preReplyHint: String? = null
    ) : LocalRouteDecision

    data class MultiStepOffline(
        val objective: String,
        val steps: List<Pair<String, JsonObject>>
    ) : LocalRouteDecision

    data class CloudReasoning(
        val kind: CommandIntentKind,
        val preferFastTier: Boolean = false,
        val preferDeepTier: Boolean = false
    ) : LocalRouteDecision
}

/**
 * Deterministic on-device command router & offline engine.
 * Handles common local actions cleanly without cloud tokens or network connectivity.
 */
@Singleton
class LocalIntentRouter @Inject constructor() {

    fun route(rawInput: String, personality: PersonalityConfig, offlineOnly: Boolean): LocalRouteDecision {
        val text = rawInput.trim()
        val lower = text.lowercase(Locale.ROOT)
        val address = personality.formOfAddress.ifBlank { "sir" }

        if (text.isBlank()) {
            return LocalRouteDecision.InstantReply("Yes, $address. How can I assist you?", CommandIntentKind.CLARIFICATION)
        }

        // Exact wake / presence greetings
        if (lower in setOf("jarvis", "hey jarvis", "ok jarvis", "hello jarvis", "hi jarvis") ||
            lower.contains("are you there")
        ) {
            return LocalRouteDecision.InstantReply(
                "Yes, $address. How can I assist you?",
                CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        // Emergency stop / interrupt
        if (lower in setOf("stop", "stop everything", "cancel", "cancel everything", "be quiet", "shut up")) {
            return LocalRouteDecision.DirectTool(
                toolId = "stop_everything",
                arguments = JsonObject(emptyMap()),
                kind = CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        // Explain mode
        if (lower.contains("what did you just do") || lower.contains("explain last action") || lower.contains("what happened")) {
            return LocalRouteDecision.DirectTool(
                toolId = "explain_last_action",
                arguments = JsonObject(emptyMap()),
                kind = CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        // Detect compound multi-step commands separated by "and" or commas
        if (looksCompound(lower)) {
            val offlineSteps = splitCompoundOffline(lower)
            if (offlineSteps.size >= 2) {
                return LocalRouteDecision.MultiStepOffline(text, offlineSteps)
            }
            if (!offlineOnly) {
                return LocalRouteDecision.CloudReasoning(
                    kind = CommandIntentKind.MULTI_STEP_TASK,
                    preferDeepTier = true
                )
            }
        }

        parseSingleLocalCommand(text, lower)?.let { return it }

        // Teach mode / routine creation
        if (lower.startsWith("teach:") || lower.contains("create a routine") || lower.contains("save routine") ||
            (lower.contains("focus mode =") || lower.contains("when i say"))
        ) {
            return LocalRouteDecision.CloudReasoning(
                kind = CommandIntentKind.ROUTINE_CREATION,
                preferDeepTier = false
            )
        }

        val isComplex = lower.length > 90 ||
            lower.contains("analyze") || lower.contains("summarize") ||
            lower.contains("explain") || lower.contains("plan") || lower.contains("compare")
        return LocalRouteDecision.CloudReasoning(
            kind = CommandIntentKind.QUESTION,
            preferFastTier = !isComplex && lower.length < 48,
            preferDeepTier = isComplex
        )
    }

    private fun parseSingleLocalCommand(original: String, lower: String): LocalRouteDecision? {
        // Time / date
        if (Regex("""^(what'?s|what is|tell me)\s+(the\s+)?time\b.*""").matches(lower) || lower == "time") {
            val fmt = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
            return LocalRouteDecision.InstantReply("It is currently $fmt.", CommandIntentKind.LOCAL_DEVICE_ACTION)
        }
        if (Regex("""^(what'?s|what is|tell me)\s+(today'?s\s+)?date\b.*""").matches(lower) || lower == "date") {
            val fmt = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()).format(Date())
            return LocalRouteDecision.InstantReply("Today is $fmt.", CommandIntentKind.LOCAL_DEVICE_ACTION)
        }

        // Battery / device status
        if (lower.contains("battery") && (lower.contains("what") || lower.contains("percent") || lower.contains("level") || lower.contains("status"))) {
            return LocalRouteDecision.DirectTool("get_device_status", JsonObject(emptyMap()), CommandIntentKind.LOCAL_DEVICE_ACTION)
        }

        // Flashlight
        if (lower.contains("flashlight") || lower.contains("torch")) {
            val enable = !lower.contains("off") && !lower.contains("disable")
            return LocalRouteDecision.DirectTool(
                "toggle_flashlight",
                buildJsonObject { put("enabled", enable) },
                CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        // Bluetooth / Wi-Fi / Airplane / DND
        if (lower.contains("turn on bluetooth") || lower.contains("enable bluetooth") || lower == "bluetooth settings") {
            return LocalRouteDecision.DirectTool("open_settings_panel", buildJsonObject { put("panel", "bluetooth") }, CommandIntentKind.LOCAL_DEVICE_ACTION)
        }
        if (lower.contains("turn on wi-fi") || lower.contains("turn on wifi") || lower.contains("wifi settings") || lower.contains("wi-fi settings")) {
            return LocalRouteDecision.DirectTool("open_settings_panel", buildJsonObject { put("panel", "wifi") }, CommandIntentKind.LOCAL_DEVICE_ACTION)
        }
        if (lower.contains("do not disturb") || lower.contains("dnd")) {
            val enable = !lower.contains("off") && !lower.contains("disable")
            return LocalRouteDecision.DirectTool("set_dnd", buildJsonObject { put("enabled", enable) }, CommandIntentKind.LOCAL_DEVICE_ACTION)
        }

        // Volume
        if (lower.contains("increase volume") || lower.contains("volume up") || lower.contains("louder")) {
            return LocalRouteDecision.DirectTool("adjust_volume", buildJsonObject { put("direction", "up"); put("stream", "media") }, CommandIntentKind.LOCAL_DEVICE_ACTION)
        }
        if (lower.contains("decrease volume") || lower.contains("volume down") || lower.contains("quieter")) {
            return LocalRouteDecision.DirectTool("adjust_volume", buildJsonObject { put("direction", "down"); put("stream", "media") }, CommandIntentKind.LOCAL_DEVICE_ACTION)
        }
        if (lower == "mute volume" || lower == "mute") {
            return LocalRouteDecision.DirectTool("adjust_volume", buildJsonObject { put("direction", "mute"); put("stream", "media") }, CommandIntentKind.LOCAL_DEVICE_ACTION)
        }

        // Screen analysis / Vision
        if (lower.contains("what's on my screen") || lower.contains("whats on my screen") || lower.contains("read my screen")) {
            return LocalRouteDecision.DirectTool("analyze_screen", buildJsonObject { put("question", original) }, CommandIntentKind.DEVICE_ACTION_CLOUD)
        }

        // Notifications
        if (lower.contains("read") && lower.contains("notification") || lower.contains("summarize notification")) {
            return LocalRouteDecision.DirectTool("read_notifications", JsonObject(emptyMap()), CommandIntentKind.LOCAL_DEVICE_ACTION)
        }

        // Focus routine
        if (lower.contains("start focus") || lower == "focus mode" || lower == "focus routine") {
            return LocalRouteDecision.DirectTool("start_focus_session", buildJsonObject { put("minutes", 50); put("label", "Deep Focus") }, CommandIntentKind.LOCAL_DEVICE_ACTION)
        }

        // Call contact / number
        val callMatch = Regex("""^(?:call|phone|ring|dial)\s+(.+)$""").find(lower)
        if (callMatch != null) {
            val target = original.substring(callMatch.range.first).replaceFirst(Regex("^(?:call|phone|ring|dial)\\s+", RegexOption.IGNORE_CASE), "").trim()
            return LocalRouteDecision.DirectTool(
                "call_contact",
                buildJsonObject { put("query", target) },
                CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        // Open app
        val openMatch = Regex("""^(?:open|launch|start)\s+(.+)$""").find(lower)
        if (openMatch != null && !lower.contains("routine") && !lower.contains("focus")) {
            val appName = original.replaceFirst(Regex("^(?:open|launch|start)\\s+", RegexOption.IGNORE_CASE), "").trim()
            return LocalRouteDecision.DirectTool(
                "open_app",
                buildJsonObject { put("app_name", appName) },
                CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        // Alarm e.g. "Set alarm for 6 AM" or "Set alarm for 6:30 PM"
        val alarmMatch = Regex("""set\s+(?:an?\s+)?alarm\s+(?:for|at)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""", RegexOption.IGNORE_CASE).find(lower)
        if (alarmMatch != null) {
            var hour = alarmMatch.groupValues[1].toIntOrNull() ?: 7
            val minute = alarmMatch.groupValues[2].toIntOrNull() ?: 0
            val amPm = alarmMatch.groupValues[3].lowercase()
            if (amPm == "pm" && hour < 12) hour += 12
            if (amPm == "am" && hour == 12) hour = 0
            return LocalRouteDecision.DirectTool(
                "set_alarm",
                buildJsonObject { put("hour", hour); put("minute", minute); put("message", "JARVIS Alarm") },
                CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        // Timer e.g. "Set timer for 10 minutes"
        val timerMatch = Regex("""set\s+(?:a\s+)?timer\s+(?:for\s+)?(\d+)\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)""", RegexOption.IGNORE_CASE).find(lower)
        if (timerMatch != null) {
            val count = timerMatch.groupValues[1].toIntOrNull() ?: 1
            val unit = timerMatch.groupValues[2].lowercase()
            val seconds = when {
                unit.startsWith("hour") || unit.startsWith("hr") -> count * 3600
                unit.startsWith("min") -> count * 60
                else -> count
            }
            return LocalRouteDecision.DirectTool(
                "set_timer",
                buildJsonObject { put("seconds", seconds); put("label", "JARVIS Timer") },
                CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        // Reminder / Note
        val remindMatch = Regex("""^remind me to\s+(.+)$""", RegexOption.IGNORE_CASE).find(original)
        if (remindMatch != null) {
            return LocalRouteDecision.DirectTool(
                "save_note_or_reminder",
                buildJsonObject {
                    put("kind", "REMINDER")
                    put("title", remindMatch.groupValues[1].trim())
                },
                CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        val rememberMatch = Regex("""^remember(?:\s+that)?\s+(.+)$""", RegexOption.IGNORE_CASE).find(original)
        if (rememberMatch != null) {
            return LocalRouteDecision.DirectTool(
                "save_memory_fact",
                buildJsonObject {
                    put("category", "PREFERENCE")
                    put("key", "User preference")
                    put("value", rememberMatch.groupValues[1].trim())
                },
                CommandIntentKind.LOCAL_DEVICE_ACTION
            )
        }

        // Media controls
        if (lower in setOf("pause", "pause music", "pause media", "play", "resume", "resume music", "next song", "next track", "skip", "previous song", "previous track")) {
            val cmd = when {
                lower.contains("pause") -> "pause"
                lower.contains("next") || lower.contains("skip") -> "next"
                lower.contains("prev") -> "previous"
                else -> "play"
            }
            return LocalRouteDecision.DirectTool("media_control", buildJsonObject { put("action", cmd) }, CommandIntentKind.LOCAL_DEVICE_ACTION)
        }

        return null
    }

    private fun looksCompound(lower: String): Boolean {
        val separators = listOf(" and ", ", ", " then ")
        return separators.count { lower.contains(it) } >= 1 &&
            (lower.contains("open ") || lower.contains("turn on ") || lower.contains("set ") || lower.contains("play "))
    }

    private fun splitCompoundOffline(lower: String): List<Pair<String, JsonObject>> {
        val clauses = lower.split(Regex("""\s*(?:,| and then | then | and )\s*""")).filter { it.isNotBlank() }
        if (clauses.size < 2) return emptyList()
        val mapped = clauses.mapNotNull { clause ->
            when (val r = parseSingleLocalCommand(clause, clause)) {
                is LocalRouteDecision.DirectTool -> r.toolId to r.arguments
                else -> null
            }
        }
        return if (mapped.size == clauses.size) mapped else emptyList()
    }
}

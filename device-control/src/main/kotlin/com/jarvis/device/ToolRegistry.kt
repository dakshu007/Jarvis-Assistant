package com.jarvis.device

import com.jarvis.core.model.ConfirmationPolicy
import com.jarvis.core.model.RiskLevel
import com.jarvis.core.model.ToolContract
import com.jarvis.core.model.ToolDomain
import com.jarvis.core.model.ToolParameterSpec

/**
 * Deterministic registry of all Android tools JARVIS can invoke.
 * The AI model can only request tool IDs declared here; execution & policy enforcement happen outside the model.
 */
object ToolRegistry {

    val allContracts: List<ToolContract> = listOf(
        // 1. Phone & Contacts
        ToolContract(
            id = "search_contacts",
            domain = ToolDomain.PHONE_CONTACTS,
            description = "Search user contacts and confirmed aliases by name or phone number.",
            parameters = listOf(ToolParameterSpec("query", "string", "Contact name, alias, or number", required = true)),
            requiredPermissions = listOf("android.permission.READ_CONTACTS"),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),
        ToolContract(
            id = "call_contact",
            domain = ToolDomain.PHONE_CONTACTS,
            description = "Place a phone call to a contact name, alias (e.g. Mom), or phone number. Clarifies duplicates.",
            parameters = listOf(
                ToolParameterSpec("query", "string", "Contact name, alias, or phone number", required = true),
                ToolParameterSpec("speakerphone", "boolean", "Enable speakerphone if supported", required = false)
            ),
            requiredPermissions = listOf("android.permission.CALL_PHONE", "android.permission.READ_CONTACTS"),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.CONTEXTUAL_OR_FIRST_TIME,
            supportsOffline = true
        ),
        ToolContract(
            id = "save_contact_alias",
            domain = ToolDomain.PHONE_CONTACTS,
            description = "Save a confirmed contact alias such as 'Mom' or 'Dad' mapped to a contact phone number.",
            parameters = listOf(
                ToolParameterSpec("alias", "string", "Alias phrase such as Mom", required = true),
                ToolParameterSpec("display_name", "string", "Contact display name", required = true),
                ToolParameterSpec("phone_number", "string", "Phone number", required = true)
            ),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true
        ),
        ToolContract(
            id = "read_call_log",
            domain = ToolDomain.PHONE_CONTACTS,
            description = "Read recent call log entries when READ_CALL_LOG permission is granted.",
            parameters = listOf(ToolParameterSpec("limit", "integer", "Max entries to return (1-20)", required = false)),
            requiredPermissions = listOf("android.permission.READ_CALL_LOG"),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),

        // 2. Messaging
        ToolContract(
            id = "send_sms",
            domain = ToolDomain.MESSAGING,
            description = "Send an SMS text message to a recipient. Requires explicit confirmation.",
            parameters = listOf(
                ToolParameterSpec("recipient", "string", "Contact name, alias, or phone number", required = true),
                ToolParameterSpec("body", "string", "Text message body", required = true)
            ),
            requiredPermissions = listOf("android.permission.SEND_SMS"),
            riskLevel = RiskLevel.SENSITIVE,
            confirmationPolicy = ConfirmationPolicy.EXPLICIT_USER_CONFIRMATION,
            supportsOffline = true
        ),
        ToolContract(
            id = "read_recent_sms",
            domain = ToolDomain.MESSAGING,
            description = "Read recent authorized incoming SMS messages (automatically masks OTP/credentials).",
            parameters = listOf(ToolParameterSpec("limit", "integer", "Max SMS count (1-15)", required = false)),
            requiredPermissions = listOf("android.permission.READ_SMS"),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),
        ToolContract(
            id = "open_messaging_chat",
            domain = ToolDomain.MESSAGING,
            description = "Open WhatsApp, Telegram, or draft an email in the user's messaging app.",
            parameters = listOf(
                ToolParameterSpec("app", "string", "Messaging app", required = true, enumValues = listOf("whatsapp", "telegram", "email", "sms")),
                ToolParameterSpec("recipient", "string", "Phone number, handle, or email address", required = false),
                ToolParameterSpec("subject", "string", "Email subject", required = false),
                ToolParameterSpec("body", "string", "Pre-filled message body", required = false)
            ),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true
        ),
        ToolContract(
            id = "reply_notification",
            domain = ToolDomain.MESSAGING,
            description = "Send a reply through an active Android notification RemoteInput action.",
            parameters = listOf(
                ToolParameterSpec("notification_key", "string", "Notification key from read_notifications", required = true),
                ToolParameterSpec("reply_text", "string", "Reply text to send", required = true)
            ),
            riskLevel = RiskLevel.SENSITIVE,
            confirmationPolicy = ConfirmationPolicy.EXPLICIT_USER_CONFIRMATION
        ),

        // 3. Apps & UI
        ToolContract(
            id = "open_app",
            domain = ToolDomain.APPS,
            description = "Search installed launchable apps by name (e.g. YouTube, WhatsApp, Spotify, Camera) and open it.",
            parameters = listOf(ToolParameterSpec("app_name", "string", "Application name or keyword", required = true)),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),
        ToolContract(
            id = "open_website",
            domain = ToolDomain.APPS,
            description = "Open an HTTPS website URL in the default browser.",
            parameters = listOf(ToolParameterSpec("url", "string", "HTTPS URL", required = true)),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            idempotent = true
        ),
        ToolContract(
            id = "ui_interact",
            domain = ToolDomain.APPS,
            description = "Optional bounded UI interaction via JarvisAccessibilityService (back, home, scroll, click text, lock).",
            parameters = listOf(
                ToolParameterSpec("action", "string", "Action type", required = true, enumValues = listOf("back", "home", "recents", "scroll_down", "scroll_up", "click_text", "enter_text", "lock_screen", "read_screen_nodes")),
                ToolParameterSpec("target_text", "string", "Target visible UI label or text to enter", required = false)
            ),
            riskLevel = RiskLevel.SENSITIVE,
            confirmationPolicy = ConfirmationPolicy.EXPLICIT_USER_CONFIRMATION
        ),

        // 4. Settings & Hardware
        ToolContract(
            id = "toggle_flashlight",
            domain = ToolDomain.SETTINGS,
            description = "Turn the device camera flashlight torch on or off and verify state.",
            parameters = listOf(ToolParameterSpec("enabled", "boolean", "true for on, false for off", required = true)),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            reversible = true,
            idempotent = true
        ),
        ToolContract(
            id = "adjust_volume",
            domain = ToolDomain.SETTINGS,
            description = "Adjust media, ringtone, or alarm volume up, down, mute, or to a specific percentage.",
            parameters = listOf(
                ToolParameterSpec("direction", "string", "up, down, mute, or set", required = true, enumValues = listOf("up", "down", "mute", "set")),
                ToolParameterSpec("stream", "string", "Audio stream", required = false, enumValues = listOf("media", "ring", "alarm")),
                ToolParameterSpec("percent", "integer", "Target percentage (0-100) when direction=set", required = false)
            ),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            reversible = true
        ),
        ToolContract(
            id = "set_dnd",
            domain = ToolDomain.SETTINGS,
            description = "Enable or disable Do Not Disturb when policy access is granted, or open DND settings.",
            parameters = listOf(ToolParameterSpec("enabled", "boolean", "true to enable DND, false to disable", required = true)),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            reversible = true,
            idempotent = true
        ),
        ToolContract(
            id = "open_settings_panel",
            domain = ToolDomain.SETTINGS,
            description = "Open official Android Settings panel for Wi-Fi, Bluetooth, internet, volume, display, or airplane mode.",
            parameters = listOf(
                ToolParameterSpec("panel", "string", "Target panel", required = true, enumValues = listOf("wifi", "bluetooth", "internet", "volume", "airplane", "display", "battery", "storage"))
            ),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),
        ToolContract(
            id = "get_device_status",
            domain = ToolDomain.SETTINGS,
            description = "Read verified battery percentage, charging state, power save mode, storage space, and network status.",
            parameters = emptyList(),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),

        // 5. Productivity
        ToolContract(
            id = "set_alarm",
            domain = ToolDomain.PRODUCTIVITY,
            description = "Create an Android clock alarm for a specified hour (0-23) and minute (0-59).",
            parameters = listOf(
                ToolParameterSpec("hour", "integer", "Hour in 24h format (0-23)", required = true),
                ToolParameterSpec("minute", "integer", "Minute (0-59)", required = false),
                ToolParameterSpec("message", "string", "Alarm label", required = false)
            ),
            requiredPermissions = listOf("com.android.alarm.permission.SET_ALARM"),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true
        ),
        ToolContract(
            id = "set_timer",
            domain = ToolDomain.PRODUCTIVITY,
            description = "Start a countdown timer for the given duration in seconds.",
            parameters = listOf(
                ToolParameterSpec("seconds", "integer", "Duration in seconds", required = true),
                ToolParameterSpec("label", "string", "Timer label", required = false)
            ),
            requiredPermissions = listOf("com.android.alarm.permission.SET_ALARM"),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true
        ),
        ToolContract(
            id = "read_calendar_events",
            domain = ToolDomain.PRODUCTIVITY,
            description = "Read upcoming calendar events for today or next few days.",
            parameters = listOf(ToolParameterSpec("days_ahead", "integer", "Days to scan (default 3)", required = false)),
            requiredPermissions = listOf("android.permission.READ_CALENDAR"),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),
        ToolContract(
            id = "create_calendar_event",
            domain = ToolDomain.PRODUCTIVITY,
            description = "Create a calendar event via CalendarContract or pre-filled calendar insert intent.",
            parameters = listOf(
                ToolParameterSpec("title", "string", "Event title", required = true),
                ToolParameterSpec("start_iso_or_epoch", "string", "Start time ISO or epoch ms", required = false),
                ToolParameterSpec("duration_minutes", "integer", "Duration in minutes (default 30)", required = false),
                ToolParameterSpec("location", "string", "Optional location", required = false)
            ),
            requiredPermissions = listOf("android.permission.WRITE_CALENDAR"),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.CONTEXTUAL_OR_FIRST_TIME,
            supportsOffline = true
        ),
        ToolContract(
            id = "save_note_or_reminder",
            domain = ToolDomain.PRODUCTIVITY,
            description = "Save a Note, Task, Shopping List item, or scheduled Reminder locally.",
            parameters = listOf(
                ToolParameterSpec("kind", "string", "Item type", required = true, enumValues = listOf("NOTE", "TASK", "SHOPPING", "REMINDER")),
                ToolParameterSpec("title", "string", "Title or item text", required = true),
                ToolParameterSpec("body", "string", "Optional extra notes", required = false),
                ToolParameterSpec("delay_minutes", "integer", "Optional delay in minutes for reminder notification", required = false)
            ),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true
        ),
        ToolContract(
            id = "list_notes_and_tasks",
            domain = ToolDomain.PRODUCTIVITY,
            description = "List open notes, tasks, shopping list items, and reminders.",
            parameters = listOf(ToolParameterSpec("kind", "string", "Filter kind or ALL", required = false)),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),

        // 6. Media
        ToolContract(
            id = "media_control",
            domain = ToolDomain.MEDIA,
            description = "Control active media playback (play, pause, next, previous, stop, status).",
            parameters = listOf(
                ToolParameterSpec("action", "string", "Playback command", required = true, enumValues = listOf("play", "pause", "next", "previous", "stop", "status"))
            ),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            reversible = true
        ),
        ToolContract(
            id = "play_media_search",
            domain = ToolDomain.MEDIA,
            description = "Search for a song, playlist, podcast, or video in Spotify or YouTube.",
            parameters = listOf(
                ToolParameterSpec("query", "string", "Song, playlist, or video query", required = true),
                ToolParameterSpec("provider", "string", "spotify or youtube", required = false, enumValues = listOf("spotify", "youtube"))
            ),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            idempotent = true
        ),

        // 7. Navigation
        ToolContract(
            id = "navigate_to",
            domain = ToolDomain.NAVIGATION,
            description = "Open Maps navigation or search nearby places/directions.",
            parameters = listOf(
                ToolParameterSpec("destination", "string", "Destination address, business, or place", required = true),
                ToolParameterSpec("mode", "string", "directions or search", required = false, enumValues = listOf("directions", "search"))
            ),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            idempotent = true
        ),
        ToolContract(
            id = "open_ride_app",
            domain = ToolDomain.NAVIGATION,
            description = "Open Uber, Ola, or Lyft to let the user review and confirm a ride booking.",
            parameters = listOf(ToolParameterSpec("provider", "string", "uber, ola, or lyft", required = false)),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            idempotent = true
        ),

        // 8. Files, Notifications, Memory & Knowledge
        ToolContract(
            id = "read_notifications",
            domain = ToolDomain.MESSAGING,
            description = "Summarize missed or important notifications stored locally from allowlisted apps.",
            parameters = emptyList(),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),
        ToolContract(
            id = "search_knowledge_vault",
            domain = ToolDomain.FILES,
            description = "Search imported personal documents and notes in the local Knowledge Vault with source citations.",
            parameters = listOf(ToolParameterSpec("query", "string", "Search question or keywords", required = true)),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        ),
        ToolContract(
            id = "search_web",
            domain = ToolDomain.APPS,
            description = "Look up factual instant answers online via configured search provider (disabled in Privacy/Offline mode).",
            parameters = listOf(ToolParameterSpec("query", "string", "Search query", required = true)),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            idempotent = true
        ),
        ToolContract(
            id = "save_memory_fact",
            domain = ToolDomain.MEMORY,
            description = "Remember a user preference, habit, or personal fact (never secrets/OTPs/cards).",
            parameters = listOf(
                ToolParameterSpec("category", "string", "PREFERENCE, PERSON, FACT, HABIT, INSTRUCTION", required = true),
                ToolParameterSpec("key", "string", "Short topic key", required = true),
                ToolParameterSpec("value", "string", "Detail to remember", required = true)
            ),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true
        ),

        // 9. Vision & Orchestration
        ToolContract(
            id = "analyze_screen",
            domain = ToolDomain.CAMERA_VISION,
            description = "Capture and OCR-analyze the current screen (requires active MediaProjection session consent).",
            parameters = listOf(ToolParameterSpec("question", "string", "What to analyze or explain on screen", required = false)),
            riskLevel = RiskLevel.PERSONAL,
            confirmationPolicy = ConfirmationPolicy.CONTEXTUAL_OR_FIRST_TIME
        ),
        ToolContract(
            id = "start_focus_session",
            domain = ToolDomain.AUTOMATION,
            description = "Start a Focus Guardian session with optional DND and target timer.",
            parameters = listOf(
                ToolParameterSpec("minutes", "integer", "Focus duration in minutes (default 50)", required = false),
                ToolParameterSpec("label", "string", "Session label", required = false)
            ),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true
        ),
        ToolContract(
            id = "stop_everything",
            domain = ToolDomain.AUTOMATION,
            description = "Emergency stop: immediately cancel active voice speech, listening, focus timer, and media playback.",
            parameters = emptyList(),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true
        ),
        ToolContract(
            id = "explain_last_action",
            domain = ToolDomain.AUTOMATION,
            description = "Explain the most recent executed actions, permissions used, and verified outcomes.",
            parameters = emptyList(),
            riskLevel = RiskLevel.LOW,
            confirmationPolicy = ConfirmationPolicy.NONE,
            supportsOffline = true,
            idempotent = true
        )
    )

    fun find(toolId: String): ToolContract? = allContracts.find { it.id == toolId }
}

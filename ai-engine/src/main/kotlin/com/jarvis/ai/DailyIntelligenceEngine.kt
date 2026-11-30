package com.jarvis.ai

import com.jarvis.core.database.AuditAndUsageDao
import com.jarvis.core.database.ProductivityDao
import com.jarvis.core.model.AssistantSettings
import com.jarvis.core.model.ContextSnapshot
import com.jarvis.core.network.WeatherService
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

data class DailyBriefingResult(
    val greeting: String,
    val summaryText: String,
    val weatherLine: String?,
    val openTasksCount: Int,
    val unreadDigestCount: Int
)

data class PredictiveSuggestion(
    val id: String,
    val title: String,
    val prompt: String,
    val reason: String
)

@Singleton
class DailyIntelligenceEngine @Inject constructor(
    private val weatherService: WeatherService,
    private val productivityDao: ProductivityDao,
    private val auditAndUsageDao: AuditAndUsageDao
) {
    suspend fun buildBriefing(
        settings: AssistantSettings,
        contextSnapshot: ContextSnapshot?
    ): DailyBriefingResult {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val address = settings.personality.formOfAddress.ifBlank { "sir" }
        val greeting = when {
            hour < 12 -> "Good morning, $address."
            hour < 17 -> "Good afternoon, $address."
            else -> "Good evening, $address."
        }

        val weather = if (!settings.offlineMode && !settings.privacyMode) {
            weatherService.fetchCurrentWeather(settings.weatherCity, settings.weatherLat, settings.weatherLon).getOrNull()
        } else null
        val weatherLine = weather?.let {
            "${it.city}: ${it.temperatureCelsius.toInt()}°C, ${it.condition}"
        }

        val tasks = productivityDao.getOpenByKind("TASK") + productivityDao.getOpenByKind("REMINDER")
        val notifications = productivityDao.getActiveNotificationsOnce()
        val recentActions = auditAndUsageDao.getRecentAuditLogs(5)

        val summary = buildString {
            appendLine(greeting)
            if (weatherLine != null) appendLine("Weather — $weatherLine.")
            if (!contextSnapshot?.nextCalendarEvent.isNullOrBlank()) {
                appendLine("Upcoming event: ${contextSnapshot?.nextCalendarEvent}.")
            }
            appendLine("You have ${tasks.size} open tasks/reminders and ${notifications.size} active notification digests.")
            if (contextSnapshot != null && contextSnapshot.batteryPercent <= 25 && !contextSnapshot.isCharging) {
                appendLine("Battery is at ${contextSnapshot.batteryPercent}%. Consider connecting a charger or enabling battery saver.")
            }
            if (recentActions.isNotEmpty()) {
                appendLine("Most recent action: ${recentActions.first().actionTitle} (${recentActions.first().status}).")
            }
        }.trim()

        return DailyBriefingResult(
            greeting = greeting,
            summaryText = summary,
            weatherLine = weatherLine,
            openTasksCount = tasks.size,
            unreadDigestCount = notifications.size
        )
    }

    fun suggestActions(
        settings: AssistantSettings,
        contextSnapshot: ContextSnapshot?,
        openTasksCount: Int,
        notificationCount: Int
    ): List<PredictiveSuggestion> {
        if (!settings.predictiveSuggestionsEnabled) return emptyList()
        val suggestions = mutableListOf<PredictiveSuggestion>()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

        if (hour in 6..10) {
            suggestions += PredictiveSuggestion("briefing", "Morning Briefing", "Give me my morning briefing", "Morning routine window")
        }
        if (!contextSnapshot?.nextCalendarEvent.isNullOrBlank()) {
            suggestions += PredictiveSuggestion(
                "next_event",
                "Prepare for Next Event",
                "Summarize my upcoming event: ${contextSnapshot?.nextCalendarEvent}",
                "Upcoming calendar event detected"
            )
        }
        if (notificationCount > 0) {
            suggestions += PredictiveSuggestion(
                "notif_summary",
                "Read Important Notifications ($notificationCount)",
                "Read important notifications",
                "Selected notification digests pending"
            )
        }
        if (openTasksCount > 0) {
            suggestions += PredictiveSuggestion(
                "focus",
                "Start 50m Focus Session",
                "Start focus routine",
                "$openTasksCount pending tasks"
            )
        }
        if (contextSnapshot != null && contextSnapshot.batteryPercent <= 20) {
            suggestions += PredictiveSuggestion(
                "battery",
                "Check Power & Battery Status",
                "What's my battery percentage?",
                "Battery at ${contextSnapshot.batteryPercent}%"
            )
        }
        return suggestions.take(4)
    }
}

package com.jarvis.automation

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.CalendarContract
import com.jarvis.core.database.AuditAndUsageDao
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.ContextSnapshot
import com.jarvis.core.network.WeatherService
import com.jarvis.core.permissions.JarvisPermissionManager
import com.jarvis.notification.NotificationAndMediaBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContextEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionManager: JarvisPermissionManager,
    private val settingsRepository: SettingsRepository,
    private val notificationBridge: NotificationAndMediaBridge,
    private val auditAndUsageDao: AuditAndUsageDao,
    private val weatherService: WeatherService
) {
    private var cachedWeatherSummary: String? = null
    private var lastWeatherFetchMs: Long = 0L

    suspend fun capture(includeWeatherFetch: Boolean = false): ContextSnapshot {
        val now = Date()
        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault()).format(now)
        val dateFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now)

        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        val statusInt = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = statusInt == BatteryManager.BATTERY_STATUS_CHARGING || statusInt == BatteryManager.BATTERY_STATUS_FULL
        val powerSave = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true

        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val netStatus = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            else -> "Online"
        }

        val btNames = if (permissionManager.hasBluetoothConnect()) {
            runCatching {
                val bm = context.getSystemService(BluetoothManager::class.java)
                bm?.adapter?.bondedDevices?.take(3)?.mapNotNull { it.name }.orEmpty()
            }.getOrDefault(emptyList())
        } else emptyList()

        val activeMedia = notificationBridge.currentMediaMetadata()?.let {
            "${it.title} (${if (it.isPlaying) "playing" else "paused"})"
        }

        val nextEvent = readNextCalendarEvent()
        val recent = auditAndUsageDao.getRecentAuditLogs(4).map { it.actionTitle }

        val settings = settingsRepository.current()
        if (includeWeatherFetch && !settings.offlineMode && !settings.privacyMode &&
            (System.currentTimeMillis() - lastWeatherFetchMs > 900_000L || cachedWeatherSummary == null)
        ) {
            weatherService.fetchCurrentWeather(settings.weatherCity, settings.weatherLat, settings.weatherLon)
                .onSuccess { w ->
                    cachedWeatherSummary = "${w.city}: ${w.temperatureCelsius.toInt()}°C, ${w.condition}"
                    lastWeatherFetchMs = System.currentTimeMillis()
                }
        }

        return ContextSnapshot(
            localTimeFormatted = timeFmt,
            localDateFormatted = dateFmt,
            batteryPercent = pct,
            isCharging = charging,
            isPowerSaveMode = powerSave,
            networkStatus = netStatus,
            bluetoothConnectedNames = btNames,
            activeMediaTitle = activeMedia,
            nextCalendarEvent = nextEvent,
            weatherSummary = cachedWeatherSummary,
            recentCommands = recent
        )
    }

    private fun readNextCalendarEvent(): String? {
        if (!permissionManager.hasPermission(android.Manifest.permission.READ_CALENDAR)) return null
        val nowMs = System.currentTimeMillis()
        val endMs = nowMs + 86_400_000L
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .let { android.content.ContentUris.appendId(it, nowMs); android.content.ContentUris.appendId(it, endMs); it.build() }
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
                null, null, "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { c ->
                if (c.moveToFirst()) {
                    val title = c.getString(0).orEmpty()
                    val t = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(c.getLong(1)))
                    "$title at $t"
                } else null
            }
        }.getOrNull()
    }
}

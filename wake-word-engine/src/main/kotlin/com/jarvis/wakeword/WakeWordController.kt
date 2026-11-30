package com.jarvis.wakeword

import ai.picovoice.porcupine.Porcupine
import ai.picovoice.porcupine.PorcupineException
import ai.picovoice.porcupine.PorcupineManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.WakeWordDiagnosticsReport
import com.jarvis.core.model.WakeWordKeywordMode
import com.jarvis.core.model.WakeWordStatus
import com.jarvis.core.permissions.JarvisPermissionManager
import com.jarvis.core.security.SecureVault
import com.jarvis.core.security.VaultKeys
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * On-device wake-word manager powered by Picovoice Porcupine ("JARVIS" built-in keyword or custom .ppn).
 * Pre-trigger audio stays 100% on-device inside Porcupine's local audio processor; no cloud upload occurs until triggered.
 */
@Singleton
class WakeWordController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secureVault: SecureVault,
    private val settingsRepository: SettingsRepository,
    private val permissionManager: JarvisPermissionManager
) {
    private var porcupineManager: PorcupineManager? = null
    private val _status = MutableStateFlow(WakeWordStatus())
    val status: StateFlow<WakeWordStatus> = _status.asStateFlow()

    suspend fun startListening(onWakeWordDetected: (keywordIndex: Int) -> Unit): Result<WakeWordStatus> {
        stopListening()
        val settings = settingsRepository.current()
        if (!permissionManager.hasMicrophone()) {
            val s = WakeWordStatus(
                active = false,
                mode = WakeWordKeywordMode.MANUAL_ONLY,
                diagnosticSummary = "Microphone permission is required for wake-word standby."
            )
            _status.value = s
            return Result.failure(SecurityException(s.diagnosticSummary))
        }

        val accessKey = secureVault.getSecret(VaultKeys.PICOVOICE_ACCESS_KEY).orEmpty()
        if (accessKey.isBlank()) {
            val s = WakeWordStatus(
                active = false,
                mode = WakeWordKeywordMode.MANUAL_ONLY,
                sensitivity = settings.wakeWordSensitivity,
                screenOffWarning = "Picovoice AccessKey not configured. Use Quick Settings tile, widget, bubble, or tap-to-talk.",
                diagnosticSummary = "Porcupine AccessKey missing; manual triggers active."
            )
            _status.value = s
            return Result.failure(IllegalStateException(s.diagnosticSummary))
        }

        val sensitivity = settings.wakeWordSensitivity.coerceIn(0.1f, 0.95f)
        val customPath = settings.customWakeWordPath
        val useCustomPpn = settings.wakeWordMode == WakeWordKeywordMode.CUSTOM_PPN_HEY_JARVIS &&
            customPath.isNotBlank() &&
            File(customPath).exists()

        return try {
            val builder = PorcupineManager.Builder()
                .setAccessKey(accessKey)
                .setSensitivity(sensitivity)

            if (useCustomPpn) {
                builder.setKeywordPaths(arrayOf(customPath))
            } else {
                builder.setKeyword(Porcupine.BuiltInKeyword.JARVIS)
            }

            val manager = builder.build(context) { index ->
                val now = System.currentTimeMillis()
                val last = _status.value.lastTriggerEpochMs
                val cooldown = _status.value.falseTriggerCooldownMs
                if (now - last >= cooldown) {
                    _status.update { it.copy(lastTriggerEpochMs = now) }
                    onWakeWordDetected(index)
                }
            }
            manager.start()
            porcupineManager = manager

            val btAvailable = hasBluetoothMic()
            val updated = WakeWordStatus(
                active = true,
                mode = if (useCustomPpn) WakeWordKeywordMode.CUSTOM_PPN_HEY_JARVIS else WakeWordKeywordMode.BUILTIN_JARVIS,
                sensitivity = sensitivity,
                bluetoothMicAvailable = btAvailable,
                foregroundServiceRunning = true,
                screenOffWarning = if (permissionManager.isPowerSaveMode()) {
                    "Battery Saver is active; OEM background restrictions may pause mic when screen is off."
                } else {
                    "Screen-off wake word relies on active Foreground Microphone Service; DSP hotwording requires system privileges."
                },
                diagnosticSummary = "On-device Porcupine active (${if (useCustomPpn) "Hey Jarvis .ppn" else "JARVIS built-in"})."
            )
            _status.value = updated
            Result.success(updated)
        } catch (e: PorcupineException) {
            val err = WakeWordStatus(
                active = false,
                mode = WakeWordKeywordMode.MANUAL_ONLY,
                sensitivity = sensitivity,
                diagnosticSummary = "Porcupine initialization failed: ${e.message ?: "Verify AccessKey or .ppn model"}"
            )
            _status.value = err
            Result.failure(e)
        }
    }

    fun stopListening() {
        runCatching {
            porcupineManager?.stop()
            porcupineManager?.delete()
        }
        porcupineManager = null
        _status.update { it.copy(active = false, foregroundServiceRunning = false, diagnosticSummary = "Standby paused") }
    }

    fun setForegroundRunning(running: Boolean) {
        _status.update { it.copy(foregroundServiceRunning = running) }
    }

    suspend fun runDiagnostics(): WakeWordDiagnosticsReport {
        val settings = settingsRepository.current()
        val keyPresent = !secureVault.getSecret(VaultKeys.PICOVOICE_ACCESS_KEY).isNullOrBlank()
        val customExists = settings.customWakeWordPath.isNotBlank() && File(settings.customWakeWordPath).exists()
        val batteryUnrestricted = permissionManager.isIgnoringBatteryOptimizations()
        val powerSave = permissionManager.isPowerSaveMode()

        val riskNote = when {
            !batteryUnrestricted -> "Battery optimization is enabled; Android may stop background mic service after screen-off."
            powerSave -> "Device Battery Saver is currently ON; background recording can be throttled."
            else -> "Foreground microphone service eligible; note third-party apps cannot access locked Qualcomm/Pixel Always-On DSP hotword."
        }

        return WakeWordDiagnosticsReport(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            androidVersion = Build.VERSION.SDK_INT,
            hasMicPermission = permissionManager.hasMicrophone(),
            hasNotificationPermission = permissionManager.hasNotifications(),
            batteryOptimizationIgnored = batteryUnrestricted,
            isPowerSaveMode = powerSave,
            isDefaultAssistant = permissionManager.isDefaultAssistant(),
            porcupineKeyConfigured = keyPresent,
            customPpnConfigured = customExists,
            screenOffRiskNote = riskNote,
            oemGuidance = permissionManager.oemCompatibilityAdvice()
        )
    }

    private fun hasBluetoothMic(): Boolean {
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        return am.getDevices(AudioManager.GET_DEVICES_INPUTS).any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }
}

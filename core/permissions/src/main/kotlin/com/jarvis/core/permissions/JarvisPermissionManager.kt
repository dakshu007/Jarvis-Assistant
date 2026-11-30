package com.jarvis.core.permissions

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.jarvis.core.model.PermissionStatusItem
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JarvisPermissionManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasMicrophone(): Boolean = hasPermission(Manifest.permission.RECORD_AUDIO)
    fun hasContacts(): Boolean = hasPermission(Manifest.permission.READ_CONTACTS)
    fun hasCallPhone(): Boolean = hasPermission(Manifest.permission.CALL_PHONE)
    fun hasSendSms(): Boolean = hasPermission(Manifest.permission.SEND_SMS)
    fun hasReadSms(): Boolean = hasPermission(Manifest.permission.READ_SMS)
    fun hasReadCallLog(): Boolean = hasPermission(Manifest.permission.READ_CALL_LOG)
    fun hasCalendar(): Boolean =
        hasPermission(Manifest.permission.READ_CALENDAR) && hasPermission(Manifest.permission.WRITE_CALENDAR)
    fun hasCamera(): Boolean = hasPermission(Manifest.permission.CAMERA)
    fun hasLocation(): Boolean = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
    fun hasNotifications(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        } else true

    fun hasBluetoothConnect(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        } else true

    fun isDefaultAssistant(): Boolean {
        val rm = context.getSystemService(RoleManager::class.java) ?: return false
        return if (rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
            rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
        } else {
            false
        }
    }

    fun createAssistantRoleIntent(): Intent? {
        val rm = context.getSystemService(RoleManager::class.java) ?: return null
        return if (rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
            rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
        } else {
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
        }
    }

    fun isNotificationListenerEnabled(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun isDndPolicyGranted(): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun canWriteSystemSettings(): Boolean = Settings.System.canWrite(context)

    fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isPowerSaveMode(): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isPowerSaveMode
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        val am = context.getSystemService(AccessibilityManager::class.java) ?: return false
        val enabled = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        return enabled.any { it.resolveInfo?.serviceInfo?.packageName == context.packageName }
    }

    fun snapshotAll(): List<PermissionStatusItem> = buildList {
        add(
            PermissionStatusItem(
                key = Manifest.permission.RECORD_AUDIO,
                title = "Microphone",
                description = "Required for voice commands, ElevenLabs STT, and local wake word.",
                granted = hasMicrophone(),
                requiredForCore = true,
                fallbackNote = "Text conversation and device control tiles remain usable without mic."
            )
        )
        add(
            PermissionStatusItem(
                key = "role_assistant",
                title = "Default Digital Assistant",
                description = "Lets JARVIS respond to system assistant gesture and headset activation.",
                granted = isDefaultAssistant(),
                requiredForCore = false,
                fallbackNote = "You can still launch JARVIS from the app, Quick Settings tile, or home widget."
            )
        )
        add(
            PermissionStatusItem(
                key = Manifest.permission.READ_CONTACTS,
                title = "Contacts",
                description = "Resolves names and confirmed aliases such as Mom or Dad before calling.",
                granted = hasContacts(),
                requiredForCore = false,
                fallbackNote = "Direct phone numbers can still be dialed manually via DIAL intent."
            )
        )
        add(
            PermissionStatusItem(
                key = Manifest.permission.CALL_PHONE,
                title = "Place Phone Calls",
                description = "Initiates requested calls directly instead of stopping at the dialer pad.",
                granted = hasCallPhone(),
                requiredForCore = false,
                fallbackNote = "Falls back safely to opening the system dialer pre-filled with the number."
            )
        )
        add(
            PermissionStatusItem(
                key = Manifest.permission.SEND_SMS,
                title = "SMS Messaging",
                description = "Sends explicitly confirmed SMS messages; reads recent texts if READ_SMS allowed.",
                granted = hasSendSms(),
                requiredForCore = false,
                fallbackNote = "Falls back to opening your SMS app with a pre-filled draft."
            )
        )
        add(
            PermissionStatusItem(
                key = Manifest.permission.READ_CALENDAR,
                title = "Calendar",
                description = "Reads upcoming events for Daily Intelligence and creates new events.",
                granted = hasCalendar(),
                requiredForCore = false,
                fallbackNote = "Falls back to opening a pre-filled calendar insert intent."
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(
                PermissionStatusItem(
                    key = Manifest.permission.POST_NOTIFICATIONS,
                    title = "Notifications",
                    description = "Shows active microphone standby indicator, reminders, and Focus Guardian alerts.",
                    granted = hasNotifications(),
                    requiredForCore = true,
                    fallbackNote = "Foreground mic status cannot show persistently in the shade without this."
                )
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(
                PermissionStatusItem(
                    key = Manifest.permission.BLUETOOTH_CONNECT,
                    title = "Bluetooth Audio",
                    description = "Routes voice audio and detects connected headsets for Context Engine.",
                    granted = hasBluetoothConnect(),
                    requiredForCore = false,
                    fallbackNote = "Uses built-in earpiece/speakerphone routing."
                )
            )
        }
        add(
            PermissionStatusItem(
                key = Manifest.permission.CAMERA,
                title = "Camera",
                description = "Used only when you invoke Camera/QR/Vision analysis.",
                granted = hasCamera(),
                requiredForCore = false,
                fallbackNote = "Can still analyze images selected from Gallery or Storage Access Framework."
            )
        )
        add(
            PermissionStatusItem(
                key = "notification_listener",
                title = "Notification Access",
                description = "Enables selective missed-notification summaries and MediaSession controls.",
                granted = isNotificationListenerEnabled(),
                requiredForCore = false,
                fallbackNote = "Only allowlisted apps are summarized locally; never bulk-uploaded."
            )
        )
        add(
            PermissionStatusItem(
                key = "dnd_policy",
                title = "Do Not Disturb Control",
                description = "Allows Focus Guardian and DND routines to toggle Focus/DND directly.",
                granted = isDndPolicyGranted(),
                requiredForCore = false,
                fallbackNote = "Opens Android DND settings panel when ungranted."
            )
        )
        add(
            PermissionStatusItem(
                key = "battery_unrestricted",
                title = "Unrestricted Battery (Wake Word)",
                description = "Prevents aggressive OS killing of always-ready foreground standby.",
                granted = isIgnoringBatteryOptimizations(),
                requiredForCore = false,
                fallbackNote = oemCompatibilityAdvice()
            )
        )
        add(
            PermissionStatusItem(
                key = "overlay_bubble",
                title = "Floating Bubble Overlay",
                description = "Optional quick-access orb trigger over other apps.",
                granted = canDrawOverlays(),
                requiredForCore = false,
                fallbackNote = "Quick Settings tile and home widget require no overlay permission."
            )
        )
        add(
            PermissionStatusItem(
                key = "accessibility_service",
                title = "Optional Accessibility Interaction",
                description = "Off by default. Performs bounded user-authorized UI actions with live cancel pill.",
                granted = isAccessibilityServiceEnabled(),
                requiredForCore = false,
                fallbackNote = "Never touches password, OTP, permission, or financial screens."
            )
        )
    }

    fun settingsIntentForKey(key: String): Intent {
        val pkgUri = Uri.fromParts("package", context.packageName, null)
        return when (key) {
            "role_assistant" -> createAssistantRoleIntent() ?: Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
            "notification_listener" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            "dnd_policy" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            "overlay_bubble" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)
            "write_settings" -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri)
            "battery_unrestricted" -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri)
            "accessibility_service" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun oemCompatibilityAdvice(): String {
        val mfg = Build.MANUFACTURER.lowercase()
        return when {
            mfg.contains("samsung") -> "Samsung One UI: Disable 'Put unused apps to sleep' for JARVIS in Device Care -> Battery -> Background usage limits."
            mfg.contains("xiaomi") || mfg.contains("redmi") || mfg.contains("poco") -> "Xiaomi MIUI/HyperOS: Enable Autostart and set Battery saver to 'No restrictions' in App Info."
            mfg.contains("oneplus") || mfg.contains("oppo") || mfg.contains("realme") -> "ColorOS/OxygenOS: Enable 'Allow background activity' and lock JARVIS in Recents."
            mfg.contains("vivo") || mfg.contains("iqoo") -> "Funtouch/OriginOS: Enable High Background Power Consumption in Battery settings."
            else -> "Standard Android: Keep battery usage Unrestricted for reliable foreground wake-word standby. Screen-off DSP hotwording requires system-privileged apps on most devices."
        }
    }
}

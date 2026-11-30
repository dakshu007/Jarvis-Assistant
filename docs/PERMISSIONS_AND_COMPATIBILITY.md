# Permissions, OEM Compatibility & Feature Matrix

## Permission Handling & Fallbacks

| Permission / Role | Purpose | Graceful Fallback When Denied |
|---|---|---|
| `RECORD_AUDIO` | Voice commands, ElevenLabs STT, wake word | Text conversation, quick action chips, and device panels remain functional |
| `READ_CONTACTS` / `CALL_PHONE` | Contact resolution, `"Call Mom"`, direct dialing | Falls back to `ACTION_DIAL` pre-filled dialer or direct numeric dial |
| `SEND_SMS` / `READ_SMS` | Confirmed SMS sending & sanitized inbox summaries | Falls back to `ACTION_SENDTO` (`smsto:`) composer |
| `READ_CALENDAR` / `WRITE_CALENDAR` | Daily briefing events & calendar creation | Falls back to `Intent.ACTION_INSERT` calendar UI |
| `NotificationListenerService` | Local allowlisted notification summaries & `MediaSession` | Falls back to `AudioManager.dispatchMediaKeyEvent` |
| `ACCESS_NOTIFICATION_POLICY` | Focus Guardian DND toggle | Opens `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS` |
| `SYSTEM_ALERT_WINDOW` | Optional floating quick orb | Quick Settings tile, widget, and app shortcuts work without overlay |
| `MediaProjection` | Explicit per-session `"What's on my screen?"` capture | Requests capture consent per session; respects `FLAG_SECURE` windows |
| `RoleManager.ROLE_ASSISTANT` | Hardware/gesture assistant trigger | Home widget, Quick Settings tile, and persistent notification remain active |

## OEM & Screen-Off Wake-Word Notes
- Third-party apps cannot access privileged system always-on DSP hotword hardware (`AlwaysOnHotwordDetector`) on production Android devices.
- Background wake-word detection uses a standard Android `FOREGROUND_SERVICE_TYPE_MICROPHONE` service. Aggressive OEM task killers (MIUI/HyperOS, ColorOS/OxygenOS, Samsung One UI, FuntouchOS) may throttle background mic capture when battery optimization is active. Guidance is surfaced directly inside **Settings -> Diagnostics**.

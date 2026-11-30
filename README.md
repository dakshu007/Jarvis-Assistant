# J.A.R.V.I.S. AI — Personal Intelligence for Android

> **Your voice. Your world. Your command.**

J.A.R.V.I.S. (*Just A Rather Very Intelligent System*) is a native, voice-first Android personal AI assistant built with Kotlin, Jetpack Compose, Clean Architecture, Anthropic Claude Messages API, ElevenLabs Realtime Speech-to-Text & Streaming Text-to-Speech, and on-device Picovoice Porcupine wake-word detection.

---

## Key Capabilities

- **Anthropic Claude Intelligence (`:ai-engine`)**: Streaming SSE responses, structured tool calling (`tool_use`/`tool_result`), adaptive extended thinking, multimodal image analysis, daily token budget enforcement, and 4 reasoning modes (**Fast** / Haiku 5.5, **Smart** / Sonnet 5.5, **Deep Thinking** / Opus 5.5, and **Automatic** local+cloud routing).
- **ElevenLabs Voice Engine (`:voice-engine`)**: WebSocket streaming TTS (`eleven_flash_v2_5` PCM 24kHz), Realtime STT (`scribe_v3_live`), voice selection, AEC/NS/AGC audio capture, barge-in interruption, Bluetooth SCO/BLE routing, multilingual configuration (English, Tamil, Hindi, Telugu, Malayalam, Kannada, Hinglish, Tanglish), and seamless fallback to Android `TextToSpeech` + `SpeechRecognizer`.
- **Always-Ready Wake Word & System Integration (`:wake-word-engine`, `:assistant-service`)**: On-device Picovoice Porcupine (`JARVIS` built-in keyword + custom `.ppn` loader), `VoiceInteractionService` Default Assistant Role, Foreground Microphone Service with live controls, Quick Settings tile, Glance home screen widget, App Shortcuts, headset button receiver, and optional floating quick orb.
- **30+ Verified Android Device Tools (`:device-control`)**: Phone & Contacts (confirmed aliases like `Mom`, duplicate disambiguation, `CALL_PHONE`/`DIAL`), Messaging (confirmed SMS, WhatsApp/Telegram/Email deep links, Notification `RemoteInput` reply), Apps & Settings (Torch with verified callback, Volume readback, DND policy, official Android Settings Panels), Productivity (Alarms, Timers, Calendar, Notes/Tasks/Shopping/Reminders), Media (`MediaSession` + transport fallback), Navigation (Maps, rides), Knowledge Vault, and Vision (`MediaProjection` + ML Kit OCR/QR).
- **Automation Studio, Memory Center & Safety (`:automation-engine`, `:memory-engine`, `:core:security`)**: Teach Mode natural-language routine builder, Command Composer, WorkManager schedules, Focus Guardian, Meeting Mode (consent-gated), semantic personal memory, Personal Knowledge Vault, Android Keystore AES-256-GCM credential vault, BiometricPrompt gate, single-use action authorization tokens, prompt-injection defense, and full audit logging with Action Replay.

---

## Quick Start

### 1. Choose Your Build Flavor & Build Locally
- **`standard` (Recommended for phone sideloading):** Play Protect Enhanced Fraud Protection compatible; strips `READ_SMS`, `SEND_SMS`, `READ_CALL_LOG`, `NotificationListenerService`, and `AccessibilityService` while retaining full voice, AI, calling, apps, hardware, automation, and official intent fallbacks.
- **`full` (Power-User / ADB):** Includes direct SMS, Call Log, Notification Listener, and optional Accessibility UI automation (`adb install` recommended on Android 14+ devices with Enhanced Fraud Protection).

- **Requirements:** JDK 17, Android SDK Platform 37 (`platforms;android-37.0`), Build-Tools 37.0.0.
- Run tests and assemble both flavor APKs:
```bash
./gradlew testStandardDebugUnitTest :app:lintStandardDebug :app:assembleStandardDebug :app:assembleFullDebug
```
- Output APKs:
  - `app/build/outputs/apk/standard/debug/app-standard-debug.apk`
  - `app/build/outputs/apk/full/debug/app-full-debug.apk`

### 2. Configure API Keys (On-Device Only — Never Hardcoded)
Launch the app and open the **10-step Setup Wizard** (or **Settings -> AI & Voice**):
1. **Anthropic API Key** (`sk-ant-...`) — enables Claude reasoning, vision, and tool calling.
2. **ElevenLabs API Key** — enables ultra-low-latency streaming voice & Scribe STT (Android TTS/STT works automatically if omitted).
3. **Picovoice AccessKey** — enables on-device `"Jarvis"` wake word (or import a custom `"Hey Jarvis"` `.ppn` file).

See [docs/API_SETUP.md](docs/API_SETUP.md) for detailed setup instructions.

---

## Documentation Index

- [Architecture & Module Map](docs/ARCHITECTURE.md)
- [API Setup & Model Pricing](docs/API_SETUP.md)
- [Security, Keystore & Privacy Report](docs/SECURITY_AND_PRIVACY.md)
- [Permissions, OEM Behavior & Compatibility](docs/PERMISSIONS_AND_COMPATIBILITY.md)
- [Testing & Physical Device Verification Checklist](docs/TESTING_AND_DEVICE_CHECKLIST.md)
- [Troubleshooting Guide](docs/TROUBLESHOOTING.md)
- [Changelog](CHANGELOG.md)

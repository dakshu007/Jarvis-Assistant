# Changelog

All notable changes to J.A.R.V.I.S. Android Assistant are documented in this file.

## [1.0.1] - 2026-11-30
### Added / Changed
- Split `:app` into `standard` (sideload-compatible with Google Play Protect Enhanced Fraud Protection) and `full` (power-user flavor retaining `READ_SMS`, `SEND_SMS`, `READ_CALL_LOG`, `SYSTEM_ALERT_WINDOW`, `JarvisNotificationListenerService`, and `JarvisAccessibilityService`).
- Updated CI and Release workflows to test, lint, and publish both `JARVIS-Android-Standard-Debug.apk` and `JARVIS-Android-Full-PowerUser-Debug.apk`.

## [1.0.0] - 2026-11-30
### Added
- Multi-module Clean Architecture across 22 Gradle modules (`:app`, `:core:*`, `:*engine`, `:device-control`, `:assistant-service`, `:feature:*`).
- Premium Material 3 Jetpack Compose UI with OLED Deep Black, Midnight Navy, Daylight Clean, and Material You themes, Lucide icons, native Canvas reactive Orb, Live Waveform, TalkBack semantics, and Reduced Motion support.
- Anthropic Claude API SSE streaming client (`Fast`, `Smart`, `Deep Thinking`, `Automatic` tiers) with structured tool calling, adaptive thinking, vision image support, and token budget tracking.
- ElevenLabs WebSocket streaming TTS (`eleven_flash_v2_5`) and Realtime WebSocket STT (`scribe_v3_live` / `scribe_v2_realtime`), plus automatic Android `TextToSpeech` & `SpeechRecognizer` fallbacks and barge-in interruption.
- On-device Picovoice Porcupine wake-word integration (`JARVIS` built-in keyword + custom `.ppn` loader), `VoiceInteractionService` Default Assistant Role, Foreground Service, Quick Settings Tile, Glance Home Widget, App Shortcuts, Headset button receiver, and optional floating quick orb.
- Deterministic Risk Policy Engine (Levels 1–4), Keystore AES-256-GCM credential vault, BiometricPrompt verification, single-use replay-protected action tokens, Prompt Injection Guard, Secret Redactor, and full Audit Log + Action Replay.
- 30+ verified Android device tools covering Phone/Contacts (including Mom alias & duplicate disambiguation), Messaging, Apps, Settings/Hardware, Productivity, Media, Navigation, Files/Knowledge Vault, Vision/MediaProjection/ML Kit OCR, and optional bounded AccessibilityService.
- Automation Studio, Teach Mode, Command Composer, WorkManager scheduling, Focus Guardian, Meeting Mode, Memory Center, Personal Knowledge Vault, Modular Integrations, and 10-step Onboarding.
- GitHub Actions CI (`android-build.yml`) and tag-triggered direct-APK release workflow (`release.yml`).

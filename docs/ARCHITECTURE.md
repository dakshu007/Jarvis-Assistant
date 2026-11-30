# Architecture Overview

J.A.R.V.I.S. uses a 22-module Clean Architecture with unidirectional Kotlin `StateFlow` MVVM and strict separation between **AI planning** and **deterministic device execution**.

## Execution Pipeline

```text
Wake Word / Tap / Tile / Widget / Assist Gesture
  -> VoiceAudioEngine (ElevenLabs Realtime STT or Android SpeechRecognizer fallback)
  -> JarvisCoordinator
      -> 1. Saved Routine Trigger Match
      -> 2. LocalIntentRouter (Zero-cost Offline Core for simple/local commands)
      -> 3. ClaudeApiClient (Streaming SSE + Structured Tool Calling + Context/Memory)
  -> RiskPolicyEngine (Deterministic Risk Levels 1-4 outside the AI model)
      -> AuthorizationTokenManager (Single-use nonce) + BiometricAuthManager
  -> DeviceToolExecutor (Real Android APIs + outcome verification + AuditLog)
  -> VoiceAudioEngine (ElevenLabs WebSocket TTS or Android TTS fallback)
```

## Gradle Module Graph

| Layer | Modules | Responsibility |
|---|---|---|
| Core | `:core:model`, `:core:security`, `:core:database`, `:core:network`, `:core:permissions`, `:core:ui` | Shared contracts, Keystore AES-256-GCM vault, Room DB (13 tables), OkHttp SSE/WS + Weather/Search, Permission checks, Material 3 OLED UI + Canvas Orb |
| Engines | `:ai-engine`, `:voice-engine`, `:wake-word-engine`, `:memory-engine`, `:vision-engine`, `:notification-engine`, `:device-control`, `:automation-engine` | Anthropic Claude streaming, ElevenLabs STT/TTS, Porcupine wake word, semantic memory & Knowledge Vault, ML Kit OCR/QR & MediaProjection, NotificationListener/MediaSession, 30+ typed tools, WorkManager routines & Focus Guardian |
| Services | `:assistant-service` | `JarvisCoordinator`, `JarvisForegroundService`, `JarvisVoiceInteractionService`, bounded `JarvisAccessibilityService`, `JarvisFloatingBubbleService`, Headset & Boot receivers |
| Features | `:feature:home`, `:feature:conversation`, `:feature:routines`, `:feature:memory`, `:feature:integrations`, `:feature:settings` | Home & Voice Mode, Streaming Chat, Automation Studio / Teach Mode / Focus / Meeting Mode, Memory & Vault, Safety/Audit/Integrations, Onboarding & Settings |
| Host | `:app` | `JarvisApplication`, `MainActivity`, Navigation, Quick Settings Tile, Glance Widget, App Shortcuts |

# API Setup & Cost Configuration

All credentials are entered by the user inside the app and stored in Android Keystore-encrypted `DataStore` (`SecureVault`). **No API keys or signing secrets are embedded in the APK or committed to GitHub.**

## 1. Anthropic Claude API
- **Endpoint:** `https://api.anthropic.com/v1/messages` (`anthropic-version: 2026-10-21`)
- **Mode Tiers:**
  - **Fast:** `claude-haiku-5-5` (low latency, low cost)
  - **Smart:** `claude-sonnet-5-5` (balanced intelligence)
  - **Deep Thinking:** `claude-opus-5-5` (adaptive thinking + high effort)
  - **Automatic:** Routes simple commands locally via `LocalIntentRouter` and scales Claude models dynamically.
- **Health Check:** Tap **Test & Sync Models** in Settings to verify key validity via `GET /v1/models`.
- **Budget Control:** Configurable daily token cap (`dailyTokenBudget`) checked before each request.

## 2. ElevenLabs Voice API
- **Streaming TTS:** `wss://api.elevenlabs.io/v1/text-to-speech/{voice_id}/stream-input` (`eleven_flash_v2_5`, PCM 24kHz) with automatic REST fallback.
- **Realtime STT:** `wss://api.elevenlabs.io/v1/speech-to-text/realtime` (`scribe_v3_live` / `scribe_v2_realtime`, PCM 16kHz).
- **Offline/Unconfigured Fallback:** Automatically uses Android `TextToSpeech` and Android `SpeechRecognizer` (on-device where supported).

## 3. Picovoice Porcupine Wake Word
- **SDK:** `ai.picovoice:porcupine-android:4.0.2`
- Obtain a free or commercial AccessKey from the [Picovoice Console](https://console.picovoice.ai/).
- Supports built-in `JARVIS` keyword out of the box or a user-imported custom `"Hey Jarvis"` `.ppn` file.
- **Fallback:** Quick Settings tile, Glance home widget, floating quick orb, headset hook, and tap-to-talk require zero Picovoice key.

## 4. Weather & Search
- **Weather:** Open-Meteo (`api.open-meteo.com`) works with no API key.
- **Search:** DuckDuckGo Instant Answer API works with no API key (disabled automatically in Offline/Privacy Mode).

## 5. Signing Secrets for GitHub Release APK (Optional)
To build a signed release APK in GitHub Actions, configure repository secrets:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

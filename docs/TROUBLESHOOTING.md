# Troubleshooting Guide

## 1. Wake word doesn't fire when screen is off
- Check **Settings -> Diagnostics** to verify `Mic granted`, `Porcupine Key`, and `Battery unrestricted`.
- On Xiaomi/Samsung/OnePlus devices, disable battery restrictions / enable Autostart for `JARVIS AI`.
- Remember: third-party apps cannot bypass Android 14/15 background microphone rules or access system-only DSP hotword chips; use the **Quick Settings Tile** or **Home Widget** whenever standby is paused by the OS.

## 2. ElevenLabs returns 401 or audio doesn't play
- Verify your ElevenLabs API key in **Settings -> AI & Voice -> Test & Load Voices**.
- Ensure **Offline Core** and **Privacy Mode** are turned off.
- If ElevenLabs quota is exhausted or offline, JARVIS falls back automatically to Android `TextToSpeech` and `SpeechRecognizer`.

## 3. Claude returns 429 or budget limit message
- Check **Safety -> Usage & Safety** to inspect today's token count against `dailyTokenBudget`.
- Switch mode to **Fast** (`claude-haiku-5-5`) or **Automatic** to minimize token usage.

## 4. "Turn on Bluetooth/Wi-Fi" opens a settings panel instead of toggling silently
- Starting on Android 10+ (API 29+), Android restricts third-party apps from silently toggling Wi-Fi or Bluetooth directly. JARVIS opens the official Android Settings Panel and explains the required tap honestly.

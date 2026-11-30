# Testing & Physical Device Verification Checklist

## Automated Test Suite (CI & Local)
- `:core:security`: Deterministic `RiskPolicyEngine` (Risk 1–4), single-use replay-token protection, `SecretRedactor`, `PromptInjectionGuard`.
- `:ai-engine`: `LocalIntentRouter` acceptance commands (`Jarvis`, `Call Mom`, flashlight, 6 AM alarm, 10m timer, battery status, stop everything, explain last action, compound multi-step routing) & `ClaudeApiClient` missing-key failure behavior.
- `:memory-engine`: `SemanticTextScorer` ranking verification.
- `:device-control`: `ToolRegistry` completeness & risk-level contracts.
- `:app`: Smoke & feature matrix integrity tests + Android Lint (`:app:lintDebug`).

## Physical-Device Verification Checklist (Cannot Be Proven on CI/Emulator Alone)
- [ ] Install `JARVIS-Android-Debug.apk` on Android 10–16 physical hardware (`minSdk 29`).
- [ ] Complete 10-step Onboarding, test Anthropic key & ElevenLabs key live, and configure `"Mom"` alias.
- [ ] Verify `"Jarvis"` wake word -> `"Yes, sir. How can I assist you?"` -> `"Call Mom"` -> `"Calling Mom."` (verifying duplicate contact disambiguation & real telecom dialer launch).
- [ ] Verify screen-off wake word behavior over 15+ minutes on target OEM with battery optimization unrestricted.
- [ ] Verify Bluetooth SCO/BLE headset microphone capture and barge-in interruption while ElevenLabs TTS is speaking.
- [ ] Verify hardware flashlight torch toggle, physical volume keys/readback, DND toggle, and `MediaProjection` screen OCR on live apps (and verify `FLAG_SECURE` apps stay protected).
- [ ] Verify `BiometricPrompt` prompt appears before Risk Level 3 actions (`send_sms`, `reply_notification`, `ui_interact`).

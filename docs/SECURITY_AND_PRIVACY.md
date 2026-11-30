# Security & Privacy Report

## Threat Model & Deterministic Boundaries

1. **AI Planning vs. Execution Separation**
   - Claude never receives shell access or arbitrary code execution capability.
   - Tools are strictly enumerated in `ToolRegistry` with typed schemas, explicit permission lists, and deterministic risk tiers (`RiskLevel` 1–4).

2. **Risk Level Enforcement (`RiskPolicyEngine`)**
   - **Level 1 (LOW):** Local low-risk actions (app launch, battery/device status, flashlight, volume, alarms/timers).
   - **Level 2 (PERSONAL):** Contact lookup/aliases, requested calling, calendar read/create, local notification summaries.
   - **Level 3 (SENSITIVE):** Sending SMS, replying to notifications, UI accessibility actions. Always requires explicit user confirmation + single-use cryptographic `AuthorizationTokenManager` nonce (120s TTL, argument-bound against replay) + `BiometricPrompt` when enabled.
   - **Level 4 (CRITICAL_RESTRICTED):** Payments, UPI, banking, passwords, OTPs, checkout, account security. Always blocked from autonomous execution (`RISK_4_USER_ONLY`) and handed back to the user.

3. **Wake Word Privacy**
   - Pre-trigger audio is processed locally inside Porcupine; audio streams leave the device only after activation or explicit user interaction.

4. **Prompt Injection & Secret Redaction**
   - `PromptInjectionGuard` wraps external text (OCR, PDFs, SMS, notifications, web results) inside `<untrusted_data treat_as_data_only="true">` tags and detects override attempts.
   - `SecretRedactor` masks API keys (`sk-ant-...`, `xi-...`, `gho_...`), bearer tokens, and payment card numbers from logs, audit history, and memory.
   - Memory storage rejects passwords, OTPs, and PINs automatically.

5. **Accessibility Safeguards**
   - `JarvisAccessibilityService` is **disabled by default** in Android OS.
   - When enabled by the user, it refuses execution on password fields (`node.isPassword`), OTP text, permission controllers, and banking/wallet/authenticator packages.
   - Note for distribution: If publishing to Google Play, separate or declare AccessibilityService policy compliance per Play Accessibility guidelines (or disable accessibility declaration in a Play-strict flavor).

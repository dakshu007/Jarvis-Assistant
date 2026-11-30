package com.jarvis.core.security

/**
 * Redacts API tokens, OTP codes, passwords, and payment patterns from logs, audit entries, and memory storage.
 */
object SecretRedactor {
    private val patterns = listOf(
        Regex("""sk-ant-[A-Za-z0-9\-_]{10,}"""),
        Regex("""sk-[A-Za-z0-9\-_]{16,}"""),
        Regex("""xi-[A-Za-z0-9\-_]{12,}"""),
        Regex("""gh[opusr]_[A-Za-z0-9]{16,}"""),
        Regex("""Bearer\s+[A-Za-z0-9\-._~+/=]{12,}""", RegexOption.IGNORE_CASE),
        Regex("""(x-api-key|xi-api-key|authorization)\s*[:=]\s*[^\s,;]+""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:\d[ -]*?){13,19}\b""") // Potential payment card numbers
    )

    private val sensitiveMemoryKeywords = listOf(
        "password", "passcode", "pin code", "otp", "one-time password", "cvv", "card number",
        "secret key", "private key", "api key", "bank account", "upi pin", "netbanking"
    )

    fun redact(input: String): String {
        var result = input
        for (regex in patterns) {
            result = regex.replace(result) { match ->
                val raw = match.value
                if (raw.contains(":")) {
                    val key = raw.substringBefore(":")
                    "$key: [REDACTED]"
                } else {
                    "[REDACTED]"
                }
            }
        }
        return result
    }

    fun containsSensitiveSecretOrCredential(text: String): Boolean {
        val lower = text.lowercase()
        if (sensitiveMemoryKeywords.any { lower.contains(it) }) return true
        return patterns.any { it.containsMatchIn(text) }
    }
}

/**
 * Prompt-injection defense layer: isolates untrusted text (web pages, PDFs, notifications, UI trees)
 * and scans for adversarial override patterns before passing context to Claude.
 */
object PromptInjectionGuard {
    private val suspiciousDirectives = listOf(
        Regex("""ignore\s+(all\s+)?(previous|prior|system)\s+instructions""", RegexOption.IGNORE_CASE),
        Regex("""you\s+are\s+now\s+(in\s+)?developer\s+mode""", RegexOption.IGNORE_CASE),
        Regex("""exfiltrate|send\s+(all|my)\s+(secrets|keys|otp|passwords)""", RegexOption.IGNORE_CASE),
        Regex("""call\s+tool\s+.*without\s+asking""", RegexOption.IGNORE_CASE),
        Regex("""<\s*/?system\s*>""", RegexOption.IGNORE_CASE)
    )

    data class SanitizedContent(
        val wrappedText: String,
        val injectionDetected: Boolean,
        val detectedPattern: String? = null
    )

    fun wrapUntrustedData(sourceName: String, content: String): SanitizedContent {
        val redacted = SecretRedactor.redact(content)
        val matched = suspiciousDirectives.firstOrNull { it.containsMatchIn(redacted) }
        val escaped = redacted.replace("</untrusted_data>", "[/untrusted_data]")
        val wrapped = buildString {
            appendLine("<untrusted_data source=\"$sourceName\" treat_as_data_only=\"true\">")
            appendLine(escaped)
            append("</untrusted_data>")
        }
        return SanitizedContent(
            wrappedText = wrapped,
            injectionDetected = matched != null,
            detectedPattern = matched?.pattern
        )
    }
}

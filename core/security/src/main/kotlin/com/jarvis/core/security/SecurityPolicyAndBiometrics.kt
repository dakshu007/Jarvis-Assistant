package com.jarvis.core.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.jarvis.core.model.ConfirmationPolicy
import com.jarvis.core.model.RiskLevel
import com.jarvis.core.model.ToolContract
import com.jarvis.core.model.ToolExecutionRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.jsonPrimitive

/**
 * Single-use action-scoped authorization token manager preventing replay attacks.
 */
@Singleton
class AuthorizationTokenManager @Inject constructor() {
    private data class IssuedToken(
        val toolId: String,
        val argsDigest: Int,
        val expiresAtMs: Long
    )

    private val random = SecureRandom()
    private val tokens = ConcurrentHashMap<String, IssuedToken>()

    fun issueToken(toolId: String, argsJson: String, ttlMs: Long = 120_000L): String {
        pruneExpired()
        val bytes = ByteArray(24).also { random.nextBytes(it) }
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        tokens[token] = IssuedToken(
            toolId = toolId,
            argsDigest = argsJson.hashCode(),
            expiresAtMs = System.currentTimeMillis() + ttlMs
        )
        return token
    }

    fun consumeToken(token: String?, toolId: String, argsJson: String): Boolean {
        if (token.isNullOrBlank()) return false
        val record = tokens.remove(token) ?: return false
        if (System.currentTimeMillis() > record.expiresAtMs) return false
        return record.toolId == toolId && record.argsDigest == argsJson.hashCode()
    }

    private fun pruneExpired() {
        val now = System.currentTimeMillis()
        tokens.entries.removeIf { it.value.expiresAtMs < now }
    }
}

/**
 * Sliding-window rate limiter bounding tool execution loops and external actions.
 */
@Singleton
class ActionRateLimiter @Inject constructor() {
    private val timestamps = ConcurrentHashMap<String, MutableList<Long>>()

    @Synchronized
    fun allow(bucket: String, maxPerMinute: Int = 20, nowMs: Long = System.currentTimeMillis()): Boolean {
        val list = timestamps.getOrPut(bucket) { mutableListOf() }
        list.removeIf { nowMs - it > 60_000L }
        if (list.size >= maxPerMinute) return false
        list.add(nowMs)
        return true
    }
}

sealed interface PolicyDecision {
    data object Allow : PolicyDecision
    data class RequireConfirmation(
        val reason: String,
        val requireBiometric: Boolean,
        val riskLevel: RiskLevel
    ) : PolicyDecision

    data class Deny(val reason: String, val code: String) : PolicyDecision
}

/**
 * Deterministic policy engine outside the AI model (Section 3 & Section 17).
 * Enforces Risk Levels 1-4, replay-protected tokens, rate limits, and financial/auth boundaries.
 */
@Singleton
class RiskPolicyEngine @Inject constructor(
    private val tokenManager: AuthorizationTokenManager,
    private val rateLimiter: ActionRateLimiter
) {
    private val restrictedTerms = listOf(
        "upi", "bank", "transfer money", "pay ", "payment", "credit card", "debit card",
        "cvv", "otp", "password", "pin", "2fa", "netbanking", "checkout", "purchase", "buy now"
    )

    fun evaluate(
        contract: ToolContract,
        request: ToolExecutionRequest,
        biometricRequiredForSensitive: Boolean,
        biometricHardwareAvailable: Boolean,
        fromBackgroundOrUntrusted: Boolean = false
    ): PolicyDecision {
        if (!rateLimiter.allow("global", maxPerMinute = 35) || !rateLimiter.allow(contract.id, maxPerMinute = 12)) {
            return PolicyDecision.Deny("Rate limit exceeded for ${contract.id}. Try again shortly.", "RATE_LIMITED")
        }

        val serializedArgs = request.arguments.toString()
        val combinedText = "$serializedArgs ${request.sourcePrompt}".lowercase()

        // Guard against financial/authentication/OTP automation at all times
        if (contract.riskLevel == RiskLevel.CRITICAL_RESTRICTED ||
            contract.confirmationPolicy == ConfirmationPolicy.HANDOFF_TO_USER_ONLY ||
            restrictedTerms.any { combinedText.contains(it) && contract.id != "open_app" }
        ) {
            return PolicyDecision.Deny(
                reason = "Financial, payment, password, OTP, and account authentication steps must be completed directly by you for security.",
                code = "RISK_4_USER_ONLY"
            )
        }

        // Check for dangerous delete/external actions
        val hasValidToken = tokenManager.consumeToken(request.authorizationToken, contract.id, serializedArgs)

        if (contract.riskLevel == RiskLevel.SENSITIVE ||
            contract.confirmationPolicy == ConfirmationPolicy.EXPLICIT_USER_CONFIRMATION ||
            contract.confirmationPolicy == ConfirmationPolicy.BIOMETRIC_AND_EXPLICIT
        ) {
            if (!request.userConfirmed || !hasValidToken) {
                return PolicyDecision.RequireConfirmation(
                    reason = "${contract.description} is a sensitive action (${contract.riskLevel.label}) and requires your explicit confirmation.",
                    requireBiometric = (biometricRequiredForSensitive || contract.confirmationPolicy == ConfirmationPolicy.BIOMETRIC_AND_EXPLICIT) && biometricHardwareAvailable,
                    riskLevel = contract.riskLevel
                )
            }
            if ((biometricRequiredForSensitive || contract.confirmationPolicy == ConfirmationPolicy.BIOMETRIC_AND_EXPLICIT) &&
                biometricHardwareAvailable &&
                !request.biometricVerified
            ) {
                return PolicyDecision.RequireConfirmation(
                    reason = "Biometric or device credential verification is required before executing ${contract.id}.",
                    requireBiometric = true,
                    riskLevel = contract.riskLevel
                )
            }
        }

        if (contract.riskLevel == RiskLevel.PERSONAL && fromBackgroundOrUntrusted && (!request.userConfirmed || !hasValidToken)) {
            return PolicyDecision.RequireConfirmation(
                reason = "Personal action ${contract.id} triggered outside direct interaction requires confirmation.",
                requireBiometric = false,
                riskLevel = contract.riskLevel
            )
        }

        // Also disallow raw shell or unknown injection patterns inside arguments
        request.arguments.values.forEach { el ->
            val v = runCatching { el.jsonPrimitive.content }.getOrNull().orEmpty()
            if (v.contains(";") && (v.contains("rm -rf") || v.contains("su -c") || v.contains("sh -c"))) {
                return PolicyDecision.Deny("Blocked suspicious command payload.", "SUSPICIOUS_ARGUMENT")
            }
        }

        return PolicyDecision.Allow
    }
}

@Singleton
class BiometricAuthManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun canAuthenticate(): Boolean {
        val manager = BiometricManager.from(context)
        val result = manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    suspend fun authenticate(
        activity: FragmentActivity,
        title: String = "JARVIS Security Verification",
        subtitle: String = "Confirm authorization for sensitive action"
    ): Boolean = suspendCancellableCoroutine { cont ->
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (cont.isActive) cont.resume(false)
                }

                override fun onAuthenticationFailed() {
                    // User may retry until canceled or locked out
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    }
}

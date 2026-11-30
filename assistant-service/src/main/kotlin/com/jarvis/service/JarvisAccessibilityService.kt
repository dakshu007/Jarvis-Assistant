package com.jarvis.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.core.security.SecretRedactor
import com.jarvis.device.RuntimeServiceHooks

/**
 * Optional, explicitly enabled AccessibilityService for bounded user-authorized UI steps.
 * Strictly prohibits touching password inputs, OTP screens, permission controllers, or financial apps.
 */
class JarvisAccessibilityService : AccessibilityService() {

    private val protectedPackages = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.paypal.android.p2pmobile"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        RuntimeServiceHooks.accessibilityDispatcher = { action, targetText ->
            executeBoundedAction(action, targetText)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive only — never silently scrape or transmit window text
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        RuntimeServiceHooks.accessibilityDispatcher = null
        super.onDestroy()
    }

    private fun executeBoundedAction(action: String, targetText: String?): Pair<Boolean, String> {
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        if (protectedPackages.any { pkg.startsWith(it) } ||
            pkg.contains("bank", ignoreCase = true) ||
            pkg.contains("wallet", ignoreCase = true) ||
            pkg.contains("authenticator", ignoreCase = true)
        ) {
            return false to "Refused Accessibility action on protected security/financial screen ($pkg)."
        }

        if (root != null && containsPasswordOrOtp(root)) {
            return false to "Refused Accessibility action because a password or OTP field is visible."
        }

        return when (action.lowercase()) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK) to "Navigated back."
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME) to "Navigated to Home."
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS) to "Opened Recents."
            "lock_screen" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) to "Locked device screen."
                } else false to "Lock screen global action requires Android 9+."
            }
            "scroll_down" -> {
                val scrollable = findFirstScrollable(root)
                val ok = scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
                ok to if (ok) "Scrolled down." else "No scrollable area found."
            }
            "scroll_up" -> {
                val scrollable = findFirstScrollable(root)
                val ok = scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true
                ok to if (ok) "Scrolled up." else "No scrollable area found."
            }
            "click_text" -> {
                val q = targetText.orEmpty()
                if (q.isBlank() || root == null) return false to "Target label missing."
                val node = root.findAccessibilityNodeInfosByText(q).firstOrNull { !it.isPassword }
                    ?: return false to "Could not find visible button '$q'."
                val clickable = findClickableAncestor(node) ?: node
                val ok = clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                ok to if (ok) "Clicked '$q'." else "Failed to click '$q'."
            }
            "enter_text" -> {
                val q = targetText.orEmpty()
                if (root == null) return false to "No active window."
                val editable = findFocusedEditable(root) ?: return false to "No safe non-password input focused."
                if (editable.isPassword) return false to "Refused entering text into password field."
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, q) }
                val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                ok to if (ok) "Entered requested text." else "Failed to enter text."
            }
            "read_screen_nodes" -> {
                val texts = mutableListOf<String>()
                collectVisibleText(root, texts, limit = 25)
                true to texts.joinToString(" • ").ifBlank { "No accessible labels found." }
            }
            else -> false to "Unsupported accessibility action: $action"
        }
    }

    private fun containsPasswordOrOtp(node: AccessibilityNodeInfo): Boolean {
        if (node.isPassword) return true
        val txt = "${node.text?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()}"
        if (txt.isNotBlank() && SecretRedactor.containsSensitiveSecretOrCredential(txt)) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (containsPasswordOrOtp(child)) return true
        }
        return false
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        node ?: return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            findFirstScrollable(node.getChild(i))?.let { return it }
        }
        return null
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = node
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isClickable) return cur
            cur = cur.parent
            depth++
        }
        return null
    }

    private fun findFocusedEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        node ?: return null
        if (node.isEditable && !node.isPassword && (node.isFocused || node.isAccessibilityFocused)) return node
        for (i in 0 until node.childCount) {
            findFocusedEditable(node.getChild(i))?.let { return it }
        }
        return null
    }

    private fun collectVisibleText(node: AccessibilityNodeInfo?, out: MutableList<String>, limit: Int) {
        if (node == null || out.size >= limit || node.isPassword) return
        val label = node.text?.toString()?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        if (label != null && !SecretRedactor.containsSensitiveSecretOrCredential(label)) {
            out.add(SecretRedactor.redact(label.take(80)))
        }
        for (i in 0 until node.childCount) {
            collectVisibleText(node.getChild(i), out, limit)
        }
    }
}

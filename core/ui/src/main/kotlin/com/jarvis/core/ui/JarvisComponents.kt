package com.jarvis.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.core.model.ActionStatus
import com.jarvis.core.model.RiskLevel
import com.jarvis.core.model.ToolExecutionResult

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.semantics { heading() }) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.SemiBold
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = tint
            )
        }
    }
}

@Composable
fun ActionVerificationBadge(
    result: ToolExecutionResult,
    modifier: Modifier = Modifier
) {
    val (label, icon, tint) = when (result.status) {
        ActionStatus.COMPLETED -> Triple("Verified Completed", JarvisIcons.ShieldCheck, JarvisPalette.VerifiedEmerald)
        ActionStatus.INITIATED -> Triple("Initiated (Handed to OS)", JarvisIcons.Clock, JarvisPalette.SoftIce)
        ActionStatus.UNVERIFIED -> Triple("Unverified Outcome", JarvisIcons.Info, JarvisPalette.WarningAmber)
        ActionStatus.NEEDS_CONFIRMATION -> Triple("Confirmation Required", JarvisIcons.Lock, JarvisPalette.WarningAmber)
        ActionStatus.NEEDS_USER_ACTION -> Triple("Manual Step Required", JarvisIcons.Alert, JarvisPalette.WarningAmber)
        ActionStatus.CANCELLED -> Triple("Cancelled", JarvisIcons.Close, MaterialTheme.colorScheme.onSurfaceVariant)
        ActionStatus.FAILED -> Triple("Failed", JarvisIcons.ShieldAlert, JarvisPalette.DangerRed)
    }

    GlassCard(
        modifier = modifier,
        borderColor = tint.copy(alpha = 0.45f),
        containerColor = tint.copy(alpha = 0.08f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text(
                text = "${result.toolId} • $label",
                style = MaterialTheme.typography.labelLarge,
                color = tint,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = result.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (result.verificationNote.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = result.verificationNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

data class PendingConfirmationUi(
    val toolId: String,
    val title: String,
    val description: String,
    val riskLevel: RiskLevel,
    val requireBiometric: Boolean
)

@Composable
fun RiskConfirmationDialog(
    pending: PendingConfirmationUi,
    onConfirm: () -> Unit,
    onDeny: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDeny,
        icon = {
            Icon(
                imageVector = if (pending.requireBiometric) JarvisIcons.Lock else JarvisIcons.ShieldAlert,
                contentDescription = null,
                tint = JarvisPalette.WarningAmber
            )
        },
        title = {
            Text(text = pending.title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    label = pending.riskLevel.label,
                    icon = JarvisIcons.ShieldAlert,
                    tint = JarvisPalette.WarningAmber
                )
                Text(
                    text = pending.description,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (pending.requireBiometric) {
                    Text(
                        text = "Biometric or device credential verification will be requested.",
                        style = MaterialTheme.typography.labelLarge,
                        color = JarvisPalette.ElectricCyan
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = JarvisPalette.ElectricCyan, contentColor = Color(0xFF001F26))
            ) {
                Icon(JarvisIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (pending.requireBiometric) "Verify & Run" else "Authorize")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDeny,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}

package com.jarvis.feature.integrations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.core.model.ActionStatus
import com.jarvis.core.model.IntegrationProvider
import com.jarvis.core.ui.GlassCard
import com.jarvis.core.ui.JarvisIcons
import com.jarvis.core.ui.JarvisPalette
import com.jarvis.core.ui.SectionHeader
import com.jarvis.core.ui.StatusPill
import java.util.Locale

@Composable
fun IntegrationsAndSecurityScreen(
    viewModel: IntegrationsAndSecurityViewModel = hiltViewModel()
) {
    val integrations by viewModel.integrations.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val usageLogs by viewModel.usageLogs.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()

    var tabIndex by remember { mutableIntStateOf(0) }
    var editingProvider by remember { mutableStateOf<IntegrationProvider?>(null) }
    var secretInput by remember { mutableStateOf("") }
    var endpointInput by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabIndex) {
            listOf("Activity & Audit", "Integrations", "Usage & Safety").forEachIndexed { i, title ->
                Tab(selected = tabIndex == i, onClick = { tabIndex = i }, text = { Text(title) })
            }
        }

        feedback?.let { msg ->
            GlassCard(modifier = Modifier.padding(12.dp), borderColor = JarvisPalette.ElectricCyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.clearFeedback() }) { Text("OK") }
                }
            }
        }

        when (tabIndex) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionHeader("Action Audit & Replay", "${auditLogs.size} recorded operations")
                            OutlinedButton(onClick = { viewModel.clearAuditLogs() }) { Text("Clear") }
                        }
                    }

                    if (auditLogs.isEmpty()) {
                        item {
                            GlassCard {
                                Text("No tool executions recorded yet.", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    items(auditLogs, key = { it.id }) { log ->
                        val tint = when (log.status) {
                            ActionStatus.COMPLETED -> JarvisPalette.VerifiedEmerald
                            ActionStatus.FAILED -> JarvisPalette.DangerRed
                            else -> JarvisPalette.WarningAmber
                        }
                        GlassCard(borderColor = tint.copy(alpha = 0.4f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(log.actionTitle, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                StatusPill(log.status.name, JarvisIcons.Activity, tint)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(log.summary, style = MaterialTheme.typography.bodyMedium)
                            if (log.verificationNote.isNotBlank()) {
                                Text(log.verificationNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (log.replayArgumentsJson != null) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = { viewModel.replayAuditEntry(log) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(JarvisIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Action Replay")
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        SectionHeader("Modular Official Integrations", "Credentials stored in Android Keystore; tested before marking functional")
                    }
                    items(integrations, key = { it.provider.name }) { item ->
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.provider.displayName, style = MaterialTheme.typography.titleMedium)
                                    Text("${item.provider.category} • ${item.provider.authType}", style = MaterialTheme.typography.labelSmall, color = JarvisPalette.SoftIce)
                                    Text(item.provider.docsHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(item.lastMessage, style = MaterialTheme.typography.labelSmall, color = if (item.connected) JarvisPalette.VerifiedEmerald else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        editingProvider = item.provider
                                        secretInput = ""
                                        endpointInput = ""
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(if (item.connected) "Update Token" else "Connect")
                                }
                                if (item.connected) {
                                    OutlinedButton(
                                        onClick = { viewModel.testIntegration(item.provider) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Test") }
                                    OutlinedButton(
                                        onClick = { viewModel.disconnectIntegration(item.provider) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) { Text("Revoke") }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                val totalTokens = usageLogs.sumOf { it.inputTokens + it.outputTokens }
                val totalVoiceChars = usageLogs.sumOf { it.voiceChars }
                val totalCost = usageLogs.sumOf { it.estimatedCostUsd }
                var emName by remember(settings.emergencyContactName) { mutableStateOf(settings.emergencyContactName) }
                var emNumber by remember(settings.emergencyContactNumber) { mutableStateOf(settings.emergencyContactNumber) }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        GlassCard(borderColor = JarvisPalette.DangerRed.copy(alpha = 0.6f)) {
                            SectionHeader("Emergency Controls")
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = { viewModel.emergencyStopAll() },
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisPalette.DangerRed, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(JarvisIcons.Stop, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Emergency Stop All AI & Audio")
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Trusted Emergency Shortcut (Manual confirmation dialer; never auto-dials):", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(value = emName, onValueChange = { emName = it }, label = { Text("Trusted Contact Name") }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(value = emNumber, onValueChange = { emNumber = it }, label = { Text("Phone Number") }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { viewModel.saveEmergencyContact(emName, emNumber) }) { Text("Save Shortcut") }
                                Button(onClick = { viewModel.launchEmergencyDialer() }) { Text("Open Dialer") }
                            }
                        }
                    }

                    item {
                        GlassCard {
                            SectionHeader("API Usage & Estimated Cost", "Tracked locally across Anthropic & ElevenLabs")
                            Spacer(Modifier.height(6.dp))
                            Text("Tokens used: $totalTokens / ${settings.dailyTokenBudget} daily limit", style = MaterialTheme.typography.bodyMedium)
                            Text("Voice characters: $totalVoiceChars / ${settings.dailyVoiceCharBudget} daily limit", style = MaterialTheme.typography.bodyMedium)
                            Text("Estimated total cost: $${String.format(Locale.US, "%.4f", totalCost)}", style = MaterialTheme.typography.titleMedium, color = JarvisPalette.ElectricCyan)
                        }
                    }

                    item {
                        GlassCard {
                            SectionHeader("Cloud Data Disclosures")
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "• Pre-trigger wake-word audio stays 100% on-device inside Porcupine.\n" +
                                    "• When enabled and online, spoken audio & text are sent to ElevenLabs / Anthropic only for your active request.\n" +
                                    "• Notifications and Knowledge Vault documents stay in local encrypted/Room storage unless explicitly referenced.\n" +
                                    "• Passwords, OTPs, and payment credentials are redacted and blocked.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    items(alerts, key = { it.id }) { alert ->
                        GlassCard {
                            Text("[${alert.severity}] ${alert.title}", style = MaterialTheme.typography.titleMedium)
                            Text(alert.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    editingProvider?.let { p ->
        AlertDialog(
            onDismissRequest = { editingProvider = null },
            title = { Text("Configure ${p.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.docsHint, style = MaterialTheme.typography.bodyMedium)
                    if (p == IntegrationProvider.HOME_ASSISTANT || p == IntegrationProvider.CUSTOM_WEBHOOK) {
                        OutlinedTextField(
                            value = endpointInput,
                            onValueChange = { endpointInput = it },
                            label = { Text("Base / Endpoint URL (HTTPS)") }
                        )
                    }
                    OutlinedTextField(
                        value = secretInput,
                        onValueChange = { secretInput = it },
                        label = { Text("${p.authType} Secret / Token") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.saveIntegrationCredential(p, secretInput, endpointInput)
                    editingProvider = null
                }) { Text("Save in Keystore") }
            },
            dismissButton = {
                TextButton(onClick = { editingProvider = null }) { Text("Cancel") }
            }
        )
    }
}

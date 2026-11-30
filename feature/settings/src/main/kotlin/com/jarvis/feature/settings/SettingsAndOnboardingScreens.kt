package com.jarvis.feature.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.core.model.AiMode
import com.jarvis.core.model.FeatureStatus
import com.jarvis.core.model.FormalityLevel
import com.jarvis.core.model.JarvisFeatureMatrix
import com.jarvis.core.model.JarvisThemeMode
import com.jarvis.core.model.ResponseLength
import com.jarvis.core.model.SpeechLanguage
import com.jarvis.core.model.VoiceEngineStage
import com.jarvis.core.model.WakeWordKeywordMode
import com.jarvis.core.security.VaultKeys
import com.jarvis.core.ui.GlassCard
import com.jarvis.core.ui.JarvisIcons
import com.jarvis.core.ui.JarvisOrb
import com.jarvis.core.ui.JarvisPalette
import com.jarvis.core.ui.SectionHeader
import com.jarvis.core.ui.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val banner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val voices by viewModel.elevenVoices.collectAsStateWithLifecycle()

    var step by remember { mutableIntStateOf(0) }
    val totalSteps = 10

    var anthropicKey by remember { mutableStateOf("") }
    var elevenKey by remember { mutableStateOf("") }
    var picovoiceKey by remember { mutableStateOf("") }
    var momName by remember { mutableStateOf("Mom") }
    var momPhone by remember { mutableStateOf("") }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.refreshPermissionsAndDiagnostics() }

    val ppnPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importCustomWakeWordPpn(it) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill("Setup ${step + 1} / $totalSteps", JarvisIcons.Sparkles, JarvisPalette.ElectricCyan)
            TextButton(onClick = { viewModel.completeOnboarding(); onFinished() }) {
                Text("Skip for now")
            }
        }

        banner?.let { msg ->
            GlassCard(borderColor = JarvisPalette.ElectricCyan) {
                Text(msg, style = MaterialTheme.typography.bodyMedium)
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                when (step) {
                    0 -> GlassCard {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            JarvisOrb(VoiceEngineStage.IDLE, 0.2f, size = 140.dp)
                            Spacer(Modifier.height(12.dp))
                            Text("JARVIS AI — Your Personal Intelligence", style = MaterialTheme.typography.headlineMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Your voice. Your world. Your command.\nVoice-first intelligence with deterministic Android security, offline core controls, and real action verification.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    1 -> GlassCard {
                        SectionHeader("Voice & Personality", "Customize voice tone, address, and language")
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = settings.personality.formOfAddress,
                            onValueChange = { v -> viewModel.updateSettings { it.copy(personality = it.personality.copy(formOfAddress = v)) } },
                            label = { Text("Form of Address (e.g. sir, Boss, Alex)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FormalityLevel.entries.forEach { f ->
                                FilterChip(selected = settings.personality.formality == f, onClick = { viewModel.setFormality(f) }, label = { Text(f.label) })
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SpeechLanguage.entries.forEach { lang ->
                                FilterChip(selected = settings.personality.primaryLanguage == lang, onClick = { viewModel.setLanguage(lang) }, label = { Text(lang.displayName) })
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Voice Selection:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            voices.take(5).forEach { v ->
                                FilterChip(selected = settings.elevenLabsVoiceId == v.voiceId, onClick = { viewModel.setVoice(v) }, label = { Text(v.name) })
                            }
                        }
                    }

                    2 -> GlassCard {
                        SectionHeader("Anthropic Claude & ElevenLabs", "Stored hardware-backed in Android Keystore")
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = anthropicKey,
                            onValueChange = { anthropicKey = it },
                            label = { Text("Anthropic API Key (sk-ant-...)") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.saveApiKey(VaultKeys.ANTHROPIC_API_KEY, anthropicKey) }) { Text("Save Key") }
                            Button(onClick = { viewModel.testAnthropicConnection(anthropicKey.ifBlank { null }) }) { Text("Test Claude") }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = elevenKey,
                            onValueChange = { elevenKey = it },
                            label = { Text("ElevenLabs API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.saveApiKey(VaultKeys.ELEVENLABS_API_KEY, elevenKey) }) { Text("Save Key") }
                            Button(onClick = { viewModel.testElevenLabsConnection(elevenKey.ifBlank { null }) }) { Text("Test Voice") }
                        }
                    }

                    3 -> GlassCard {
                        SectionHeader("Core Voice & Notification Permissions")
                        Spacer(Modifier.height(8.dp))
                        Text("Grant Microphone & Notification permissions so JARVIS can listen and show active standby indicators.")
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val perms = buildList {
                                    add(Manifest.permission.RECORD_AUDIO)
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
                                }.toTypedArray()
                                runtimePermLauncher.launch(perms)
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Grant Mic & Notifications")
                        }
                    }

                    4 -> GlassCard {
                        SectionHeader("On-Device Wake Word (Porcupine)", "Pre-trigger audio stays 100% on-device")
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = picovoiceKey,
                            onValueChange = { picovoiceKey = it },
                            label = { Text("Picovoice AccessKey (for built-in JARVIS)") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.saveApiKey(VaultKeys.PICOVOICE_ACCESS_KEY, picovoiceKey) }) { Text("Save AccessKey") }
                            OutlinedButton(onClick = { ppnPicker.launch(arrayOf("*/*")) }) { Text("Import Hey Jarvis .ppn") }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Sensitivity: ${"%.2f".format(settings.wakeWordSensitivity)}")
                        Slider(
                            value = settings.wakeWordSensitivity,
                            onValueChange = { s -> viewModel.updateSettings { it.copy(wakeWordSensitivity = s) } },
                            valueRange = 0.2f..0.95f
                        )
                    }

                    5 -> GlassCard {
                        SectionHeader("Default Digital Assistant Role")
                        Spacer(Modifier.height(8.dp))
                        Text("Set JARVIS as your Android Digital Assistant for hardware power/assistant gesture activation.")
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { viewModel.openPermissionSettings("role_assistant") },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Request Assistant Role")
                        }
                    }

                    6 -> GlassCard {
                        SectionHeader("Contacts, Calling & 'Mom' Alias", "Required for 'Call Mom' acceptance flow")
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                runtimePermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_CONTACTS,
                                        Manifest.permission.CALL_PHONE,
                                        Manifest.permission.READ_CALENDAR,
                                        Manifest.permission.WRITE_CALENDAR
                                    )
                                )
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Grant Contacts, Calling & Calendar")
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(value = momName, onValueChange = { momName = it }, label = { Text("Contact Display Name") }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = momPhone, onValueChange = { momPhone = it }, label = { Text("Mom's Phone Number") }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = { viewModel.saveMomAlias(momName, momPhone) }) {
                            Text("Save Confirmed 'Mom' Alias")
                        }
                    }

                    7 -> GlassCard {
                        SectionHeader("Notifications, Optional Accessibility & Battery")
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.openPermissionSettings("notification_listener") }) { Text("Enable Notification Access") }
                            OutlinedButton(onClick = { viewModel.openPermissionSettings("dnd_policy") }) { Text("Enable DND Policy Access") }
                            OutlinedButton(onClick = { viewModel.openPermissionSettings("battery_unrestricted") }) { Text("Disable Battery Optimization") }
                            OutlinedButton(onClick = { viewModel.openPermissionSettings("accessibility_service") }) { Text("Optional: Accessibility UI Service") }
                        }
                    }

                    8 -> GlassCard {
                        SectionHeader("Privacy & Security Controls")
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Biometric Verification for Sensitive Actions", modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.biometricForSensitiveActions,
                                onCheckedChange = { b -> viewModel.updateSettings { it.copy(biometricForSensitiveActions = b) } }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Personal Memory Enabled", modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.memoryEnabled,
                                onCheckedChange = { m -> viewModel.updateSettings { it.copy(memoryEnabled = m) } }
                            )
                        }
                    }

                    9 -> GlassCard {
                        SectionHeader("First Command Verification", "Test local execution right now")
                        Spacer(Modifier.height(8.dp))
                        Text("Tap below to run 'What's my battery percentage?' through the real DeviceToolExecutor.")
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { viewModel.runFirstCommandTest("What's my battery percentage?") },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Run First Command Test")
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(
                onClick = { if (step > 0) step-- },
                enabled = step > 0,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(JarvisIcons.Back, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Back")
            }

            if (step < totalSteps - 1) {
                Button(
                    onClick = { step++ },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Next")
                    Spacer(Modifier.width(4.dp))
                    Icon(JarvisIcons.Next, contentDescription = null)
                }
            } else {
                Button(
                    onClick = { viewModel.completeOnboarding(); onFinished() },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(JarvisIcons.Check, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Launch JARVIS")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onReopenOnboarding: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val anthropicOk by viewModel.anthropicConfigured.collectAsStateWithLifecycle()
    val elevenOk by viewModel.elevenLabsConfigured.collectAsStateWithLifecycle()
    val picovoiceOk by viewModel.picovoiceConfigured.collectAsStateWithLifecycle()
    val models by viewModel.claudeModels.collectAsStateWithLifecycle()
    val voices by viewModel.elevenVoices.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val banner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val backupJson by viewModel.backupJson.collectAsStateWithLifecycle()

    var tabIndex by remember { mutableIntStateOf(0) }
    var anthropicInput by remember { mutableStateOf("") }
    var elevenInput by remember { mutableStateOf("") }
    var picovoiceInput by remember { mutableStateOf("") }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var restoreText by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.refreshPermissionsAndDiagnostics()
    }
    val ppnPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importCustomWakeWordPpn(it) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabIndex) {
            listOf("AI & Voice", "Appearance", "Permissions", "Diagnostics").forEachIndexed { i, title ->
                Tab(selected = tabIndex == i, onClick = { tabIndex = i }, text = { Text(title) })
            }
        }

        banner?.let { msg ->
            GlassCard(modifier = Modifier.padding(12.dp), borderColor = JarvisPalette.ElectricCyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.clearBanner() }) { Text("OK") }
                }
            }
        }

        when (tabIndex) {
            0 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    GlassCard {
                        SectionHeader("Anthropic Claude Configuration", if (anthropicOk) "Key stored in Android Keystore" else "Not configured")
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = anthropicInput,
                            onValueChange = { anthropicInput = it },
                            label = { Text("Anthropic API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.saveApiKey(VaultKeys.ANTHROPIC_API_KEY, anthropicInput); anthropicInput = "" }) { Text("Save") }
                            Button(onClick = { viewModel.testAnthropicConnection() }) { Text("Test & Sync Models") }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Reasoning Mode:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AiMode.entries.forEach { m ->
                                FilterChip(selected = settings.aiMode == m, onClick = { viewModel.setAiMode(m) }, label = { Text(m.label) })
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Active Model: ${settings.claudeModelId}", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            models.take(6).forEach { m ->
                                FilterChip(selected = settings.claudeModelId == m.id, onClick = { viewModel.setClaudeModel(m.id) }, label = { Text(m.displayName) })
                            }
                        }
                    }
                }

                item {
                    GlassCard {
                        SectionHeader("ElevenLabs Voice Engine", if (elevenOk) "Key stored in Android Keystore" else "Using Android TTS/STT fallback")
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = elevenInput,
                            onValueChange = { elevenInput = it },
                            label = { Text("ElevenLabs API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.saveApiKey(VaultKeys.ELEVENLABS_API_KEY, elevenInput); elevenInput = "" }) { Text("Save") }
                            Button(onClick = { viewModel.testElevenLabsConnection() }) { Text("Test & Load Voices") }
                        }
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            voices.take(8).forEach { v ->
                                FilterChip(selected = settings.elevenLabsVoiceId == v.voiceId, onClick = { viewModel.setVoice(v) }, label = { Text(v.name) })
                            }
                        }
                        Text("Speech Speed: ${"%.2f".format(settings.voiceSpeed)}x")
                        Slider(
                            value = settings.voiceSpeed,
                            onValueChange = { s -> viewModel.updateSettings { it.copy(voiceSpeed = s) } },
                            valueRange = 0.7f..1.3f
                        )
                    }
                }

                item {
                    GlassCard {
                        SectionHeader("Wake Word & Budgets", if (picovoiceOk) "Porcupine AccessKey saved" else "AccessKey missing")
                        OutlinedTextField(
                            value = picovoiceInput,
                            onValueChange = { picovoiceInput = it },
                            label = { Text("Picovoice AccessKey") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.saveApiKey(VaultKeys.PICOVOICE_ACCESS_KEY, picovoiceInput); picovoiceInput = "" }) { Text("Save") }
                            OutlinedButton(onClick = { ppnPicker.launch(arrayOf("*/*")) }) { Text("Load .ppn") }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WakeWordKeywordMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.wakeWordMode == mode,
                                    onClick = { viewModel.updateSettings { it.copy(wakeWordMode = mode) } },
                                    label = { Text(mode.displayName) }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enable Always-Ready Standby")
                            Switch(checked = settings.wakeWordEnabled, onCheckedChange = { viewModel.startOrStopWakeWord(it) })
                        }
                    }
                }
            }

            1 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    GlassCard {
                        SectionHeader("Theme & Accessibility")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            JarvisThemeMode.entries.forEach { t ->
                                FilterChip(selected = settings.themeMode == t, onClick = { viewModel.setTheme(t) }, label = { Text(t.label) })
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Reduced Motion")
                            Switch(checked = settings.reducedMotion, onCheckedChange = { r -> viewModel.updateSettings { it.copy(reducedMotion = r) } })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Offline Core Mode (Local Only)")
                            Switch(checked = settings.offlineMode, onCheckedChange = { o -> viewModel.updateSettings { it.copy(offlineMode = o) } })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Privacy Mode (No Cloud AI / Voice / Memory)")
                            Switch(checked = settings.privacyMode, onCheckedChange = { p -> viewModel.updateSettings { it.copy(privacyMode = p) } })
                        }
                    }
                }

                item {
                    GlassCard {
                        SectionHeader("Personality & Languages")
                        OutlinedTextField(
                            value = settings.personality.customInstructions,
                            onValueChange = { c -> viewModel.updateSettings { it.copy(personality = it.personality.copy(customInstructions = c)) } },
                            label = { Text("Custom Instructions") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ResponseLength.entries.forEach { r ->
                                FilterChip(selected = settings.personality.responseLength == r, onClick = { viewModel.setResponseLength(r) }, label = { Text(r.label) })
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SpeechLanguage.entries.forEach { l ->
                                FilterChip(selected = settings.personality.primaryLanguage == l, onClick = { viewModel.setLanguage(l) }, label = { Text(l.displayName) })
                            }
                        }
                    }
                }

                item {
                    GlassCard {
                        SectionHeader("Backup, Restore & Onboarding")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.exportBackup() }) { Text("Export Settings") }
                            OutlinedButton(onClick = { showRestoreDialog = true }) { Text("Restore Settings") }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onReopenOnboarding) { Text("Re-run Setup Wizard") }
                    }
                }
            }

            2 -> LazyColumn(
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
                        SectionHeader("Permissions & System Roles")
                        Button(onClick = {
                            val reqs = buildList {
                                add(Manifest.permission.RECORD_AUDIO)
                                add(Manifest.permission.READ_CONTACTS)
                                add(Manifest.permission.CALL_PHONE)
                                add(Manifest.permission.SEND_SMS)
                                add(Manifest.permission.READ_CALENDAR)
                                add(Manifest.permission.WRITE_CALENDAR)
                                add(Manifest.permission.CAMERA)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
                            }.toTypedArray()
                            permLauncher.launch(reqs)
                        }) { Text("Request Runtime") }
                    }
                }

                items(permissions.size) { idx ->
                    val p = permissions[idx]
                    GlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.title, style = MaterialTheme.typography.titleMedium)
                                Text(p.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (!p.granted) {
                                    Text(p.fallbackNote, style = MaterialTheme.typography.labelSmall, color = JarvisPalette.WarningAmber)
                                }
                            }
                            StatusPill(
                                label = if (p.granted) "Granted" else "Missing",
                                icon = if (p.granted) JarvisIcons.Check else JarvisIcons.Alert,
                                tint = if (p.granted) JarvisPalette.VerifiedEmerald else JarvisPalette.WarningAmber
                            )
                        }
                        if (!p.granted) {
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(onClick = { viewModel.openPermissionSettings(p.key) }) {
                                Text("Open System Settings")
                            }
                        }
                    }
                }
            }

            3 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    diagnostics?.let { d ->
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SectionHeader("Device & Wake-Word Diagnostics", "${d.manufacturer} ${d.model} (Android API ${d.androidVersion})")
                                OutlinedButton(onClick = { viewModel.refreshPermissionsAndDiagnostics() }) { Text("Re-check") }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text("• Mic granted: ${d.hasMicPermission}\n• Battery unrestricted: ${d.batteryOptimizationIgnored}\n• Power Saver ON: ${d.isPowerSaveMode}\n• Default Assistant Role: ${d.isDefaultAssistant}\n• Porcupine Key: ${d.porcupineKeyConfigured}\n• Custom .ppn: ${d.customPpnConfigured}", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(d.screenOffRiskNote, style = MaterialTheme.typography.bodyMedium, color = JarvisPalette.WarningAmber)
                            Spacer(Modifier.height(4.dp))
                            Text(d.oemGuidance, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                item {
                    SectionHeader("Honest Feature Status Matrix", "Verifiable status per capability")
                }

                items(JarvisFeatureMatrix.entries.size) { idx ->
                    val item = JarvisFeatureMatrix.entries[idx]
                    val tint = when (item.status) {
                        FeatureStatus.IMPLEMENTED_AND_VERIFIED -> JarvisPalette.VerifiedEmerald
                        FeatureStatus.IMPLEMENTED_NEEDS_DEVICE_TEST -> JarvisPalette.SoftIce
                        FeatureStatus.REQUIRES_USER_CONFIG -> JarvisPalette.ElectricCyan
                        FeatureStatus.ANDROID_RESTRICTED -> JarvisPalette.WarningAmber
                        FeatureStatus.NOT_IMPLEMENTED -> JarvisPalette.DangerRed
                    }
                    GlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${item.area}: ${item.capability}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(4.dp))
                        StatusPill(item.status.badge, JarvisIcons.Info, tint)
                        Spacer(Modifier.height(4.dp))
                        Text(item.notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    backupJson?.let { raw ->
        AlertDialog(
            onDismissRequest = { viewModel.clearBackup() },
            title = { Text("Exported Settings JSON (Keys Excluded)") },
            text = { Text(raw.take(1500)) },
            confirmButton = {
                TextButton(onClick = { clipboard.setText(AnnotatedString(raw)); viewModel.clearBackup() }) {
                    Text("Copy & Close")
                }
            }
        )
    }

    if (showRestoreDialog) {
        AlertDialog(
            onDismissRequest = { showRestoreDialog = false },
            title = { Text("Restore Settings JSON") },
            text = { OutlinedTextField(value = restoreText, onValueChange = { restoreText = it }, minLines = 4) },
            confirmButton = {
                TextButton(onClick = { viewModel.importBackup(restoreText); showRestoreDialog = false; restoreText = "" }) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreDialog = false }) { Text("Cancel") }
            }
        )
    }
}

package com.jarvis.feature.routines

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.core.model.RoutineActionStep
import com.jarvis.core.model.RoutineTriggerType
import com.jarvis.core.ui.GlassCard
import com.jarvis.core.ui.JarvisIcons
import com.jarvis.core.ui.JarvisPalette
import com.jarvis.core.ui.SectionHeader
import com.jarvis.core.ui.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutinesScreen(
    viewModel: RoutinesViewModel = hiltViewModel()
) {
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val runs by viewModel.runs.collectAsStateWithLifecycle()
    val focus by viewModel.focusState.collectAsStateWithLifecycle()
    val meetings by viewModel.meetings.collectAsStateWithLifecycle()
    val toast by viewModel.statusToast.collectAsStateWithLifecycle()
    val teachPreview by viewModel.teachPreview.collectAsStateWithLifecycle()
    val meetingTranscript by viewModel.meetingTranscript.collectAsStateWithLifecycle()
    val isRecordingMeeting by viewModel.isRecordingMeeting.collectAsStateWithLifecycle()
    val exportedJson by viewModel.exportedJson.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            listOf("Routines", "Teach & Build", "Focus", "Meetings").forEachIndexed { i, title ->
                Tab(
                    selected = selectedTab == i,
                    onClick = { selectedTab = i },
                    text = { Text(title) }
                )
            }
        }

        toast?.let { msg ->
            GlassCard(
                modifier = Modifier.padding(12.dp),
                borderColor = JarvisPalette.ElectricCyan
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.clearToast() }) { Text("OK") }
                }
            }
        }

        when (selectedTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionHeader("Automation Studio", "${routines.size} configured workflows")
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { viewModel.exportRoutines() }) {
                                    Icon(JarvisIcons.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Export")
                                }
                                OutlinedButton(onClick = { showImportDialog = true }) {
                                    Icon(JarvisIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Import")
                                }
                            }
                        }
                    }

                    items(routines, key = { it.id }) { r ->
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(r.name, style = MaterialTheme.typography.titleMedium)
                                    Text(r.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(4.dp))
                                    StatusPill(r.triggerType.label, JarvisIcons.Routines, JarvisPalette.SoftIce)
                                }
                                Switch(checked = r.enabled, onCheckedChange = { viewModel.toggleRoutine(r.id, it) })
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.runRoutineNow(r.id) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(JarvisIcons.Play, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Test / Run")
                                }
                                IconButton(
                                    onClick = { viewModel.deleteRoutine(r.id) },
                                    modifier = Modifier.defaultMinSize(48.dp, 48.dp)
                                ) {
                                    Icon(JarvisIcons.Trash, contentDescription = "Delete routine")
                                }
                            }
                        }
                    }

                    if (runs.isNotEmpty()) {
                        item { SectionHeader("Execution History", "Recent routine runs") }
                        items(runs.take(15), key = { it.id }) { run ->
                            GlassCard {
                                Text("${run.routineName} • ${run.status.name}", style = MaterialTheme.typography.titleMedium)
                                Text(run.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            1 -> {
                var teachName by remember { mutableStateOf("Study Focus") }
                var teachInstruction by remember { mutableStateOf("DND + open Notion app + 50-minute timer") }
                var composerName by remember { mutableStateOf("") }
                var composerPhrase by remember { mutableStateOf("") }
                var triggerType by remember { mutableStateOf(RoutineTriggerType.MANUAL_OR_VOICE) }
                var requireWifi by remember { mutableStateOf(false) }
                val chosenSteps = remember { mutableStateListOf<RoutineActionStep>() }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        GlassCard {
                            SectionHeader("Teach Mode", "Turn natural language into validated routines")
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = teachName,
                                onValueChange = { teachName = it },
                                label = { Text("Routine Name") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = teachInstruction,
                                onValueChange = { teachInstruction = it },
                                label = { Text("Natural-language instruction") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = { viewModel.previewTeachMode(teachName, teachInstruction) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Compile Routine Preview")
                            }
                            teachPreview?.let { preview ->
                                Spacer(Modifier.height(10.dp))
                                Text("Compiled Steps (${preview.steps.size}):", style = MaterialTheme.typography.labelLarge, color = JarvisPalette.ElectricCyan)
                                preview.steps.forEach { s ->
                                    Text("• ${s.humanLabel} [${s.toolId}]", style = MaterialTheme.typography.bodyMedium)
                                }
                                Spacer(Modifier.height(8.dp))
                                Button(onClick = { viewModel.saveTeachPreview() }) { Text("Save Routine") }
                            }
                        }
                    }

                    item {
                        GlassCard {
                            SectionHeader("Command Composer", "Build step-by-step deterministic workflows")
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = composerName,
                                onValueChange = { composerName = it },
                                label = { Text("Workflow Name") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = composerPhrase,
                                onValueChange = { composerPhrase = it },
                                label = { Text("Voice Trigger Phrase (optional)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("Trigger:", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                RoutineTriggerType.entries.forEach { tt ->
                                    FilterChip(
                                        selected = triggerType == tt,
                                        onClick = { triggerType = tt },
                                        label = { Text(tt.label) }
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = requireWifi, onCheckedChange = { requireWifi = it })
                                Text("Only run when Wi-Fi is connected")
                            }
                            Text("Add Steps:", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                RoutinesViewModel.stepPresets.forEach { preset ->
                                    AssistChip(
                                        onClick = {
                                            chosenSteps.add(preset.copy(order = chosenSteps.size))
                                        },
                                        label = { Text("+ ${preset.humanLabel}") }
                                    )
                                }
                            }
                            if (chosenSteps.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                chosenSteps.forEachIndexed { idx, s ->
                                    Text("${idx + 1}. ${s.humanLabel}", style = MaterialTheme.typography.bodyMedium)
                                }
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    onClick = {
                                        viewModel.createComposerRoutine(
                                            composerName.ifBlank { "Custom Workflow" },
                                            composerPhrase,
                                            triggerType,
                                            if (triggerType == RoutineTriggerType.SCHEDULED_DAILY) 8 else null,
                                            if (triggerType == RoutineTriggerType.SCHEDULED_DAILY) 0 else null,
                                            null,
                                            requireWifi,
                                            chosenSteps.toList()
                                        )
                                        chosenSteps.clear()
                                        composerName = ""
                                        composerPhrase = ""
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Save Workflow")
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                var focusLabel by remember { mutableStateOf("Deep Work") }
                var enableDnd by remember { mutableStateOf(true) }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        GlassCard {
                            SectionHeader("Focus Guardian", "Distraction-controlled focus sessions")
                            Spacer(Modifier.height(10.dp))
                            if (focus.active) {
                                val mins = focus.remainingSeconds / 60
                                val secs = focus.remainingSeconds % 60
                                StatusPill(
                                    label = "Active: ${focus.label} • %02d:%02d".format(mins, secs),
                                    icon = JarvisIcons.Clock,
                                    tint = JarvisPalette.ElectricCyan
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = { viewModel.stopFocus() },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("End Focus Session")
                                }
                            } else {
                                OutlinedTextField(
                                    value = focusLabel,
                                    onValueChange = { focusLabel = it },
                                    label = { Text("Focus Objective") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = enableDnd, onCheckedChange = { enableDnd = it })
                                    Text("Enable Do Not Disturb (requires DND policy access)")
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(15, 25, 50, 90).forEach { m ->
                                        Button(
                                            onClick = { viewModel.startFocus(m, focusLabel, enableDnd) },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text("${m}m Focus")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            3 -> {
                var meetingTitle by remember { mutableStateOf("Team Sync") }
                var consentChecked by remember { mutableStateOf(false) }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        GlassCard(borderColor = if (isRecordingMeeting) JarvisPalette.DangerRed else MaterialTheme.colorScheme.outline) {
                            SectionHeader("Meeting Mode", "Consent-based transcription, summaries & action items")
                            Spacer(Modifier.height(8.dp))
                            if (isRecordingMeeting) {
                                StatusPill("LIVE RECORDING / TRANSCRIBING", JarvisIcons.Mic, JarvisPalette.DangerRed)
                                Spacer(Modifier.height(6.dp))
                            }
                            OutlinedTextField(
                                value = meetingTitle,
                                onValueChange = { meetingTitle = it },
                                label = { Text("Meeting Title") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = consentChecked, onCheckedChange = { consentChecked = it })
                                Text(
                                    "All participants have consented to recording & transcription.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.captureMeetingUtterance() },
                                    enabled = consentChecked && !isRecordingMeeting,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(JarvisIcons.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isRecordingMeeting) "Listening..." else "Record Segment")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.saveMeeting(meetingTitle, consentChecked) },
                                    enabled = consentChecked && meetingTranscript.isNotBlank(),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Save & Summarize")
                                }
                            }
                            if (meetingTranscript.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(meetingTranscript, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    items(meetings, key = { it.id }) { m ->
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(m.title, style = MaterialTheme.typography.titleMedium)
                                IconButton(onClick = { viewModel.deleteMeeting(m.id) }) {
                                    Icon(JarvisIcons.Trash, contentDescription = "Delete meeting")
                                }
                            }
                            Text(m.summary, style = MaterialTheme.typography.bodyMedium)
                            if (m.actionItems.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text("Action Items:", style = MaterialTheme.typography.labelLarge, color = JarvisPalette.ElectricCyan)
                                m.actionItems.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }
                }
            }
        }
    }

    exportedJson?.let { raw ->
        AlertDialog(
            onDismissRequest = { viewModel.clearExport() },
            title = { Text("Exported Routines JSON") },
            text = { Text(raw.take(1500), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { clipboard.setText(AnnotatedString(raw)); viewModel.clearExport() }) {
                    Text("Copy & Close")
                }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Routines JSON") },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    label = { Text("Paste routines JSON") },
                    minLines = 4
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.importRoutines(importText); showImportDialog = false; importText = "" }) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            }
        )
    }
}

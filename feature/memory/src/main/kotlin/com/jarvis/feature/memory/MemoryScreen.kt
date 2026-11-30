package com.jarvis.feature.memory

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import com.jarvis.core.model.MemoryCategory
import com.jarvis.core.ui.GlassCard
import com.jarvis.core.ui.JarvisIcons
import com.jarvis.core.ui.JarvisPalette
import com.jarvis.core.ui.SectionHeader
import com.jarvis.core.ui.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryScreen(
    viewModel: MemoryViewModel = hiltViewModel()
) {
    val facts by viewModel.facts.collectAsStateWithLifecycle()
    val aliases by viewModel.aliases.collectAsStateWithLifecycle()
    val docs by viewModel.docs.collectAsStateWithLifecycle()
    val notes by viewModel.notesAndTasks.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val vaultResults by viewModel.vaultResults.collectAsStateWithLifecycle()
    val exportedJson by viewModel.exportedJson.collectAsStateWithLifecycle()
    val statusMsg by viewModel.statusMessage.collectAsStateWithLifecycle()

    var tabIndex by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    val vaultPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importDocumentToVault(it) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabIndex) {
            listOf("Memories", "People", "Vault", "Notes & Tasks").forEachIndexed { idx, label ->
                Tab(selected = tabIndex == idx, onClick = { tabIndex = idx }, text = { Text(label) })
            }
        }

        statusMsg?.let { msg ->
            GlassCard(modifier = Modifier.padding(12.dp), borderColor = JarvisPalette.ElectricCyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.clearMessage() }) { Text("OK") }
                }
            }
        }

        when (tabIndex) {
            0 -> {
                var newKey by remember { mutableStateOf("") }
                var newVal by remember { mutableStateOf("") }
                var newCategory by remember { mutableStateOf(MemoryCategory.PREFERENCE) }

                val filtered = remember(facts, searchQuery) {
                    if (searchQuery.isBlank()) facts
                    else facts.filter {
                        it.key.contains(searchQuery, true) || it.value.contains(searchQuery, true)
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Personal Memory", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Stored locally. Passwords, OTPs & payment info are automatically blocked.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(checked = settings.memoryEnabled, onCheckedChange = { viewModel.toggleMemoryEnabled(it) })
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { viewModel.exportMemory() }) {
                                    Icon(JarvisIcons.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Export JSON")
                                }
                                OutlinedButton(onClick = { viewModel.wipeAllMemory() }) {
                                    Icon(JarvisIcons.Trash, contentDescription = null, modifier = Modifier.size(16.dp), tint = JarvisPalette.DangerRed)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Wipe Memory", color = JarvisPalette.DangerRed)
                                }
                            }
                        }
                    }

                    item {
                        GlassCard {
                            SectionHeader("Add Memory Fact", "Preferences, habits, or custom instructions")
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MemoryCategory.entries.forEach { c ->
                                    FilterChip(selected = newCategory == c, onClick = { newCategory = c }, label = { Text(c.label) })
                                }
                            }
                            OutlinedTextField(
                                value = newKey,
                                onValueChange = { newKey = it },
                                label = { Text("Topic (e.g. Morning Language)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = newVal,
                                onValueChange = { newVal = it },
                                label = { Text("Detail (e.g. Prefer Tamil in the morning)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = { viewModel.addFact(newCategory, newKey, newVal); newKey = ""; newVal = "" },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Save Fact")
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Search memories...") },
                            leadingIcon = { Icon(JarvisIcons.Search, contentDescription = null) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    items(filtered, key = { it.id }) { fact ->
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    StatusPill(fact.category.label, JarvisIcons.Memory, JarvisPalette.SoftIce)
                                    Spacer(Modifier.height(4.dp))
                                    Text(fact.key, style = MaterialTheme.typography.titleMedium)
                                    Text(fact.value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(
                                    onClick = { viewModel.deleteFact(fact.id) },
                                    modifier = Modifier.defaultMinSize(48.dp, 48.dp)
                                ) {
                                    Icon(JarvisIcons.Trash, contentDescription = "Delete fact")
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                var aliasName by remember { mutableStateOf("Mom") }
                var displayName by remember { mutableStateOf("") }
                var phone by remember { mutableStateOf("") }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        GlassCard {
                            SectionHeader("Confirmed Contact Aliases", "Resolves phrases like 'Call Mom' deterministically")
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = aliasName, onValueChange = { aliasName = it }, label = { Text("Alias (e.g. Mom)") }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(value = displayName, onValueChange = { displayName = it }, label = { Text("Contact Name") }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone Number") }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    viewModel.addAlias(aliasName, displayName, phone)
                                    displayName = ""; phone = ""
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Confirm & Save Alias")
                            }
                        }
                    }

                    items(aliases, key = { it.alias }) { a ->
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("\"${a.alias}\" -> ${a.displayName}", style = MaterialTheme.typography.titleMedium)
                                    Text(a.phoneNumber, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { viewModel.deleteAlias(a.alias) }) {
                                    Icon(JarvisIcons.Trash, contentDescription = "Delete alias")
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                var vaultQuery by remember { mutableStateOf("") }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        GlassCard {
                            SectionHeader("Personal Knowledge Vault", "Import local PDFs, text notes & docs with source citations")
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = { vaultPicker.launch(arrayOf("text/*", "application/pdf", "image/*")) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(JarvisIcons.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Import Document via SAF")
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = vaultQuery,
                                    onValueChange = { vaultQuery = it },
                                    label = { Text("Search Knowledge Vault") },
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = { viewModel.searchVault(vaultQuery) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Query")
                                }
                            }
                        }
                    }

                    if (vaultResults.isNotEmpty()) {
                        item { SectionHeader("Matched Passages", "Source-referenced excerpts") }
                        items(vaultResults) { hit ->
                            GlassCard(borderColor = JarvisPalette.ElectricCyan) {
                                Text("Source: ${hit.docTitle}", style = MaterialTheme.typography.labelLarge, color = JarvisPalette.ElectricCyan)
                                Spacer(Modifier.height(4.dp))
                                Text(hit.snippet, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    item { SectionHeader("Indexed Documents (${docs.size})") }
                    items(docs, key = { it.id }) { doc ->
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(doc.title, style = MaterialTheme.typography.titleMedium)
                                    Text("${doc.chunkCount} chunks • ${doc.charCount} chars", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { viewModel.deleteVaultDoc(doc.id) }) {
                                    Icon(JarvisIcons.Trash, contentDescription = "Remove document")
                                }
                            }
                        }
                    }
                }
            }

            3 -> {
                var itemText by remember { mutableStateOf("") }
                var itemKind by remember { mutableStateOf("TASK") }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        GlassCard {
                            SectionHeader("Notes, Tasks, Shopping & Reminders")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("TASK", "NOTE", "SHOPPING", "REMINDER").forEach { k ->
                                    FilterChip(selected = itemKind == k, onClick = { itemKind = k }, label = { Text(k) })
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = itemText,
                                    onValueChange = { itemText = it },
                                    label = { Text("Add $itemKind") },
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = { viewModel.addNoteOrTask(itemKind, itemText); itemText = "" },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Add")
                                }
                            }
                        }
                    }

                    items(notes, key = { it.id }) { n ->
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Checkbox(checked = n.completed, onCheckedChange = { viewModel.toggleNoteDone(n.id, it) })
                                    Column {
                                        Text("[${n.kind}] ${n.title}", style = MaterialTheme.typography.bodyLarge)
                                    }
                                }
                                IconButton(onClick = { viewModel.deleteNote(n.id) }) {
                                    Icon(JarvisIcons.Trash, contentDescription = "Delete note")
                                }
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
            title = { Text("Exported Memory JSON") },
            text = { Text(raw.take(1500)) },
            confirmButton = {
                TextButton(onClick = { clipboard.setText(AnnotatedString(raw)); viewModel.clearExport() }) {
                    Text("Copy & Close")
                }
            }
        )
    }
}

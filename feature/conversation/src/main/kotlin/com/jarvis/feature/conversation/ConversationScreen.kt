package com.jarvis.feature.conversation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.core.model.AiMode
import com.jarvis.core.model.ChatMessage
import com.jarvis.core.model.ChatRole
import com.jarvis.core.ui.ActionVerificationBadge
import com.jarvis.core.ui.GlassCard
import com.jarvis.core.ui.JarvisIcons
import com.jarvis.core.ui.JarvisPalette
import com.jarvis.core.ui.StatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(
    viewModel: ConversationViewModel = hiltViewModel()
) {
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val activeId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val streamingText by viewModel.streamingText.collectAsStateWithLifecycle()
    val thinkingText by viewModel.thinkingText.collectAsStateWithLifecycle()
    val pendingAtts by viewModel.pendingAttachments.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isPrivate by viewModel.isPrivateSession.collectAsStateWithLifecycle()
    val speakReplies by viewModel.speakReplies.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var explainMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var renameTargetId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }

    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()

    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.attachDocumentOrImage(it) }
    }

    LaunchedEffect(messages.size, streamingText) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Action Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { showHistorySheet = true },
                    modifier = Modifier.defaultMinSize(48.dp, 48.dp)
                ) {
                    Icon(JarvisIcons.Clock, contentDescription = "Conversation History")
                }
                if (isPrivate) {
                    StatusPill("Private", JarvisIcons.EyeOff, JarvisPalette.WarningAmber)
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AiMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.aiMode == mode,
                        onClick = { viewModel.setAiMode(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }

            Row {
                IconButton(
                    onClick = { viewModel.toggleSpeakReplies() },
                    modifier = Modifier.defaultMinSize(48.dp, 48.dp)
                ) {
                    Icon(
                        if (speakReplies) JarvisIcons.VolumeOn else JarvisIcons.VolumeOff,
                        contentDescription = "Toggle Voice Replies",
                        tint = if (speakReplies) JarvisPalette.ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { showSearchDialog = true },
                    modifier = Modifier.defaultMinSize(48.dp, 48.dp)
                ) {
                    Icon(JarvisIcons.Search, contentDescription = "Search Messages")
                }
            }
        }

        // Messages List
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (messages.isEmpty() && streamingText.isBlank()) {
                item {
                    GlassCard {
                        Text("J.A.R.V.I.S. Conversation", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Ask anything, attach documents or screenshots, or issue multi-step device commands.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                MessageBubble(
                    message = msg,
                    onCopy = { clipboard.setText(AnnotatedString(msg.text)) },
                    onShare = { viewModel.shareText(msg.text) },
                    onRegenerate = { viewModel.regenerateLastAssistantMessage() },
                    onExplain = { explainMessage = msg }
                )
            }

            if (isBusy && (streamingText.isNotBlank() || thinkingText.isNotBlank())) {
                item {
                    GlassCard(borderColor = JarvisPalette.ElectricCyan.copy(alpha = 0.5f)) {
                        if (thinkingText.isNotBlank()) {
                            Text("Reasoning:", style = MaterialTheme.typography.labelLarge, color = JarvisPalette.SoftIce)
                            Text(thinkingText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                        }
                        if (streamingText.isNotBlank()) {
                            MarkdownFormattedText(streamingText)
                        }
                    }
                }
            }
        }

        // Pending Attachments Bar
        if (pendingAtts.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pendingAtts.forEach { (att, _) ->
                    AssistChip(
                        onClick = { viewModel.removePendingAttachment(att.id) },
                        label = { Text("${att.displayName} (Remove)") },
                        leadingIcon = { Icon(JarvisIcons.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }
        }

        // Input Composer
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = { docPicker.launch(arrayOf("image/*", "application/pdf", "text/*")) },
                    modifier = Modifier.defaultMinSize(48.dp, 48.dp)
                ) {
                    Icon(JarvisIcons.Plus, contentDescription = "Attach image or document")
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Ask JARVIS or give a command...") },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp)
                )

                if (isBusy) {
                    IconButton(
                        onClick = { viewModel.stopActive() },
                        modifier = Modifier.defaultMinSize(48.dp, 48.dp)
                    ) {
                        Icon(JarvisIcons.Stop, contentDescription = "Stop", tint = JarvisPalette.DangerRed)
                    }
                } else {
                    IconButton(
                        onClick = { viewModel.startVoiceTurn() },
                        modifier = Modifier.defaultMinSize(48.dp, 48.dp)
                    ) {
                        Icon(JarvisIcons.Mic, contentDescription = "Voice Input", tint = JarvisPalette.ElectricCyan)
                    }
                    IconButton(
                        onClick = {
                            val toSend = inputText
                            inputText = ""
                            viewModel.sendMessage(toSend)
                        },
                        modifier = Modifier.defaultMinSize(48.dp, 48.dp)
                    ) {
                        Icon(JarvisIcons.Send, contentDescription = "Send Message", tint = JarvisPalette.ElectricCyan)
                    }
                }
            }
        }
    }

    if (showHistorySheet) {
        ModalBottomSheet(onDismissRequest = { showHistorySheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.newConversation(false); showHistorySheet = false },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(JarvisIcons.Plus, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New Chat")
                    }
                    OutlinedButton(
                        onClick = { viewModel.newConversation(true); showHistorySheet = false },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(JarvisIcons.EyeOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Private")
                    }
                }

                conversations.forEach { conv ->
                    GlassCard(
                        borderColor = if (conv.id == activeId) JarvisPalette.ElectricCyan else MaterialTheme.colorScheme.outline
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (conv.isPrivate) "[Private] ${conv.title}" else conv.title,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(conv.lastMessagePreview, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row {
                                TextButton(onClick = { viewModel.selectConversation(conv); showHistorySheet = false }) { Text("Open") }
                                TextButton(onClick = { renameTargetId = conv.id; renameText = conv.title }) { Text("Rename") }
                                IconButton(onClick = { viewModel.deleteConversation(conv.id) }) {
                                    Icon(JarvisIcons.Trash, contentDescription = "Delete chat")
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = { viewModel.purgePrivateSessions() }) {
                    Text("Purge All Private Sessions", color = JarvisPalette.WarningAmber)
                }
            }
        }
    }

    if (showSearchDialog) {
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            title = { Text("Search Conversations") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.updateSearch(it) },
                        label = { Text("Keyword") },
                        singleLine = true
                    )
                    searchResults.take(6).forEach { hit ->
                        Text("• ${hit.text.take(120)}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSearchDialog = false }) { Text("Close") }
            }
        )
    }

    explainMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { explainMessage = null },
            title = { Text("Explain Mode") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Model / Route: ${msg.modelUsed ?: "local"}", style = MaterialTheme.typography.labelLarge)
                    Text("Tokens: in=${msg.inputTokens}, out=${msg.outputTokens}", style = MaterialTheme.typography.bodyMedium)
                    if (msg.toolResults.isEmpty()) {
                        Text("No device tools were executed on this turn.")
                    } else {
                        msg.toolResults.forEach { t ->
                            Text("• ${t.toolId} [${t.status.name}]: ${t.verificationNote}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { explainMessage = null }) { Text("Done") } }
        )
    }

    renameTargetId?.let { id ->
        AlertDialog(
            onDismissRequest = { renameTargetId = null },
            title = { Text("Rename Conversation") },
            text = {
                OutlinedTextField(value = renameText, onValueChange = { renameText = it }, label = { Text("Title") })
            },
            confirmButton = {
                TextButton(onClick = { viewModel.renameConversation(id, renameText); renameTargetId = null }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetId = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onRegenerate: () -> Unit,
    onExplain: () -> Unit
) {
    val isUser = message.role == ChatRole.USER
    val border = if (isUser) JarvisPalette.ArcBlue.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline
    val bg = if (isUser) JarvisPalette.SurfaceElevated.copy(alpha = 0.9f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)

    GlassCard(borderColor = border, containerColor = bg) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isUser) "You" else "J.A.R.V.I.S.",
                style = MaterialTheme.typography.labelLarge,
                color = if (isUser) JarvisPalette.SoftIce else JarvisPalette.ElectricCyan,
                fontWeight = FontWeight.SemiBold
            )
            if (!isUser && !message.modelUsed.isNullOrBlank()) {
                Text(
                    text = message.modelUsed.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(6.dp))

        if (!message.thinkingSummary.isNullOrBlank()) {
            Surface(
                color = JarvisPalette.MidnightNavy.copy(alpha = 0.7f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text("Thinking Summary", style = MaterialTheme.typography.labelSmall, color = JarvisPalette.SoftIce)
                    Text(message.thinkingSummary.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        MarkdownFormattedText(message.text)

        if (message.attachments.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            message.attachments.forEach { att ->
                StatusPill(att.displayName, JarvisIcons.Folder, JarvisPalette.SoftIce)
            }
        }

        if (message.toolResults.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                message.toolResults.forEach { res ->
                    ActionVerificationBadge(res)
                }
            }
        }

        if (!isUser) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onCopy, modifier = Modifier.defaultMinSize(48.dp, 48.dp)) {
                    Icon(JarvisIcons.Copy, contentDescription = "Copy response", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onShare, modifier = Modifier.defaultMinSize(48.dp, 48.dp)) {
                    Icon(JarvisIcons.Share, contentDescription = "Share response", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onRegenerate, modifier = Modifier.defaultMinSize(48.dp, 48.dp)) {
                    Icon(JarvisIcons.Refresh, contentDescription = "Regenerate response", modifier = Modifier.size(16.dp))
                }
                TextButton(onClick = onExplain, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Icon(JarvisIcons.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Explain")
                }
            }
        }
    }
}

@Composable
private fun MarkdownFormattedText(raw: String) {
    val parts = remember(raw) { raw.split("```") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parts.forEachIndexed { idx, segment ->
            val trimmed = segment.trim()
            if (trimmed.isEmpty()) return@forEachIndexed
            if (idx % 2 == 1) {
                val clipboard = LocalClipboardManager.current
                val firstNewline = trimmed.indexOf('\n')
                val lang = if (firstNewline > 0) trimmed.substring(0, firstNewline).trim() else "code"
                val code = if (firstNewline > 0) trimmed.substring(firstNewline + 1) else trimmed
                Surface(
                    color = JarvisPalette.DeepBlack,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(lang, style = MaterialTheme.typography.labelSmall, color = JarvisPalette.ElectricCyan)
                            TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }) { Text("Copy") }
                        }
                        Text(
                            text = code,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium,
                            color = JarvisPalette.TextPrimaryDark
                        )
                    }
                }
            } else {
                Text(trimmed, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

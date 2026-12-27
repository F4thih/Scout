package com.pocketcore.assistant.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcore.assistant.core.llm.LocalLlmManager
import com.pocketcore.assistant.ui.components.ScoutActionRow
import com.pocketcore.assistant.ui.components.ScoutChip
import com.pocketcore.assistant.ui.components.ScoutPrimaryButton
import com.pocketcore.assistant.ui.components.ScoutSegmented
import com.pocketcore.assistant.ui.components.ScoutStatusPill
import com.pocketcore.assistant.ui.theme.ScoutSerif
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class AiChatMessage(
    val id: Long = System.nanoTime(),
    val isUser: Boolean,
    val text: String
)

private const val GREETING_TEXT = "Hello! I'm Scout.\nHow can I help you today?"

/**
 * Field Notes Home: left-aligned greeting, four list rows, offline row with mic.
 * Signature unchanged.
 */
@Composable
fun RebuiltHomeScreen(
    onOpenAiStudio: () -> Unit,
    onOpenDocuments: () -> Unit,
    onOpenMagicEraser: () -> Unit,
    onOpenReminders: () -> Unit,
    onMicClick: () -> Unit
) {
    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> "Good morning."
            in 12..17 -> "Good afternoon."
            else -> "Good evening."
        }
    }
    val dateLine = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())).uppercase()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
    ) {
        item {
            Column(modifier = Modifier.padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = dateLine,
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 0.8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = greeting,
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Private, offline, yours.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            ScoutActionRow(
                icon = Icons.Default.Psychology,
                title = "AI Studio",
                subtitle = "Chat with the on-device model",
                onClick = onOpenAiStudio
            )
        }
        item {
            ScoutActionRow(
                icon = Icons.Default.FolderOpen,
                title = "Documents",
                subtitle = "PDF, DOCX, PPTX, XLSX, TXT, CSV",
                onClick = onOpenDocuments
            )
        }
        item {
            ScoutActionRow(
                icon = Icons.Default.AutoFixHigh,
                title = "Magic Eraser",
                subtitle = "Remove objects from photos",
                onClick = onOpenMagicEraser
            )
        }
        item {
            ScoutActionRow(
                icon = Icons.Default.Notifications,
                title = "Reminders",
                subtitle = "Upcoming and completed",
                onClick = onOpenReminders
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .padding(top = 24.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("100% Offline", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text("No internet permission", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledIconButton(onClick = onMicClick, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Mic, contentDescription = "Voice Assistant")
                    }
                }
            }
        }
    }
}

/**
 * Field Notes AI Studio: no bubbles. Replies are serif text with a 2dp accent rule.
 * LocalLlmManager usage is identical to the previous version. Signature unchanged.
 */
@Composable
fun RebuiltAiStudioScreen(
    uiState: AssistantUiState,
    onInputChanged: (String) -> Unit,
    onExecuteCommand: (String) -> Unit,
    onStopAi: () -> Unit,
    onSaveAsNote: (title: String, content: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDocPicker: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var chatMessages by remember {
        mutableStateOf(listOf(AiChatMessage(isUser = false, text = GREETING_TEXT)))
    }
    var questionText by remember { mutableStateOf("") }
    var streamingReply by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }

    val modelName = remember { LocalLlmManager.getModelName(context) }

    fun sendChat(promptText: String) {
        val trimmed = promptText.trim()
        if (trimmed.isBlank() || isGenerating) return
        chatMessages = chatMessages + AiChatMessage(isUser = true, text = trimmed)
        questionText = ""
        streamingReply = ""
        isGenerating = true

        val fullPrompt = "You are Scout, a helpful offline assistant. Format cleanly with bullet points where useful.\n\nUser: $trimmed\nAssistant:"
        LocalLlmManager.generateStream(
            context = context,
            prompt = fullPrompt,
            scope = scope,
            onPartial = { token -> streamingReply += token },
            onComplete = {
                val finalMsg = streamingReply.trim()
                if (finalMsg.isNotEmpty()) {
                    chatMessages = chatMessages + AiChatMessage(isUser = false, text = finalMsg)
                }
                streamingReply = ""
                isGenerating = false
            },
            onError = { err ->
                chatMessages = chatMessages + AiChatMessage(isUser = false, text = "Error: $err")
                streamingReply = ""
                isGenerating = false
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Status row
        val isExtractingModels by com.pocketcore.assistant.core.ai.BundledModelExtractor.isExtracting.collectAsState()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ScoutStatusPill(
                text = when {
                    isExtractingModels -> "Preparing models..."
                    modelName != null -> modelName.substringBefore(".").take(16)
                    else -> "No Model"
                },
                isActive = modelName != null
            )
            IconButton(onClick = onOpenSettings) {
                Icon(
                    Icons.Default.Tune,
                    contentDescription = "Model Settings",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Conversation
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            items(chatMessages, key = { it.id }) { msg ->
                ChatEntry(
                    isUser = msg.isUser,
                    text = msg.text,
                    showActions = !msg.isUser && msg.text.length > 35,
                    onCopy = {
                        clipboard.setText(AnnotatedString(MarkdownFormatter.toPlainText(msg.text)))
                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    },
                    onSave = {
                        onSaveAsNote("AI Studio Note", MarkdownFormatter.toPlainText(msg.text))
                        Toast.makeText(context, "Saved to Notes", Toast.LENGTH_SHORT).show()
                    }
                )
            }
            if (isGenerating || streamingReply.isNotEmpty()) {
                item {
                    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "SCOUT",
                                    style = MaterialTheme.typography.labelSmall,
                                    letterSpacing = 0.8.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                            }
                            Text(
                                text = MarkdownFormatter.toAnnotatedString(streamingReply.ifEmpty { "Thinking offline..." }),
                                style = MaterialTheme.typography.bodyLarge.copy(fontFamily = ScoutSerif),
                                color = if (streamingReply.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Quick chips
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { ScoutChip(text = "Summarize Doc", onClick = onOpenDocPicker) }
            item { ScoutChip(text = "Draft Reply", onClick = { questionText = "Help me write a clear, polite reply to:\n" }) }
            item { ScoutChip(text = "Action Plan", onClick = { questionText = "Break this goal into step-by-step action items:\n" }) }
            item { ScoutChip(text = "Proofread", onClick = { questionText = "Proofread and improve the clarity of:\n" }) }
        }

        // Input
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextField(
                    value = questionText,
                    onValueChange = { questionText = it },
                    placeholder = { Text("Ask a question...", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier.weight(1f),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    singleLine = true
                )
                FilledIconButton(
                    onClick = { sendChat(questionText) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", modifier = Modifier.size(20.dp))
                }
            }
        }

        // Stop and New Chat
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            TextButton(
                onClick = {
                    LocalLlmManager.stopGeneration()
                    isGenerating = false
                },
                enabled = isGenerating
            ) {
                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Stop")
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = {
                    LocalLlmManager.stopGeneration()
                    isGenerating = false
                    streamingReply = ""
                    chatMessages = listOf(AiChatMessage(isUser = false, text = GREETING_TEXT))
                }
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("New Chat")
            }
        }
    }
}

@Composable
private fun ChatEntry(
    isUser: Boolean,
    text: String,
    showActions: Boolean,
    onCopy: () -> Unit,
    onSave: () -> Unit
) {
    val rule = if (isUser) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(rule)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (isUser) "YOU" else "SCOUT",
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 0.8.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = MarkdownFormatter.toAnnotatedString(text),
                style = if (isUser) MaterialTheme.typography.bodyLarge
                else MaterialTheme.typography.bodyLarge.copy(fontFamily = ScoutSerif),
                color = if (isUser) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
            if (showActions) {
                Row {
                    TextButton(onClick = onCopy) { Text("Copy") }
                    TextButton(onClick = onSave) { Text("Save Note") }
                }
            }
        }
    }
}

/**
 * Field Notes Library: Documents | Notes segmented control. Signature unchanged.
 */
@Composable
fun RebuiltLibraryScreen(
    onOpenDocPicker: () -> Unit,
    notesContent: @Composable () -> Unit,
    initialSubTab: Int = 0
) {
    var subTab by remember(initialSubTab) { mutableStateOf(initialSubTab) } // 0 = Documents, 1 = Notes

    Column(modifier = Modifier.fillMaxSize()) {
        ScoutSegmented(
            options = listOf("Documents", "Notes"),
            selectedIndex = subTab,
            onSelect = { subTab = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )

        if (subTab == 0) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Open Document", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    "PDF, DOCX, PPTX, XLSX, TXT & CSV",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            ScoutPrimaryButton(text = "Open", onClick = onOpenDocPicker)
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Offline Document Studio",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "Open any PDF (including scanned PDFs via offline OCR), Word, PowerPoint, or Excel file to read, summarize, extract key points, and ask questions.",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ScoutSerif),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            Box(modifier = Modifier.weight(1f)) {
                notesContent()
            }
        }
    }
}

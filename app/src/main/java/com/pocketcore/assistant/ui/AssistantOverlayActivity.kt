package com.pocketcore.assistant.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcore.assistant.core.CommandActionType
import com.pocketcore.assistant.core.CommandDispatcher
import com.pocketcore.assistant.core.CommandResult
import com.pocketcore.assistant.data.PocketCoreDatabase
import com.pocketcore.assistant.data.entity.CommandLogEntity
import com.pocketcore.assistant.ui.theme.PocketCoreTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.*

/**
 * AssistantOverlayActivity:
 * Lightweight transparent bottom-sheet overlay triggered by
 * physical button shortcuts, corner swipe gestures, or the Quick Settings tile.
 *
 * Intelligent closing behavior:
 * - App Launching: Closes quickly so the requested app is immediately brought to front.
 * - Reminder Created: Closes after a short confirmation pause so the user resumes work.
 * - Queries / Lists / Notes / Errors: STAYS OPEN so the user can read the results,
 *   ask follow-up commands, or close manually when they are finished.
 */
class AssistantOverlayActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private val dispatcher = CommandDispatcher()

    private var launchIntentState by mutableStateOf<Intent?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchIntentState = Intent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize offline TTS engine
        try {
            tts = TextToSpeech(this, this)
        } catch (e: Exception) {
            // TTS unavailable, fallback to visual feedback
        }

        launchIntentState = intent

        setContent {
            val activeIntent = launchIntentState ?: intent
            val sharedUri: android.net.Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activeIntent?.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                activeIntent?.getParcelableExtra(Intent.EXTRA_STREAM)
            } ?: activeIntent?.data

            val sharedMimeType = activeIntent?.type
                ?: sharedUri?.let { contentResolver.getType(it) }

            val processText = activeIntent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                ?: activeIntent?.getStringExtra(Intent.EXTRA_TEXT)

            PocketCoreTheme {
                OverlayBottomSheet(
                    initialSharedUri = sharedUri,
                    initialSharedMimeType = sharedMimeType,
                    initialSelectedText = processText,
                    onExecuteCommand = { input, onResult ->
                        executeAndRespond(input, onResult)
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            isTtsReady = true
        }
    }

    private fun executeAndRespond(input: String, onResult: (CommandResult) -> Unit) {
        CoroutineScope(Dispatchers.Main).launch {
            val result = dispatcher.dispatch(this@AssistantOverlayActivity, input)
            onResult(result)

            // Log locally into SQLite Room with encryption
            CoroutineScope(Dispatchers.IO).launch {
                val db = PocketCoreDatabase.getInstance(this@AssistantOverlayActivity)
                db.commandLogDao().insertLog(
                    CommandLogEntity.createEncrypted(
                        rawInput = input,
                        feedbackMessage = result.feedbackMessage,
                        success = result.success
                    )
                )
            }

            // Speak feedback message offline via TTS
            if (isTtsReady && result.feedbackMessage.isNotBlank()) {
                tts?.speak(result.feedbackMessage, TextToSpeech.QUEUE_FLUSH, null, "POCKETCORE_TTS")
            }

            // Intelligent dismissal:
            // Only auto-dismiss if the specific command result explicitly requested it (e.g. launching an app)
            // For notes, queries, lists, and information, keep overlay open!
            if (result.shouldDismissUi) {
                val dismissDelay = when (result.actionType) {
                    CommandActionType.APP_LAUNCHED -> 600L // Fast dismiss to show launched app
                    CommandActionType.REMINDER_SCHEDULED -> 2200L // Enough time to read confirmation
                    else -> 2000L
                }
                Handler(Looper.getMainLooper()).postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        finish()
                    }
                }, dismissDelay)
            }
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
fun OverlayBottomSheet(
    initialSharedUri: android.net.Uri? = null,
    initialSharedMimeType: String? = null,
    initialSelectedText: String? = null,
    onExecuteCommand: (String, (CommandResult) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var inputText by remember { mutableStateOf("") }
    var isExecuting by remember { mutableStateOf(false) }
    var resultState by remember { mutableStateOf<CommandResult?>(null) }

    // Contextual Document / Selection / Image AI state inside the overlay
    val inAppDoc = remember { com.pocketcore.assistant.core.ai.ScoutContextEngine.currentContext.document }
    var activeDoc by remember(initialSharedUri) { mutableStateOf<com.pocketcore.assistant.core.doc.ParsedDocument?>(inAppDoc) }
    var sharedImageUri by remember(initialSharedUri) { mutableStateOf<android.net.Uri?>(null) }
    var contextLoadError by remember(initialSharedUri) { mutableStateOf<String?>(null) }
    var selectedText by remember(initialSelectedText) { mutableStateOf(initialSelectedText ?: "") }
    var aiStreamingText by remember { mutableStateOf("") }
    var isAiRunning by remember { mutableStateOf(false) }
    var showContextPanel by remember(initialSharedUri, initialSelectedText) { mutableStateOf(true) }

    LaunchedEffect(initialSharedUri, initialSharedMimeType) {
        if (initialSharedUri != null) {
            val isImage = initialSharedMimeType?.startsWith("image/") == true
            if (isImage) {
                sharedImageUri = initialSharedUri
                activeDoc = null
                contextLoadError = null
            } else {
                sharedImageUri = null
                com.pocketcore.assistant.core.doc.DocumentParser.parseDocument(context, initialSharedUri)
                    .onSuccess { doc ->
                        activeDoc = doc
                        contextLoadError = null
                    }
                    .onFailure { err ->
                        contextLoadError = err.message ?: "Could not read shared file."
                    }
            }
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_DOCUMENT_URI, uri.toString())
            }
            context.startActivity(openIntent)
            onDismiss()
        }
    }

    fun runOverlayDocAi(instruction: String, question: String? = null) {
        val doc = activeDoc
        val snippet = when {
            doc != null && question != null -> {
                com.pocketcore.assistant.core.doc.DocumentParser.retrieveRelevantChunks(doc, question, topK = 2)
                    .joinToString("\n\n") { "[Page ${it.pageNumber}]\n${it.text.take(600)}" }
            }
            doc != null -> {
                com.pocketcore.assistant.core.doc.DocumentParser.chunkDocument(doc, 700).take(2)
                    .joinToString("\n\n") { "[Page ${it.pageNumber}]\n${it.text.take(600)}" }
            }
            selectedText.isNotBlank() -> selectedText.take(1200)
            else -> return
        }
        val priorContext = if (aiStreamingText.isNotBlank() && question != null) {
            "\n\nPrevious answer:\n${aiStreamingText.take(400)}"
        } else ""
        aiStreamingText = ""
        isAiRunning = true
        val prompt = if (question != null) {
            "Answer using ONLY the excerpts. Cite [Page N] when applicable.\n\n$snippet$priorContext\n\nQuestion: $question\nAnswer:"
        } else {
            "$instruction\n\n$snippet\n\nResponse:"
        }
        com.pocketcore.assistant.core.llm.LocalLlmManager.generateStream(
            context = context,
            prompt = prompt,
            scope = scope,
            onPartial = { token -> aiStreamingText += token },
            onComplete = { isAiRunning = false },
            onError = { err ->
                isAiRunning = false
                aiStreamingText = err
            }
        )
    }

    val prefs = remember { context.getSharedPreferences("scout_settings", Context.MODE_PRIVATE) }
    val defaultInputMode = remember {
        prefs.getString("default_input_mode", "VOICE") ?: "VOICE"
    }

    // Direct offline speech recognizer launcher
    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val spokenMatches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spokenText = spokenMatches?.firstOrNull()
            if (!spokenText.isNullOrBlank()) {
                inputText = spokenText
                isExecuting = true
                onExecuteCommand(spokenText) { res ->
                    isExecuting = false
                    resultState = res
                }
            }
        } else {
            // User cancelled voice input: keep sheet open for typing
        }
    }

    val launchOfflineVoice: () -> Unit = {
        try {
            val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Scout Listening...")
            }
            speechLauncher.launch(speechIntent)
        } catch (e: Exception) {
            Toast.makeText(context, "Voice input engine unavailable. Use text prompt.", Toast.LENGTH_SHORT).show()
        }
    }

    // Launch behavior based on user setting: VOICE vs KEYBOARD
    LaunchedEffect(Unit) {
        if (defaultInputMode == "KEYBOARD") {
            try {
                focusRequester.requestFocus()
                keyboardController?.show()
            } catch (e: Exception) {
                // Ignore focus error
            }
        } else {
            launchOfflineVoice()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = false) {}, // Prevent dismiss when tapping dialog itself
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Bolt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isExecuting) "Processing..." else "Scout Assistant",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }

                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // If result available, show animated feedback message
                AnimatedVisibility(visible = resultState != null) {
                    resultState?.let { res ->
                        com.pocketcore.assistant.ui.components.ScoutResultBlock(
                            label = if (res.success) "Done" else "Error",
                            isError = !res.success
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (res.success) Icons.Default.CheckCircle else Icons.Default.Error,
                                    contentDescription = if (res.success) "Success" else "Error",
                                    tint = if (res.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = res.feedbackMessage,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }

                // Dynamic Context-Aware Smart Action Menu
                if (showContextPanel && (activeDoc != null || selectedText.isNotBlank() || sharedImageUri != null || contextLoadError != null)) {
                    var docQuestion by remember { mutableStateOf("") }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        contextLoadError != null -> "Unsupported or unreadable file"
                                        activeDoc != null -> "PDF attached · ${activeDoc!!.title} (${activeDoc!!.totalPages}p)"
                                        sharedImageUri != null -> "Image attached"
                                        else -> "Selected text (${selectedText.length} chars)"
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = if (contextLoadError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { showContextPanel = false },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Dismiss menu", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }

                            if (contextLoadError != null) {
                                Text(
                                    text = contextLoadError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(onClick = { docPicker.launch(arrayOf("application/pdf", "text/*", "*/*")) }) {
                                    Text("Pick Supported Document", fontSize = 12.sp)
                                }
                            } else if (sharedImageUri != null && selectedText.isBlank()) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            isAiRunning = true
                                            aiStreamingText = "Running offline OCR on image..."
                                            scope.launch {
                                                val ocrText = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    try {
                                                        val inputImage = com.google.mlkit.vision.common.InputImage.fromFilePath(context, sharedImageUri!!)
                                                        val recognizer = com.google.mlkit.vision.text.TextRecognition.getClient(
                                                            com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS
                                                        )
                                                        val task = recognizer.process(inputImage)
                                                        com.google.android.gms.tasks.Tasks.await(task).text
                                                    } catch (e: Exception) {
                                                        ""
                                                    }
                                                }
                                                isAiRunning = false
                                                if (ocrText.isNotBlank()) {
                                                    selectedText = ocrText
                                                    aiStreamingText = "Extracted text:\n\n$ocrText"
                                                } else {
                                                    aiStreamingText = "No readable text found in this image. You can still open it in Magic Eraser."
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Extract Text (OCR)", fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val openIntent = Intent(context, MainActivity::class.java).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                                putExtra(MainActivity.EXTRA_OPEN_TAB, 3)
                                                putExtra(MainActivity.EXTRA_OPEN_TOOL, "magic_eraser")
                                            }
                                            context.startActivity(openIntent)
                                            onDismiss()
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Magic Eraser", fontSize = 12.sp)
                                    }
                                }
                            } else {
                                val smartActions = if (activeDoc != null) {
                                    listOf(
                                        "Quick Summary" to "Provide a quick 3-bullet summary:",
                                        "Key Points" to "Extract the key points:",
                                        "Explain Simply" to "Explain this document in simple terms:",
                                        "Important Dates" to "Extract all important dates and deadlines:",
                                        "Action Items" to "Find and list all action items:",
                                        "Generate Qs" to "Generate 4 study or review questions with brief answers:"
                                    )
                                } else {
                                    listOf(
                                        "Explain" to "Explain this clearly:",
                                        "Simplify" to "Simplify the language:",
                                        "Summarise" to "Summarize this concisely:",
                                        "Rewrite" to "Rewrite and polish this clearly:",
                                        "Translate" to "Translate this to clear English (or explain the language if already English):",
                                        "Key Info" to "Extract key facts, names, and dates:"
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    smartActions.take(3).forEach { (label, prompt) ->
                                        OutlinedButton(onClick = { runOverlayDocAi(prompt) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                                            Text(label, fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    smartActions.drop(3).take(3).forEach { (label, prompt) ->
                                        OutlinedButton(onClick = { runOverlayDocAi(prompt) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                                            Text(label, fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = docQuestion,
                                        onValueChange = { docQuestion = it },
                                        placeholder = { Text(if (activeDoc != null) "Ask about this document..." else "Ask a follow-up...", fontSize = 12.sp) },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        shape = CircleShape
                                    )
                                    IconButton(
                                        onClick = {
                                            val q = docQuestion
                                            docQuestion = ""
                                            runOverlayDocAi("", question = q)
                                        },
                                        enabled = docQuestion.isNotBlank() && !isAiRunning
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Ask", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            if (isAiRunning || aiStreamingText.isNotBlank()) {
                                Text(
                                    text = MarkdownFormatter.toAnnotatedString(aiStreamingText.ifEmpty { "Analyzing..." }),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 10
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (isAiRunning) {
                                        TextButton(onClick = {
                                            com.pocketcore.assistant.core.llm.LocalLlmManager.stopGeneration()
                                            isAiRunning = false
                                        }) { Text("Stop", color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                                    } else {
                                        TextButton(onClick = {
                                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(MarkdownFormatter.toPlainText(aiStreamingText)))
                                            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                        }) { Text("Copy", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                }

                // Quick-launch pills: Context-aware actions first if active, otherwise default tools
                val contextualActions = remember { com.pocketcore.assistant.core.ai.ScoutContextEngine.getContextualActions() }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (contextualActions.isNotEmpty()) {
                        contextualActions.take(3).forEach { action ->
                            AssistChip(
                                onClick = {
                                    val openIntent = Intent(context, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                        putExtra(MainActivity.EXTRA_OPEN_TOOL, action.id)
                                    }
                                    context.startActivity(openIntent)
                                    onDismiss()
                                },
                                label = { Text(action.label, fontSize = 11.sp) },
                                shape = CircleShape
                            )
                        }
                    } else {
                        listOf(
                            Triple("Pick Doc", 2, "pick_doc_overlay"),
                            Triple("Magic Eraser", 3, "magic_eraser"),
                            Triple("Note", 2, "notes"),
                            Triple("Alarm", 3, "alarms")
                        ).forEach { (label, tabIndex, toolName) ->
                            AssistChip(
                                onClick = {
                                    if (toolName == "pick_doc_overlay") {
                                        docPicker.launch(arrayOf("application/pdf", "text/*", "*/*"))
                                    } else {
                                        val openIntent = Intent(context, MainActivity::class.java).apply {
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                            putExtra(MainActivity.EXTRA_OPEN_TAB, tabIndex)
                                            if (toolName != null) putExtra(MainActivity.EXTRA_OPEN_TOOL, toolName)
                                        }
                                        context.startActivity(openIntent)
                                        onDismiss()
                                    }
                                },
                                label = { Text(label, fontSize = 11.sp) },
                                shape = CircleShape
                            )
                        }
                        if (com.pocketcore.assistant.service.ScoutAccessibilityService.isEnabled()) {
                            AssistChip(
                                onClick = {
                                    val screenText = com.pocketcore.assistant.service.ScoutAccessibilityService.captureVisibleScreenText()
                                    if (screenText.isNotBlank()) {
                                        selectedText = screenText
                                        showContextPanel = true
                                    } else {
                                        Toast.makeText(context, "No readable text found on screen.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                label = { Text("Read Screen", fontSize = 11.sp) },
                                shape = CircleShape
                            )
                        }
                    }
                }

                // Command text input + mic button
                Card(
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            placeholder = { Text("Speak or type command...") },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            singleLine = true
                        )

                        IconButton(
                            onClick = launchOfflineVoice,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                .size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = "Speak",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        IconButton(
                            onClick = {
                                if (inputText.isNotBlank() && !isExecuting) {
                                    isExecuting = true
                                    onExecuteCommand(inputText) { res ->
                                        isExecuting = false
                                        resultState = res
                                    }
                                }
                            },
                            enabled = inputText.isNotBlank() && !isExecuting
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send",
                                tint = if (inputText.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

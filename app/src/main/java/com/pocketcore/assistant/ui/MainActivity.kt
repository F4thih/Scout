package com.pocketcore.assistant.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import com.pocketcore.assistant.ui.components.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pocketcore.assistant.core.AssistantModule
import com.pocketcore.assistant.core.FeatureRegistry
import com.pocketcore.assistant.data.entity.NoteEntity
import com.pocketcore.assistant.data.entity.ReminderEntity
import com.pocketcore.assistant.ui.DefaultInputMode
import com.pocketcore.assistant.ui.theme.PocketCoreTheme
import kotlinx.coroutines.launch
import com.pocketcore.assistant.ui.theme.ThemeMode
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TRIGGER_SPEECH_ON_START = "extra_trigger_speech_on_start"
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val EXTRA_OPEN_TOOL = "extra_open_tool"
        const val EXTRA_OPEN_DOCUMENT_URI = "extra_open_document_uri"
    }

    private val viewModel: AssistantViewModel by viewModels()

    override fun onStop() {
        super.onStop()
        // Never keep AI models running in the background on low-end devices
        com.pocketcore.assistant.core.ai.AiResourceCoordinator.unloadAllModels()
    }

    private var launchIntentState by mutableStateOf<Intent?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchIntentState = Intent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                1001
            )
        }

        launchIntentState = intent
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            com.pocketcore.assistant.core.ai.BundledModelExtractor.extractIfNeeded(applicationContext)
        }

        setContent {
            val activeIntent = launchIntentState ?: intent
            val autoTriggerSpeech = activeIntent?.getBooleanExtra(EXTRA_TRIGGER_SPEECH_ON_START, false) == true
            val initialTab = activeIntent?.getIntExtra(EXTRA_OPEN_TAB, 0) ?: 0
            val initialTool = activeIntent?.getStringExtra(EXTRA_OPEN_TOOL)
            val initialDocUri = activeIntent?.getStringExtra(EXTRA_OPEN_DOCUMENT_URI)?.let {
                try { android.net.Uri.parse(it) } catch (_: Exception) { null }
            }
            val uiState by viewModel.uiState.collectAsState()
            PocketCoreTheme(themeMode = uiState.themeMode) {
                MainAssistantScreen(
                    viewModel = viewModel,
                    autoTriggerSpeech = autoTriggerSpeech,
                    initialTab = initialTab,
                    initialTool = initialTool,
                    initialDocumentUri = initialDocUri,
                    onDismiss = { finish() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAssistantScreen(
    viewModel: AssistantViewModel,
    autoTriggerSpeech: Boolean,
    initialTab: Int = 0,
    initialTool: String? = null,
    initialDocumentUri: android.net.Uri? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsState()
    val notes by viewModel.notes.collectAsState()
    val reminders by viewModel.reminders.collectAsState()
    val alarmGroups by viewModel.alarmGroups.collectAsState()
    val alarmItems by viewModel.alarmItems.collectAsState()

    var selectedTab by remember { mutableStateOf(initialTab) }
    var showMagicEraserDialog by remember { mutableStateOf(initialTool == "magic_eraser") }
    var activeDocumentUri by remember { mutableStateOf<android.net.Uri?>(initialDocumentUri) }

    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            activeDocumentUri = uri
        }
    }

    LaunchedEffect(initialTab, initialTool, initialDocumentUri) {
        selectedTab = initialTab
        if (initialTool == "magic_eraser") {
            showMagicEraserDialog = true
        }
        if (initialDocumentUri != null) {
            activeDocumentUri = initialDocumentUri
        }
        if (initialTool == "summarize_doc" || initialTool == "pick_doc_overlay") {
            docPickerLauncher.launch(arrayOf("application/pdf", "text/*", "*/*"))
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val spokenMatches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spokenText = spokenMatches?.firstOrNull()
            if (!spokenText.isNullOrBlank()) {
                viewModel.onInputChanged(spokenText)
                viewModel.executeCommand(context, spokenText)
            }
        }
    }

    val triggerSpeech: () -> Unit = {
        try {
            val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Scout (Offline)")
            }
            speechLauncher.launch(speechIntent)
        } catch (e: Exception) {
            Toast.makeText(context, "Voice input not supported or offline engine missing.", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(autoTriggerSpeech) {
        if (autoTriggerSpeech) {
            triggerSpeech()
        }
    }

    var searchQuery by remember { mutableStateOf("") }
    var isDefaultAssistant by remember { mutableStateOf(true) }

    fun checkIsDefaultAssistant(): Boolean {
        return try {
            val defaultAssistant = Settings.Secure.getString(
                context.contentResolver,
                "assistant"
            )
            val currentComponent = ComponentName(context, AssistantOverlayActivity::class.java).flattenToShortString()
            val currentPkg = context.packageName
            defaultAssistant != null && (defaultAssistant.contains(currentPkg) || defaultAssistant.contains(currentComponent))
        } catch (e: Exception) {
            true // default to true on error so we don't nag
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                isDefaultAssistant = checkIsDefaultAssistant()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Scaffold(
        topBar = {
            ScoutTopBar(
                title = when (selectedTab) {
                    0 -> "Scout"
                    1 -> "AI Studio"
                    2 -> "Library"
                    3 -> "Tools"
                    else -> "Settings"
                },
                settingsSelected = selectedTab == 4,
                onSettings = { selectedTab = 4 },
                onClose = onDismiss
            )
        },
        bottomBar = {
            ScoutBottomBar(
                selectedTab = selectedTab,
                onSelect = { selectedTab = it }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(MaterialTheme.colorScheme.background)
        ) {
            when (selectedTab) {
                0 -> RebuiltHomeScreen(
                    onOpenAiStudio = { selectedTab = 1 },
                    onOpenDocuments = { docPickerLauncher.launch(arrayOf("application/pdf", "text/*", "*/*")) },
                    onOpenMagicEraser = { showMagicEraserDialog = true },
                    onOpenReminders = { selectedTab = 3 },
                    onMicClick = triggerSpeech
                )
                1 -> RebuiltAiStudioScreen(
                    uiState = uiState,
                    onInputChanged = viewModel::onInputChanged,
                    onExecuteCommand = { cmd -> viewModel.executeCommand(context, cmd) },
                    onStopAi = viewModel::stopAiGeneration,
                    onSaveAsNote = { title, content -> viewModel.saveOrUpdateNote(null, title, content, false, null) },
                    onOpenSettings = { selectedTab = 4 },
                    onOpenDocPicker = { docPickerLauncher.launch(arrayOf("application/pdf", "text/*", "*/*")) }
                )
                2 -> RebuiltLibraryScreen(
                    initialSubTab = if (initialTool == "notes") 1 else 0,
                    onOpenDocPicker = { docPickerLauncher.launch(arrayOf("application/pdf", "text/*", "*/*")) },
                    notesContent = {
                        NotesListView(
                            notes = notes,
                            onDelete = viewModel::deleteNote,
                            onSaveNote = { existing, title, content, isLocked, imagePath ->
                                viewModel.saveOrUpdateNote(existing, title, content, isLocked, imagePath)
                            },
                            onCopyImage = { uri -> viewModel.copyImageToInternalStorage(context, uri) },
                            hasNotePin = { viewModel.hasNotePin() },
                            onSetNotePin = { pin -> viewModel.setNotePin(pin) },
                            onVerifyNotePin = { pin -> viewModel.verifyNotePin(pin) }
                        )
                    }
                )
                3 -> {
                    var toolsSubTab by remember(initialTool) { mutableStateOf(if (initialTool == "alarms") 1 else 0) } // 0=Reminders, 1=Alarms, 2=AI & Photo Tools
                    Column(modifier = Modifier.fillMaxSize()) {
                        ScoutSegmented(
                            options = listOf("Reminders", "Alarms", "Photo & AI"),
                            selectedIndex = toolsSubTab,
                            onSelect = { toolsSubTab = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            when (toolsSubTab) {
                                0 -> RemindersListView(
                                    reminders = reminders,
                                    onDelete = viewModel::deleteReminder,
                                    onAddReminder = { task, triggerMillis, repeat ->
                                        viewModel.addCustomReminder(context, task, triggerMillis, repeat)
                                    }
                                )
                                1 -> AlarmsGroupView(
                                    groups = alarmGroups,
                                    alarms = alarmItems,
                                    onCreateGroup = viewModel::createAlarmGroup,
                                    onRenameGroup = viewModel::renameAlarmGroup,
                                    onToggleGroup = { group, enabled -> viewModel.toggleAlarmGroup(context, group, enabled) },
                                    onDeleteGroup = { group -> viewModel.deleteAlarmGroup(context, group) },
                                    onSaveAlarm = { existing, groupId, groupEnabled, hour, minute, label, repeatDays, isEnabled ->
                                        viewModel.saveAlarmItem(context, existing, groupId, groupEnabled, hour, minute, label, repeatDays, isEnabled)
                                    },
                                    onToggleAlarm = { alarm, groupEnabled, enabled ->
                                        viewModel.toggleAlarmItem(context, alarm, groupEnabled, enabled)
                                    },
                                    onDeleteAlarm = { alarm -> viewModel.deleteAlarmItem(context, alarm) }
                                )
                                2 -> AiHubView(
                                    onOpenMagicEraser = { showMagicEraserDialog = true },
                                    onOpenSummarizer = { docPickerLauncher.launch(arrayOf("application/pdf", "text/*", "*/*")) }
                                )
                            }
                        }
                    }
                }
                4 -> AppSettingsView(
                    uiState = uiState,
                    onSetThemeMode = viewModel::setThemeMode,
                    onSetDefaultInputMode = viewModel::setDefaultInputMode
                )
            }
        }
    }

    if (showMagicEraserDialog) {
        MagicEraserEditorDialog(onDismiss = { showMagicEraserDialog = false })
    }

    activeDocumentUri?.let { docUri ->
        DocumentStudioDialog(
            documentUri = docUri,
            onSaveAsNote = { title, content ->
                viewModel.saveOrUpdateNote(null, title, content, false, null)
            },
            onDismiss = { activeDocumentUri = null }
        )
    }
}

@Composable
fun CommandView(
    uiState: AssistantUiState,
    isDefaultAssistant: Boolean,
    onSetDefaultAssistant: () -> Unit,
    onInputChanged: (String) -> Unit,
    onExecute: () -> Unit,
    onMicClick: () -> Unit,
    onStopAi: () -> Unit,
    onNavigateTab: (Int) -> Unit,
    onOpenMagicEraser: () -> Unit,
    onOpenSummarizer: () -> Unit,
    upcomingReminders: List<ReminderEntity> = emptyList()
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
            val greeting = when {
                hour < 12 -> "Good morning."
                hour < 17 -> "Good afternoon."
                else -> "Good evening."
            }
            com.pocketcore.assistant.ui.components.ScoutScreenHeader(
                title = greeting,
                subtitle = "Scout — Quiet Intelligence"
            )
        }
        if (!isDefaultAssistant) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Assistant,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Make Scout your default assistant",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                "Trigger offline voice with long-press or gestures",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = onSetDefaultAssistant,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Set Default", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        item {
            // Material You Pill Search / Command Bar
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 6.dp).size(20.dp)
                    )
                    TextField(
                        value = uiState.inputText,
                        onValueChange = onInputChanged,
                        placeholder = { Text("Ask Scout or type a command...", color = MaterialTheme.colorScheme.outline, fontSize = 14.sp) },
                        modifier = Modifier.weight(1f),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        singleLine = true
                    )

                    Surface(
                        onClick = onMicClick,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = "Voice Input",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (uiState.inputText.isNotBlank()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = onExecute,
                            enabled = !uiState.isExecuting
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Execute Command",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Reference 3x2 Quick Actions Grid
            Text(
                "Quick Actions",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickActionTile(Icons.Default.AutoAwesome, "AI Studio", Modifier.weight(1f)) { onNavigateTab(1) }
                    QuickActionTile(Icons.Default.Description, "Document\nStudio", Modifier.weight(1f)) { onOpenSummarizer() }
                    QuickActionTile(Icons.AutoMirrored.Filled.Notes, "Notes", Modifier.weight(1f)) { onNavigateTab(4) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickActionTile(Icons.Default.Notifications, "Reminders", Modifier.weight(1f)) { onNavigateTab(2) }
                    QuickActionTile(Icons.Default.AutoFixHigh, "Magic Eraser", Modifier.weight(1f)) { onOpenMagicEraser() }
                    QuickActionTile(Icons.Default.Settings, "Settings", Modifier.weight(1f)) { onNavigateTab(5) }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("Your offline AI assistant", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("No internet required", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            // Local AI Streaming Response Card
            AnimatedVisibility(visible = uiState.isAiGenerating || uiState.aiStreamingText.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (uiState.isAiGenerating) "Scout AI (Thinking...)" else "Scout AI (Offline)",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            if (uiState.isAiGenerating) {
                                TextButton(onClick = onStopAi) {
                                    Text("Stop", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Text(
                            text = uiState.aiStreamingText.ifEmpty { "Loading model into RAM..." },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }

        item {
            // Execution feedback / result
            AnimatedVisibility(visible = uiState.lastResult != null) {
                uiState.lastResult?.let { result ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (result.success) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (result.success) Icons.Default.CheckCircle else Icons.Default.Error,
                                contentDescription = null,
                                tint = if (result.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(
                                text = result.feedbackMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (result.success) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        item {
            if (upcomingReminders.isNotEmpty()) {
                val sdf = remember { SimpleDateFormat("EEE, MMM dd • hh:mm a", Locale.getDefault()) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Upcoming Reminders",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                    upcomingReminders.forEach { rem ->
                        Surface(
                            onClick = { onNavigateTab(2) },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rem.displayDescription, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(sdf.format(Date(rem.triggerTimeMillis)), fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
                                }
                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QuickActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier.height(92.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2
            )
        }
    }
}

@Composable
fun ExampleItem(title: String, example: String) {
    Column {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        Text(example, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun RemindersListView(
    reminders: List<ReminderEntity>,
    onDelete: (ReminderEntity) -> Unit,
    onAddReminder: (task: String, triggerMillis: Long, repeatInterval: String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(0) } // 0 = Upcoming, 1 = Completed

    val filteredReminders = remember(reminders, searchQuery, selectedFilter) {
        val byStatus = if (selectedFilter == 0) {
            reminders.filter { !it.isCompleted }
        } else {
            reminders.filter { it.isCompleted }
        }
        if (searchQuery.isBlank()) byStatus
        else byStatus.filter { it.displayDescription.contains(searchQuery, ignoreCase = true) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ScoutSegmented(
                options = listOf("Upcoming", "Completed"),
                selectedIndex = selectedFilter,
                onSelect = { selectedFilter = it },
                modifier = Modifier.fillMaxWidth()
            )
        // Search bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search reminders...", fontSize = 14.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.outline) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear", tint = MaterialTheme.colorScheme.outline)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            singleLine = true
        )

        if (filteredReminders.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(48.dp))
                    Text(
                        if (searchQuery.isEmpty()) "No active reminders scheduled." else "No reminders matching \"$searchQuery\"",
                        color = MaterialTheme.colorScheme.outline
                    )
                    Text("Say: \"Remind me to [task] at [time]\"", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                }
            }
        } else {
            val sdf = remember { SimpleDateFormat("EEE, MMM dd • hh:mm a", Locale.getDefault()) }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredReminders, key = { it.id }) { reminder ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(reminder.displayDescription, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    if (reminder.repeatInterval != "NONE") {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                reminder.repeatInterval.lowercase(),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    sdf.format(Date(reminder.triggerTimeMillis)),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            IconButton(onClick = { onDelete(reminder) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Default.Add, contentDescription = "Add Reminder")
        }
    }

    if (showAddDialog) {
        AddReminderDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { task, triggerMillis, repeat ->
                onAddReminder(task, triggerMillis, repeat)
                showAddDialog = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddReminderDialog(
    onDismiss: () -> Unit,
    onConfirm: (task: String, triggerMillis: Long, repeatInterval: String) -> Unit
) {
    val context = LocalContext.current
    var task by remember { mutableStateOf("") }
    val calendar = remember { Calendar.getInstance().apply { add(Calendar.MINUTE, 15) } }
    var selectedMillis by remember { mutableStateOf(calendar.timeInMillis) }
    var repeatInterval by remember { mutableStateOf("NONE") }
    val sdf = remember { SimpleDateFormat("EEE, MMM dd • hh:mm a", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("New Reminder", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            OutlinedTextField(
                value = task,
                onValueChange = { task = it },
                label = { Text("What should I remind you?") },
                placeholder = { Text("e.g., Call Mom") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

                Text(
                    "When: ${sdf.format(Date(selectedMillis))}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = selectedMillis }
                            android.app.DatePickerDialog(
                                context,
                                { _, y, m, d ->
                                    cal.set(y, m, d)
                                    selectedMillis = cal.timeInMillis
                                },
                                cal.get(Calendar.YEAR),
                                cal.get(Calendar.MONTH),
                                cal.get(Calendar.DAY_OF_MONTH)
                            ).show()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Pick Date", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = selectedMillis }
                            android.app.TimePickerDialog(
                                context,
                                { _, h, min ->
                                    cal.set(Calendar.HOUR_OF_DAY, h)
                                    cal.set(Calendar.MINUTE, min)
                                    cal.set(Calendar.SECOND, 0)
                                    selectedMillis = cal.timeInMillis
                                },
                                cal.get(Calendar.HOUR_OF_DAY),
                                cal.get(Calendar.MINUTE),
                                false
                            ).show()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Pick Time", fontSize = 12.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("+2m" to 2, "+15m" to 15, "+1h" to 60).forEach { (label, mins) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                selectedMillis = System.currentTimeMillis() + mins * 60_000L
                            },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Repeat", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("NONE" to "Once", "DAILY" to "Daily", "WEEKLY" to "Weekly").forEach { (value, label) ->
                        FilterChip(
                            selected = repeatInterval == value,
                            onClick = { repeatInterval = value },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("Cancel")
                }
                ScoutPrimaryButton(
                    text = "Save",
                    onClick = { onConfirm(task, selectedMillis, repeatInterval) },
                    enabled = task.isNotBlank(),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun NotesListView(
    notes: List<NoteEntity>,
    onDelete: (NoteEntity) -> Unit,
    onSaveNote: (existing: NoteEntity?, title: String, content: String, isLocked: Boolean, imagePath: String?) -> Unit,
    onCopyImage: (android.net.Uri) -> String?,
    hasNotePin: () -> Boolean,
    onSetNotePin: (String) -> Unit,
    onVerifyNotePin: (String) -> Boolean
) {
    var searchQuery by remember { mutableStateOf("") }
    var editingNote by remember { mutableStateOf<NoteEntity?>(null) }
    var showEditorDialog by remember { mutableStateOf(false) }
    var pendingUnlockNote by remember { mutableStateOf<NoteEntity?>(null) }
    var pendingDeleteNote by remember { mutableStateOf<NoteEntity?>(null) }
    var unlockedNoteIds by remember { mutableStateOf(setOf<Long>()) }

    val filteredNotes = remember(notes, searchQuery) {
        if (searchQuery.isBlank()) notes
        else notes.filter {
            (!it.isLocked || unlockedNoteIds.contains(it.id)) &&
                (it.displayContent.contains(searchQuery, ignoreCase = true) ||
                 it.displayTitle.contains(searchQuery, ignoreCase = true))
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search notes...", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                singleLine = true
            )

            if (filteredNotes.isEmpty()) {
                ScoutEmptyState(
                    icon = Icons.AutoMirrored.Filled.Notes,
                    title = if (searchQuery.isEmpty()) "No offline notes yet" else "No matching notes",
                    subtitle = if (searchQuery.isEmpty()) "Tap + or say \"Note [your text]\"." else "Try a different search term."
                )
            } else {
                val sdf = remember { SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.getDefault()) }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(filteredNotes, key = { it.id }) { note ->
                        val isUnlocked = !note.isLocked || unlockedNoteIds.contains(note.id)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isUnlocked) {
                                        editingNote = note
                                        showEditorDialog = true
                                    } else {
                                        pendingUnlockNote = note
                                    }
                                }
                                .padding(vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    if (!isUnlocked) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(
                                                Icons.Default.Lock,
                                                contentDescription = "Locked",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                if (note.displayTitle.isNotBlank()) note.displayTitle else "Locked Note",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onBackground
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            "Tap to unlock with PIN",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = if (note.displayTitle.isNotBlank()) note.displayTitle else "Untitled",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onBackground,
                                                modifier = Modifier.weight(1f, fill = false),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (note.isLocked) {
                                                Icon(
                                                    Icons.Default.LockOpen,
                                                    contentDescription = "Unlocked",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                            if (note.imagePath != null) {
                                                Icon(
                                                    Icons.Default.Image,
                                                    contentDescription = "Has attachment",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                        if (note.displayContent.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                note.displayContent,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        sdf.format(Date(note.timestamp)),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = {
                                    if (note.isLocked) {
                                        pendingDeleteNote = note
                                    } else {
                                        onDelete(note)
                                    }
                                }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                editingNote = null
                showEditorDialog = true
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Default.Add, contentDescription = "Add Note")
        }
    }

    if (showEditorDialog) {
        NoteFullScreenDialog(
            existingNote = editingNote,
            hasNotePin = hasNotePin,
            onSetNotePin = onSetNotePin,
            onCopyImage = onCopyImage,
            onDismiss = { showEditorDialog = false },
            onDelete = { noteToDelete ->
                showEditorDialog = false
                if (noteToDelete.isLocked) {
                    pendingDeleteNote = noteToDelete
                } else {
                    onDelete(noteToDelete)
                }
            },
            onSave = { title, content, isLocked, imagePath ->
                onSaveNote(editingNote, title, content, isLocked, imagePath)
                showEditorDialog = false
            }
        )
    }

    pendingUnlockNote?.let { lockedNote ->
        PinLockDialog(
            isSettingNewPin = false,
            onDismiss = { pendingUnlockNote = null },
            onConfirmPin = { enteredPin ->
                if (onVerifyNotePin(enteredPin)) {
                    unlockedNoteIds = unlockedNoteIds + lockedNote.id
                    editingNote = lockedNote
                    pendingUnlockNote = null
                    showEditorDialog = true
                    true
                } else {
                    false
                }
            }
        )
    }

    pendingDeleteNote?.let { lockedNote ->
        PinLockDialog(
            isSettingNewPin = false,
            customTitle = "Verify PIN to Delete",
            customSubtitle = "This note is locked. Enter your 4-digit PIN to delete it.",
            onDismiss = { pendingDeleteNote = null },
            onConfirmPin = { enteredPin ->
                if (onVerifyNotePin(enteredPin)) {
                    onDelete(lockedNote)
                    pendingDeleteNote = null
                    true
                } else {
                    false
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteFullScreenDialog(
    existingNote: NoteEntity?,
    hasNotePin: () -> Boolean,
    onSetNotePin: (String) -> Unit,
    onCopyImage: (android.net.Uri) -> String?,
    onDismiss: () -> Unit,
    onDelete: (NoteEntity) -> Unit,
    onSave: (title: String, content: String, isLocked: Boolean, imagePath: String?) -> Unit
) {
    var title by remember { mutableStateOf(existingNote?.displayTitle ?: "") }
    var content by remember { mutableStateOf(existingNote?.displayContent ?: "") }
    var isLocked by remember { mutableStateOf(existingNote?.isLocked ?: false) }
    var imagePath by remember { mutableStateOf(existingNote?.imagePath) }
    var showCreatePinDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val aiScope = rememberCoroutineScope()
    var aiOutput by remember { mutableStateOf("") }
    var isAiRunning by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }

    fun runNoteAi(instruction: String) {
        if (content.isBlank()) return
        aiOutput = ""
        aiError = null
        isAiRunning = true
        com.pocketcore.assistant.core.llm.LocalLlmManager.generateStream(
            context = context,
            prompt = "$instruction\n\n$content\n\nResult:",
            scope = aiScope,
            onPartial = { token -> aiOutput += token },
            onComplete = { isAiRunning = false },
            onError = { err ->
                isAiRunning = false
                aiError = err
            }
        )
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val savedPath = onCopyImage(uri)
            if (savedPath != null) {
                imagePath = savedPath
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Text(
                            if (existingNote == null) "New Note" else "Note",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp
                        )
                    },
                    actions = {
                        IconButton(onClick = { imagePicker.launch("image/*") }) {
                            Icon(Icons.Default.Image, contentDescription = "Attach Picture")
                        }
                        IconButton(onClick = {
                            if (!isLocked && !hasNotePin()) {
                                showCreatePinDialog = true
                            } else {
                                isLocked = !isLocked
                            }
                        }) {
                            Icon(
                                imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = if (isLocked) "Locked" else "Unlocked",
                                tint = if (isLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (existingNote != null) {
                            IconButton(onClick = { onDelete(existingNote) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        TextButton(
                            onClick = { onSave(title, content, isLocked, imagePath) },
                            enabled = content.isNotBlank() || title.isNotBlank() || imagePath != null
                        ) {
                            Text("Save", fontWeight = FontWeight.Bold)
                        }
                    }
                )
            }
        ) { paddingValues ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (existingNote != null) {
                    item {
                        val sdf = remember { SimpleDateFormat("EEE, MMM dd, yyyy • hh:mm a", Locale.getDefault()) }
                        Text(
                            "Edited ${sdf.format(Date(existingNote.timestamp))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
                item {
                    TextField(
                        value = title,
                        onValueChange = { title = it },
                        placeholder = { Text("Title", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.outline) },
                        textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth(),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        singleLine = true
                    )
                }
                imagePath?.let { path ->
                    val bitmap = android.graphics.BitmapFactory.decodeFile(path)
                    if (bitmap != null) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                androidx.compose.foundation.Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "Note image",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 180.dp, max = 360.dp)
                                        .clip(RoundedCornerShape(16.dp)),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                )
                                IconButton(
                                    onClick = { imagePath = null },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), CircleShape)
                                        .size(32.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Remove image", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
                if (content.isNotBlank()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ScoutChip(
                                text = "Summarize",
                                onClick = { runNoteAi("Summarize this note into 3 concise bullet points:") }
                            )
                            ScoutChip(
                                text = "To-Do List",
                                onClick = { runNoteAi("Turn this note into a clean checklist of action items:") }
                            )
                            ScoutChip(
                                text = "Polish",
                                onClick = { runNoteAi("Rewrite and polish this note clearly:") }
                            )
                        }
                    }
                }
                if (isAiRunning || aiOutput.isNotEmpty() || aiError != null) {
                    item {
                        ScoutResultBlock(
                            label = if (isAiRunning) "Scout AI (Working...)" else "Scout AI Result",
                            isError = aiError != null
                        ) {
                            Text(
                                text = aiError ?: aiOutput.ifEmpty { "Loading model..." },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (!isAiRunning && aiOutput.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ScoutPrimaryButton(
                                        text = "Apply to Note",
                                        onClick = {
                                            content = aiOutput.trim()
                                            aiOutput = ""
                                        }
                                    )
                                    TextButton(onClick = { aiOutput = ""; aiError = null }) {
                                        Text("Dismiss", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    TextField(
                        value = content,
                        onValueChange = { content = it },
                        placeholder = { Text("Start writing...", color = MaterialTheme.colorScheme.outline) },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 300.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                }
            }
        }
    }

    if (showCreatePinDialog) {
        PinLockDialog(
            isSettingNewPin = true,
            onDismiss = { showCreatePinDialog = false },
            onConfirmPin = { newPin ->
                onSetNotePin(newPin)
                isLocked = true
                showCreatePinDialog = false
                true
            }
        )
    }
}

@Composable
fun PinLockDialog(
    isSettingNewPin: Boolean,
    customTitle: String? = null,
    customSubtitle: String? = null,
    onDismiss: () -> Unit,
    onConfirmPin: (String) -> Boolean
) {
    var pin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                customTitle ?: if (isSettingNewPin) "Set 4-Digit Note PIN" else "Enter Note PIN",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    customSubtitle ?: if (isSettingNewPin) "Create a 4-digit PIN to protect locked notes."
                    else "This note is locked. Enter your 4-digit PIN to view it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) { pin = it; errorText = null } },
                    label = { Text("4-digit PIN") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                errorText?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (pin.length == 4) {
                        val ok = onConfirmPin(pin)
                        if (!ok) errorText = "Incorrect PIN. Try again."
                    }
                },
                enabled = pin.length == 4
            ) {
                Text(if (isSettingNewPin) "Set PIN" else "Unlock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun AppSettingsView(
    uiState: AssistantUiState,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDefaultInputMode: (DefaultInputMode) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val modules = FeatureRegistry.getAllModules()

    // Dialog States for modular settings
    var showThemeDialog by remember { mutableStateOf(false) }
    var showInputModeDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showModulesDialog by remember { mutableStateOf(false) }
    var showLocalAiDialog by remember { mutableStateOf(false) }
    var showImageCleanerDialog by remember { mutableStateOf(false) }
    var showDocSummarizerDialog by remember { mutableStateOf(false) }
    var docSummaryText by remember { mutableStateOf("") }
    var isDocSummarizing by remember { mutableStateOf(false) }
    var currentModelName by remember { mutableStateOf(com.pocketcore.assistant.core.llm.LocalLlmManager.getModelName(context)) }
    var isImportingModel by remember { mutableStateOf(false) }

    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            showDocSummarizerDialog = true
            docSummaryText = ""
            isDocSummarizing = true
            coroutineScope.launch {
                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                            it.readText().take(4000)
                        } ?: ""
                    } catch (_: Exception) { "" }
                }
                if (text.isBlank()) {
                    isDocSummarizing = false
                    docSummaryText = "Could not read text from this file."
                } else {
                    com.pocketcore.assistant.core.llm.LocalLlmManager.generateStream(
                        context = context,
                        prompt = "Summarize this document into key bullet points:\n\n$text\n\nSummary:",
                        scope = coroutineScope,
                        onPartial = { token -> docSummaryText += token },
                        onComplete = { isDocSummarizing = false },
                        onError = { err ->
                            isDocSummarizing = false
                            docSummaryText = err
                        }
                    )
                }
            }
        }
    }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isImportingModel = true
            coroutineScope.launch {
                val res = com.pocketcore.assistant.core.llm.LocalLlmManager.importModelFromUri(
                    context = context,
                    uri = uri,
                    displayName = "scout_local_model.task"
                )
                isImportingModel = false
                res.onSuccess {
                    currentModelName = com.pocketcore.assistant.core.llm.LocalLlmManager.getModelName(context)
                    Toast.makeText(context, "Offline AI model imported!", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Failed to import model: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // Export launcher using SAF
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val json = com.pocketcore.assistant.data.backup.BackupHelper.exportDataToJson(context)
                val success = com.pocketcore.assistant.data.backup.BackupHelper.writeExportToUri(context, uri, json)
                if (success) {
                    Toast.makeText(context, "Backup exported successfully!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Failed to save backup file.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Import launcher using SAF
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val result = com.pocketcore.assistant.data.backup.BackupHelper.importDataFromUri(context, uri)
                result.onSuccess { (notesCount, remindersCount) ->
                    Toast.makeText(context, "Restored $notesCount notes & $remindersCount reminders!", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(context, "Error importing backup: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text("Scout", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                        Text("Quiet Intelligence", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("v1.4.0-llm", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            ScoutSectionLabel("APP PREFERENCES")
        }

        // Inline Theme Segmented Control
        item {
            val themeOptions = listOf(ThemeMode.SYSTEM to "System", ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light")
            val themeIdx = themeOptions.indexOfFirst { it.first == uiState.themeMode }.coerceAtLeast(0)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Appearance & Theme", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                ScoutSegmented(
                    options = themeOptions.map { it.second },
                    selectedIndex = themeIdx,
                    onSelect = { onSetThemeMode(themeOptions[it].first) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Inline Assistant Trigger Input Segmented Control
        item {
            val inputOptions = listOf(DefaultInputMode.VOICE to "Voice", DefaultInputMode.KEYBOARD to "Keyboard")
            val inputIdx = inputOptions.indexOfFirst { it.first == uiState.defaultInputMode }.coerceAtLeast(0)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Assistant Trigger Input", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                ScoutSegmented(
                    options = inputOptions.map { it.second },
                    selectedIndex = inputIdx,
                    onSelect = { onSetDefaultInputMode(inputOptions[it].first) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Tile 3: Data Backup & Restore
        item {
            ScoutActionRow(
                icon = Icons.Default.Save,
                title = "Backup & Restore",
                subtitle = "Export or restore JSON",
                onClick = { showBackupDialog = true }
            )
        }

        // Tile 4: Modules & Plugins Management
        item {
            val enabledCount = modules.count { FeatureRegistry.isModuleEnabled(it.id) }
            ScoutActionRow(
                icon = Icons.Default.Tune,
                title = "Installed Modules",
                subtitle = "$enabledCount of ${modules.size} enabled",
                onClick = { showModulesDialog = true }
            )
        }

        item {
            ScoutSectionLabel("AI & DEVICE")
        }

        // Inline AI Performance Profile Segmented Control
        item {
            var currentProfile by remember {
                mutableStateOf(com.pocketcore.assistant.core.ai.AiResourceCoordinator.getSelectedProfile(context))
            }
            val profiles = currentProfile.javaClass.enumConstants!!.toList()
            val profileIdx = profiles.indexOf(currentProfile).coerceAtLeast(0)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AI Performance Profile", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                ScoutSegmented(
                    options = profiles.map { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
                    selectedIndex = profileIdx,
                    onSelect = { idx ->
                        val chosen = profiles[idx]
                        com.pocketcore.assistant.core.ai.AiResourceCoordinator.setSelectedProfile(context, chosen)
                        currentProfile = chosen
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Current: ${currentProfile.name} · ${com.pocketcore.assistant.core.ai.AiResourceCoordinator.getAvailableRamMb(context)} MB free",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            ScoutActionRow(
                icon = Icons.Default.AutoAwesome,
                title = "Local AI Model",
                subtitle = "Import · unload · remove · test",
                onClick = { showLocalAiDialog = true }
            )
        }

        // Tile 5: About & Privacy Information
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Air-Gapped & Offline", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    Text(
                        "Scout declares 0 internet permissions. All data, speech recognition, and encryption keys never leave your phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }

    // Dialog 1: Theme Selection Dialog
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Select Theme", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        val isSelected = uiState.themeMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSetThemeMode(mode)
                                    showThemeDialog = false
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    onSetThemeMode(mode)
                                    showThemeDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "System Default"
                                        ThemeMode.DARK -> "Dark Theme"
                                        ThemeMode.LIGHT -> "Light Theme"
                                    },
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "Automatically adjust with device settings"
                                        ThemeMode.DARK -> "Deep dark palette saving OLED battery"
                                        ThemeMode.LIGHT -> "Clean, high-contrast light theme"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    // Dialog 2: Assistant Trigger Input Mode Dialog
    if (showInputModeDialog) {
        AlertDialog(
            onDismissRequest = { showInputModeDialog = false },
            title = { Text("Assistant Trigger Input", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Choose what opens first when Scout is invoked via physical gesture, power key, or Quick Settings:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )

                    DefaultInputMode.entries.forEach { mode ->
                        val isSelected = uiState.defaultInputMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSetDefaultInputMode(mode)
                                    showInputModeDialog = false
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    onSetDefaultInputMode(mode)
                                    showInputModeDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    when (mode) {
                                        DefaultInputMode.VOICE -> "Voice Recognition"
                                        DefaultInputMode.KEYBOARD -> "Keyboard Input"
                                    },
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                                Text(
                                    when (mode) {
                                        DefaultInputMode.VOICE -> "Immediately prompts offline voice listening"
                                        DefaultInputMode.KEYBOARD -> "Pulls up keyboard for quiet, direct typing"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInputModeDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    // Dialog 3: Backup & Restore Dialog
    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            title = { Text("Backup & Restore Data", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        "Safely save your offline notes and scheduled reminders to your device storage before updating or migrating.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )

                    FilledTonalButton(
                        onClick = {
                            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                            exportLauncher.launch("scout_backup_$timeStamp.json")
                            showBackupDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export JSON Backup")
                    }

                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(arrayOf("application/json", "text/*"))
                            showBackupDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Restore from JSON Backup")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBackupDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    // Dialog 4: Modules & Plugins Management Dialog
    if (showModulesDialog) {
        AlertDialog(
            onDismissRequest = { showModulesDialog = false },
            title = { Text("Installed Modules", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Toggle individual offline plugins on or off without restarting the app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(modules, key = { it.id }) { module ->
                            var isEnabled by remember { mutableStateOf(FeatureRegistry.isModuleEnabled(module.id)) }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(module.displayName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text(module.description, fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
                                    }
                                    Switch(
                                        checked = isEnabled,
                                        onCheckedChange = {
                                            isEnabled = it
                                            FeatureRegistry.setModuleEnabled(module.id, it)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showModulesDialog = false }) {
                    Text("Done")
                }
            }
        )
    }

    // Dialog 5: Local AI Model Settings Dialog
    if (showLocalAiDialog) {
        var aiFallbackEnabled by remember {
            mutableStateOf(com.pocketcore.assistant.core.llm.LocalLlmManager.isAiFallbackEnabled(context))
        }
        AlertDialog(
            onDismissRequest = { showLocalAiDialog = false },
            title = { Text("Local AI Model (Offline)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Preferred: Gemma-3-1B-IT (INT4 .task) for 3-4 GB RAM devices. Any compatible MediaPipe .task model also works. Auto-unloads after 2 mins idle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("AI Fallback in Command", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Answer general questions when no command matches", fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
                        }
                        Switch(
                            checked = aiFallbackEnabled,
                            onCheckedChange = {
                                aiFallbackEnabled = it
                                com.pocketcore.assistant.core.llm.LocalLlmManager.setAiFallbackEnabled(context, it)
                            }
                        )
                    }

                    FilledTonalButton(
                        onClick = {
                            modelPickerLauncher.launch(arrayOf("*/*"))
                            showLocalAiDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (currentModelName == null) "Select .task Model File" else "Replace .task Model")
                    }

                    if (currentModelName != null) {
                        OutlinedButton(
                            onClick = {
                                com.pocketcore.assistant.core.llm.LocalLlmManager.unloadModel()
                                Toast.makeText(context, "Model unloaded from RAM", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Unload from RAM Now")
                        }
                        TextButton(
                            onClick = {
                                com.pocketcore.assistant.core.llm.LocalLlmManager.removeModel(context)
                                currentModelName = null
                                showLocalAiDialog = false
                                Toast.makeText(context, "Model removed", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Remove Model File", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLocalAiDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    // Dialog 6: Offline Image Cleaner Dialog
    if (showImageCleanerDialog) {
        var cleanableImages by remember { mutableStateOf<List<com.pocketcore.assistant.core.cleaner.CleanableImage>>(emptyList()) }
        var selectedIds by remember { mutableStateOf(setOf<Long>()) }
        var isScanning by remember { mutableStateOf(true) }

        val permLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                coroutineScope.launch {
                    isScanning = true
                    cleanableImages = com.pocketcore.assistant.core.cleaner.ImageCleanerHelper.scanClutterImages(context)
                    isScanning = false
                }
            } else {
                isScanning = false
            }
        }

        LaunchedEffect(Unit) {
            val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                android.Manifest.permission.READ_MEDIA_IMAGES
            } else {
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            }
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, perm) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                cleanableImages = com.pocketcore.assistant.core.cleaner.ImageCleanerHelper.scanClutterImages(context)
                isScanning = false
            } else {
                permLauncher.launch(perm)
            }
        }

        AlertDialog(
            onDismissRequest = { showImageCleanerDialog = false },
            title = { Text("Offline Image Cleaner", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isScanning) {
                        Text("Scanning local gallery...", style = MaterialTheme.typography.bodySmall)
                    } else if (cleanableImages.isEmpty()) {
                        Text("No screenshots, duplicates, or large clutter images found.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(
                            "Found ${cleanableImages.size} items. Select to delete:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(cleanableImages, key = { it.id }) { img ->
                                val checked = selectedIds.contains(img.id)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedIds = if (checked) selectedIds - img.id else selectedIds + img.id
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = {
                                            selectedIds = if (checked) selectedIds - img.id else selectedIds + img.id
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(img.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        Text(img.reason, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (selectedIds.isNotEmpty()) {
                    Button(onClick = {
                        coroutineScope.launch {
                            var deleted = 0
                            cleanableImages.filter { selectedIds.contains(it.id) }.forEach { img ->
                                try {
                                    if (context.contentResolver.delete(img.uri, null, null) > 0) deleted++
                                } catch (_: Exception) {}
                            }
                            cleanableImages = cleanableImages.filterNot { selectedIds.contains(it.id) }
                            selectedIds = emptySet()
                            Toast.makeText(context, "Deleted $deleted image(s)", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Text("Delete (${selectedIds.size})")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showImageCleanerDialog = false }) { Text("Close") }
            }
        )
    }

    // Dialog 7: Document Summarizer Dialog
    if (showDocSummarizerDialog) {
        AlertDialog(
            onDismissRequest = {
                com.pocketcore.assistant.core.llm.LocalLlmManager.stopGeneration()
                showDocSummarizerDialog = false
            },
            title = { Text("Document Summary", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.heightIn(max = 360.dp)) {
                    Text(
                        if (isDocSummarizing && docSummaryText.isEmpty()) "Reading & summarizing offline..."
                        else docSummaryText,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    com.pocketcore.assistant.core.llm.LocalLlmManager.stopGeneration()
                    showDocSummarizerDialog = false
                }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
fun SettingsNavigationTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun AlarmsGroupView(
    groups: List<com.pocketcore.assistant.data.entity.AlarmGroupEntity>,
    alarms: List<com.pocketcore.assistant.data.entity.AlarmItemEntity>,
    onCreateGroup: (String) -> Unit,
    onRenameGroup: (com.pocketcore.assistant.data.entity.AlarmGroupEntity, String) -> Unit,
    onToggleGroup: (com.pocketcore.assistant.data.entity.AlarmGroupEntity, Boolean) -> Unit,
    onDeleteGroup: (com.pocketcore.assistant.data.entity.AlarmGroupEntity) -> Unit,
    onSaveAlarm: (
        existing: com.pocketcore.assistant.data.entity.AlarmItemEntity?,
        groupId: Long?,
        groupEnabled: Boolean,
        hour: Int,
        minute: Int,
        label: String,
        repeatDays: String,
        isEnabled: Boolean
    ) -> Unit,
    onToggleAlarm: (com.pocketcore.assistant.data.entity.AlarmItemEntity, Boolean, Boolean) -> Unit,
    onDeleteAlarm: (com.pocketcore.assistant.data.entity.AlarmItemEntity) -> Unit
) {
    var showGroupDialog by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<com.pocketcore.assistant.data.entity.AlarmGroupEntity?>(null) }
    var showAlarmDialog by remember { mutableStateOf(false) }
    var targetGroupForAlarm by remember { mutableStateOf<com.pocketcore.assistant.data.entity.AlarmGroupEntity?>(null) }
    var editingAlarm by remember { mutableStateOf<com.pocketcore.assistant.data.entity.AlarmItemEntity?>(null) }

    val standaloneAlarms = remember(alarms) { alarms.filter { it.groupId == null } }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Alarms",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedButton(
                    onClick = {
                        editingGroup = null
                        showGroupDialog = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New Group", fontSize = 12.sp)
                }
            }

            if (standaloneAlarms.isEmpty() && groups.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(48.dp))
                        Text("No alarms set.", color = MaterialTheme.colorScheme.outline)
                        Text("Tap + to set an alarm, or create a group", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 80.dp)
                ) {
                    items(standaloneAlarms, key = { "alarm_${it.id}" }) { alarm ->
                        val timeFormatted = remember(alarm.hour, alarm.minute) {
                            val cal = Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, alarm.hour)
                                set(Calendar.MINUTE, alarm.minute)
                            }
                            SimpleDateFormat("hh:mm a", Locale.getDefault()).format(cal.time)
                        }
                        val daysText = remember(alarm.repeatDays) {
                            if (alarm.repeatDays.isBlank()) "Once"
                            else {
                                val names = mapOf(1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 7 to "Sun")
                                alarm.repeatDays.split(",").mapNotNull { names[it.trim().toIntOrNull()] }.joinToString(", ")
                            }
                        }
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    targetGroupForAlarm = null
                                    editingAlarm = alarm
                                    showAlarmDialog = true
                                },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(timeFormatted, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                                    Text(
                                        buildString {
                                            if (alarm.label.isNotBlank()) append("${alarm.label} • ")
                                            append(daysText)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                IconButton(onClick = { onDeleteAlarm(alarm) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Alarm", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                }
                                Switch(
                                    checked = alarm.isEnabled,
                                    onCheckedChange = { onToggleAlarm(alarm, true, it) }
                                )
                            }
                        }
                    }

                    items(groups, key = { "group_${it.id}" }) { group ->
                    val groupAlarms = remember(alarms, group.id) { alarms.filter { it.groupId == group.id } }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(group.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                    Text(
                                        "${groupAlarms.size} alarm${if (groupAlarms.size == 1) "" else "s"} • ${if (group.isEnabled) "Active" else "Paused"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                IconButton(onClick = {
                                    editingGroup = group
                                    showGroupDialog = true
                                }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Rename Group", modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { onDeleteGroup(group) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Group", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                }
                                Switch(
                                    checked = group.isEnabled,
                                    onCheckedChange = { onToggleGroup(group, it) }
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))

                            if (groupAlarms.isEmpty()) {
                                Text(
                                    "No alarms in this group yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            } else {
                                groupAlarms.forEach { alarm ->
                                    val timeFormatted = remember(alarm.hour, alarm.minute) {
                                        val cal = Calendar.getInstance().apply {
                                            set(Calendar.HOUR_OF_DAY, alarm.hour)
                                            set(Calendar.MINUTE, alarm.minute)
                                        }
                                        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(cal.time)
                                    }
                                    val daysText = remember(alarm.repeatDays) {
                                        if (alarm.repeatDays.isBlank()) "Once"
                                        else {
                                            val names = mapOf(1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 7 to "Sun")
                                            alarm.repeatDays.split(",").mapNotNull { names[it.trim().toIntOrNull()] }.joinToString(", ")
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                targetGroupForAlarm = group
                                                editingAlarm = alarm
                                                showAlarmDialog = true
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(timeFormatted, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                                Text(
                                                    buildString {
                                                        if (alarm.label.isNotBlank()) append("${alarm.label} • ")
                                                        append(daysText)
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.outline
                                                )
                                            }
                                            IconButton(onClick = { onDeleteAlarm(alarm) }) {
                                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Alarm", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                            }
                                            Switch(
                                                checked = alarm.isEnabled,
                                                onCheckedChange = { onToggleAlarm(alarm, group.isEnabled, it) }
                                            )
                                        }
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    targetGroupForAlarm = group
                                    editingAlarm = null
                                    showAlarmDialog = true
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Alarm to ${group.name}")
                            }
                        }
                    }
                }
            }
        }
        }

        FloatingActionButton(
            onClick = {
                targetGroupForAlarm = null
                editingAlarm = null
                showAlarmDialog = true
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Default.Add, contentDescription = "Add Alarm")
        }
    }

    if (showGroupDialog) {
        var groupName by remember(editingGroup) { mutableStateOf(editingGroup?.name ?: "") }
        AlertDialog(
            onDismissRequest = { showGroupDialog = false },
            title = { Text(if (editingGroup == null) "New Alarm Group" else "Rename Group", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text("Group Name") },
                    placeholder = { Text("e.g., Work, Gym, Weekend") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val existing = editingGroup
                        if (existing == null) onCreateGroup(groupName)
                        else onRenameGroup(existing, groupName)
                        showGroupDialog = false
                    },
                    enabled = groupName.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showGroupDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showAlarmDialog) {
        val group = targetGroupForAlarm
        AlarmEditorDialog(
            existing = editingAlarm,
            groupName = group?.name,
            onDismiss = {
                showAlarmDialog = false
                targetGroupForAlarm = null
                editingAlarm = null
            },
            onSave = { hour, minute, label, repeatDays ->
                onSaveAlarm(
                    editingAlarm,
                    group?.id,
                    group?.isEnabled ?: true,
                    hour,
                    minute,
                    label,
                    repeatDays,
                    editingAlarm?.isEnabled ?: true
                )
                showAlarmDialog = false
                targetGroupForAlarm = null
                editingAlarm = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditorDialog(
    existing: com.pocketcore.assistant.data.entity.AlarmItemEntity?,
    groupName: String?,
    onDismiss: () -> Unit,
    onSave: (hour: Int, minute: Int, label: String, repeatDays: String) -> Unit
) {
    val context = LocalContext.current
    var hour by remember { mutableStateOf(existing?.hour ?: 7) }
    var minute by remember { mutableStateOf(existing?.minute ?: 0) }
    var label by remember { mutableStateOf(existing?.label ?: "") }
    var selectedDays by remember {
        mutableStateOf(
            existing?.repeatDays?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.toSet() ?: emptySet()
        )
    }

    val formattedTime = remember(hour, minute) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(cal.time)
    }

    val suffix = if (groupName != null) " ($groupName)" else ""
    ModalBottomSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (existing == null) "Add Alarm$suffix" else "Edit Alarm$suffix",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Surface(
                onClick = {
                    android.app.TimePickerDialog(
                        context,
                        { _, h, m -> hour = h; minute = m },
                        hour,
                        minute,
                        false
                    ).show()
                },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formattedTime,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(Icons.Default.Schedule, contentDescription = "Pick time", tint = MaterialTheme.colorScheme.primary)
                }
            }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label (optional)") },
                    placeholder = { Text("e.g., Wake up, Standup") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Repeat Days (leave empty for Once)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    listOf(1 to "M", 2 to "T", 3 to "W", 4 to "T", 5 to "F", 6 to "S", 7 to "S").forEach { (dayNum, shortName) ->
                        val isSelected = selectedDays.contains(dayNum)
                        Surface(
                            shape = CircleShape,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable {
                                    selectedDays = if (isSelected) selectedDays - dayNum else selectedDays + dayNum
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = shortName,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                ScoutPrimaryButton(
                    text = "Save",
                    onClick = {
                        val repeatStr = selectedDays.sorted().joinToString(",")
                        onSave(hour, minute, label, repeatStr)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun AiHubView(
    onOpenMagicEraser: () -> Unit,
    onOpenSummarizer: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var showLocalAiDialog by remember { mutableStateOf(false) }
    var showInpaintAiDialog by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var testResultText by remember { mutableStateOf<String?>(null) }
    var isTestingModel by remember { mutableStateOf(false) }
    var currentModelName by remember { mutableStateOf(com.pocketcore.assistant.core.llm.LocalLlmManager.getModelName(context)) }
    var currentInpaintModel by remember { mutableStateOf(com.pocketcore.assistant.core.ai.InpaintingModelManager.getModelName(context)) }
    var currentProfile by remember { mutableStateOf(com.pocketcore.assistant.core.ai.AiResourceCoordinator.getSelectedProfile(context)) }
    var isImportingModel by remember { mutableStateOf(false) }

    val inpaintPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val res = com.pocketcore.assistant.core.ai.InpaintingModelManager.importModelFromUri(
                    context = context,
                    uri = uri,
                    displayName = "lama_inpaint.onnx"
                )
                res.onSuccess {
                    currentInpaintModel = com.pocketcore.assistant.core.ai.InpaintingModelManager.getModelName(context)
                    Toast.makeText(context, "ONNX Inpainting model imported!", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Failed to import ONNX: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isImportingModel = true
            coroutineScope.launch {
                val res = com.pocketcore.assistant.core.llm.LocalLlmManager.importModelFromUri(
                    context = context,
                    uri = uri,
                    displayName = "scout_local_model.task"
                )
                isImportingModel = false
                res.onSuccess {
                    currentModelName = com.pocketcore.assistant.core.llm.LocalLlmManager.getModelName(context)
                    Toast.makeText(context, "Offline AI model imported!", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Failed to import model: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ScoutSectionLabel("PHOTO & AI TOOLS")
                ScoutStatusPill(
                    text = currentModelName ?: "No Model",
                    isActive = currentModelName != null
                )
            }
        }

        item {
            ScoutActionRow(
                icon = Icons.Default.AutoFixHigh,
                title = "Magic Eraser (Offline)",
                subtitle = "Remove unwanted objects or text from photos",
                onClick = onOpenMagicEraser
            )
        }

        item {
            ScoutActionRow(
                icon = Icons.Default.Description,
                title = "Document Summarizer",
                subtitle = "Open PDF, DOCX, PPTX, XLSX, TXT, or CSV",
                onClick = onOpenSummarizer
            )
        }

        item {
            ScoutActionRow(
                icon = Icons.Default.AutoAwesome,
                title = "Local AI Model (Offline)",
                subtitle = if (isImportingModel) "Importing model..."
                else currentModelName ?: "Preferred: Gemma-3-1B INT4 (.task)",
                onClick = { showLocalAiDialog = true }
            )
        }

        item {
            ScoutActionRow(
                icon = Icons.Default.Layers,
                title = "Image Inpainting AI (ONNX)",
                subtitle = currentInpaintModel ?: "Optional LaMa .onnx model (using built-in fallback)",
                onClick = { showInpaintAiDialog = true }
            )
        }

        item {
            ScoutActionRow(
                icon = Icons.Default.Speed,
                title = "AI Performance Profile",
                subtitle = "Current: ${currentProfile.name} (${com.pocketcore.assistant.core.ai.AiResourceCoordinator.getAvailableRamMb(context)} MB free RAM)",
                onClick = { showProfileDialog = true }
            )
        }

        item {
            ScoutActionRow(
                icon = Icons.Default.BugReport,
                title = "Test Local AI Model",
                subtitle = if (isTestingModel) "Running diagnostic..." else "Verify .task file, SHA-256, RAM & MediaPipe init",
                onClick = {
                    if (!isTestingModel) {
                        isTestingModel = true
                        testResultText = "Running diagnostic..."
                        coroutineScope.launch {
                            testResultText = com.pocketcore.assistant.core.llm.LocalLlmManager.testLocalModel(context)
                            isTestingModel = false
                        }
                    }
                }
            )
        }
    }

    if (showLocalAiDialog) {
        var aiFallbackEnabled by remember {
            mutableStateOf(com.pocketcore.assistant.core.llm.LocalLlmManager.isAiFallbackEnabled(context))
        }
        AlertDialog(
            onDismissRequest = { showLocalAiDialog = false },
            title = { Text("Local AI Model (Offline)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Preferred: Gemma-3-1B-IT (INT4 .task) for 3-4 GB RAM devices. Any compatible MediaPipe .task model also works. Auto-unloads after 2 mins idle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("AI Fallback in Command", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Answer general questions when no command matches", fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
                        }
                        Switch(
                            checked = aiFallbackEnabled,
                            onCheckedChange = {
                                aiFallbackEnabled = it
                                com.pocketcore.assistant.core.llm.LocalLlmManager.setAiFallbackEnabled(context, it)
                            }
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            modelPickerLauncher.launch(arrayOf("*/*"))
                            showLocalAiDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (currentModelName == null) "Select .task Model File" else "Replace .task Model")
                    }
                    if (currentModelName != null) {
                        OutlinedButton(
                            onClick = {
                                com.pocketcore.assistant.core.llm.LocalLlmManager.unloadModel()
                                Toast.makeText(context, "Model unloaded from RAM", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Unload from RAM Now")
                        }
                        TextButton(
                            onClick = {
                                com.pocketcore.assistant.core.llm.LocalLlmManager.removeModel(context)
                                currentModelName = null
                                showLocalAiDialog = false
                                Toast.makeText(context, "Model removed", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Remove Model File", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLocalAiDialog = false }) { Text("Close") }
            }
        )
    }

    if (showInpaintAiDialog) {
        AlertDialog(
            onDismissRequest = { showInpaintAiDialog = false },
            title = { Text("Image Inpainting AI (ONNX)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Optionally import a 512x512 LaMa .onnx model for AI object removal. Without one, Magic Eraser uses the built-in pixel inpainting fallback.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = {
                            inpaintPickerLauncher.launch(arrayOf("*/*"))
                            showInpaintAiDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (currentInpaintModel == null) "Select .onnx Model" else "Replace .onnx Model")
                    }
                    if (currentInpaintModel != null) {
                        OutlinedButton(
                            onClick = {
                                showInpaintAiDialog = false
                                isTestingModel = true
                                testResultText = "Validating ONNX model & running test inference..."
                                coroutineScope.launch {
                                    testResultText = com.pocketcore.assistant.core.ai.InpaintingModelManager.validateAndTestModel(context)
                                    isTestingModel = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Validate & Test ONNX") }
                        OutlinedButton(
                            onClick = {
                                com.pocketcore.assistant.core.ai.InpaintingModelManager.unloadModel()
                                Toast.makeText(context, "Inpainting model unloaded", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Unload from RAM") }
                        TextButton(
                            onClick = {
                                com.pocketcore.assistant.core.ai.InpaintingModelManager.removeModel(context)
                                currentInpaintModel = null
                                showInpaintAiDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Remove Model", color = MaterialTheme.colorScheme.error) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInpaintAiDialog = false }) { Text("Close") }
            }
        )
    }

    if (showProfileDialog) {
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text("AI Performance Profile", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.pocketcore.assistant.core.ai.PerformanceProfile.entries.forEach { profile ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    com.pocketcore.assistant.core.ai.AiResourceCoordinator.setSelectedProfile(context, profile)
                                    currentProfile = profile
                                    showProfileDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = currentProfile == profile, onClick = {
                                com.pocketcore.assistant.core.ai.AiResourceCoordinator.setSelectedProfile(context, profile)
                                currentProfile = profile
                                showProfileDialog = false
                            })
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(profile.name, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProfileDialog = false }) { Text("Close") }
            }
        )
    }

    testResultText?.let { diag ->
        AlertDialog(
            onDismissRequest = { if (!isTestingModel) testResultText = null },
            title = { Text("Local AI Diagnostic", fontWeight = FontWeight.Bold) },
            text = { Text(diag, style = MaterialTheme.typography.bodySmall) },
            confirmButton = {
                TextButton(
                    onClick = { testResultText = null },
                    enabled = !isTestingModel
                ) { Text("Close") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MagicEraserDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var originalBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var sourceBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var brushPoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var redoPoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var isEraseSelectionMode by remember { mutableStateOf(false) }
    var brushSize by remember { mutableStateOf(24f) }
    var showOriginal by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val raw = android.graphics.BitmapFactory.decodeStream(stream)
                        if (raw != null && (raw.width > 1024 || raw.height > 1024)) {
                            val scale = 1024f / maxOf(raw.width, raw.height)
                            android.graphics.Bitmap.createScaledBitmap(
                                raw,
                                (raw.width * scale).toInt(),
                                (raw.height * scale).toInt(),
                                true
                            )
                        } else raw
                    }
                }
                originalBitmap = bmp
                sourceBitmap = bmp
                brushPoints = emptyList()
                showOriginal = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = Color(0xFF101214),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color(0xFF101214),
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White
                    ),
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = { Text("Magic Eraser", fontWeight = FontWeight.Bold, fontSize = 18.sp) },
                    actions = {
                        if (sourceBitmap != null) {
                            IconButton(onClick = { showOriginal = !showOriginal }) {
                                Icon(
                                    Icons.Default.Compare,
                                    contentDescription = "Compare Original",
                                    tint = if (showOriginal) MaterialTheme.colorScheme.primary else Color.White
                                )
                            }
                            TextButton(onClick = {
                                val bmp = sourceBitmap ?: return@TextButton
                                scope.launch {
                                    val saved = com.pocketcore.assistant.core.cleaner.MagicEraserHelper.saveBitmapToGallery(context, bmp)
                                    Toast.makeText(
                                        context,
                                        if (saved) "Saved to Pictures/Scout!" else "Failed to save",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }) {
                                Text("Save", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (sourceBitmap == null) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Button(
                            onClick = { picker.launch("image/*") },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Pick Photo to Edit")
                        }
                    }
                } else {
                    val bmp = (if (showOriginal) originalBitmap else sourceBitmap) ?: sourceBitmap!!
                    Text(
                        when {
                            statusText.isNotEmpty() -> statusText
                            showOriginal -> "Showing Original"
                            isEraseSelectionMode -> "Erase-from-selection mode"
                            else -> "Brush over what you want to erase"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.foundation.Canvas(
                            modifier = Modifier
                                .aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                                .clip(RoundedCornerShape(12.dp))
                                .pointerInput(bmp) {
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            val bx = offset.x * bmp.width / size.width
                                            val by = offset.y * bmp.height / size.height
                                            if (isEraseSelectionMode) {
                                                val rSq = brushSize * brushSize
                                                brushPoints = brushPoints.filterNot { (px, py) ->
                                                    val dx = px - bx; val dy = py - by
                                                    dx * dx + dy * dy <= rSq
                                                }
                                            } else {
                                                redoPoints = emptyList()
                                                brushPoints = brushPoints + (bx to by)
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val bx = change.position.x * bmp.width / size.width
                                            val by = change.position.y * bmp.height / size.height
                                            if (isEraseSelectionMode) {
                                                val rSq = brushSize * brushSize
                                                brushPoints = brushPoints.filterNot { (px, py) ->
                                                    val dx = px - bx; val dy = py - by
                                                    dx * dx + dy * dy <= rSq
                                                }
                                            } else {
                                                brushPoints = brushPoints + (bx to by)
                                            }
                                        }
                                    )
                                }
                        ) {
                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())
                            )
                            if (!showOriginal) {
                                val radiusPx = brushSize * size.width / bmp.width
                                brushPoints.forEach { (bx, by) ->
                                    drawCircle(
                                        color = Color(0x88FF5252),
                                        radius = radiusPx,
                                        center = androidx.compose.ui.geometry.Offset(
                                            bx * size.width / bmp.width,
                                            by * size.height / bmp.height
                                        )
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Brush", color = Color.LightGray, fontSize = 12.sp)
                        Slider(
                            value = brushSize,
                            onValueChange = { brushSize = it },
                            valueRange = 10f..48f,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !isEraseSelectionMode,
                            onClick = { isEraseSelectionMode = false },
                            label = { Text("Add", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = isEraseSelectionMode,
                            onClick = { isEraseSelectionMode = true },
                            label = { Text("Deselect", fontSize = 11.sp) }
                        )
                        OutlinedButton(
                            onClick = {
                                if (brushPoints.isNotEmpty()) {
                                    val removed = brushPoints.takeLast(8)
                                    redoPoints = redoPoints + removed
                                    brushPoints = brushPoints.dropLast(8)
                                }
                            },
                            enabled = brushPoints.isNotEmpty() && !isProcessing,
                            shape = CircleShape
                        ) {
                            Text("Undo", color = Color.White, fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                if (redoPoints.isNotEmpty()) {
                                    val restored = redoPoints.takeLast(8)
                                    brushPoints = brushPoints + restored
                                    redoPoints = redoPoints.dropLast(8)
                                }
                            },
                            enabled = redoPoints.isNotEmpty() && !isProcessing,
                            shape = CircleShape
                        ) {
                            Text("Redo", color = Color.White, fontSize = 11.sp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { brushPoints = emptyList(); redoPoints = emptyList() },
                            modifier = Modifier.weight(1f),
                            enabled = brushPoints.isNotEmpty() && !isProcessing,
                            shape = CircleShape
                        ) {
                            Text("Clear", color = Color.White)
                        }
                        Button(
                            onClick = {
                                isProcessing = true
                                statusText = "Preparing selection..."
                                scope.launch {
                                    statusText = "Running inpainting..."
                                    val (result, engineUsed) = com.pocketcore.assistant.core.ai.InpaintingModelManager.inpaint(
                                        context = context,
                                        source = sourceBitmap!!,
                                        maskPoints = brushPoints,
                                        brushRadiusPx = brushSize
                                    )
                                    sourceBitmap = result
                                    brushPoints = emptyList()
                                    redoPoints = emptyList()
                                    isProcessing = false
                                    statusText = "Completed ($engineUsed)"
                                }
                            },
                            modifier = Modifier.weight(1f),
                            enabled = brushPoints.isNotEmpty() && !isProcessing,
                            shape = CircleShape
                        ) {
                            Text(if (isProcessing) "Erasing..." else "Erase")
                        }
                    }
                }
            }
        }
    }
}

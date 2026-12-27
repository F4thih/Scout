package com.pocketcore.assistant.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pocketcore.assistant.core.ai.ScoutContext
import com.pocketcore.assistant.core.ai.ScoutContextEngine
import com.pocketcore.assistant.core.ai.ScoutContextType
import com.pocketcore.assistant.core.doc.DocumentParser
import com.pocketcore.assistant.core.doc.ParsedDocument
import com.pocketcore.assistant.core.llm.LocalLlmManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentStudioDialog(
    documentUri: Uri,
    onSaveAsNote: (title: String, content: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var parsedDoc by remember { mutableStateOf<ParsedDocument?>(null) }
    var parseError by remember { mutableStateOf<String?>(null) }
    var isParsing by remember { mutableStateOf(true) }

    var currentPageIndex by remember { mutableStateOf(0) }
    var pdfPageBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var aiResult by remember { mutableStateOf("") }
    var aiStage by remember { mutableStateOf("") }
    var isAiRunning by remember { mutableStateOf(false) }
    var isOcrRunning by remember { mutableStateOf(false) }
    var ocrProgressText by remember { mutableStateOf("") }
    var askQuery by remember { mutableStateOf("") }
    var activeTab by remember { mutableStateOf(0) } // 0 = Preview, 1 = AI Studio

    LaunchedEffect(documentUri) {
        isParsing = true
        parseError = null
        val res = DocumentParser.parseDocument(context, documentUri)
        res.onSuccess { doc ->
            parsedDoc = doc
            val ctxType = when (doc.extension) {
                "pdf" -> ScoutContextType.PDF_OPEN
                "docx" -> ScoutContextType.DOCX_OPEN
                "pptx" -> ScoutContextType.PPTX_OPEN
                "csv", "xlsx" -> ScoutContextType.DATA_OPEN
                else -> ScoutContextType.DOCX_OPEN
            }
            ScoutContextEngine.updateContext(ScoutContext(ctxType, doc.title, doc.fullTextPreview.take(300), document = doc))
        }.onFailure { err ->
            parseError = err.message ?: "Failed to open document."
        }
        isParsing = false
    }

    DisposableEffect(Unit) {
        onDispose {
            ScoutContextEngine.clearContext()
            LocalLlmManager.stopGeneration()
        }
    }

    // Render PDF page bitmap when viewing a PDF
    LaunchedEffect(parsedDoc, currentPageIndex) {
        val doc = parsedDoc ?: return@LaunchedEffect
        if (doc.extension == "pdf") {
            pdfPageBitmap = withContext(Dispatchers.IO) {
                var pfd: ParcelFileDescriptor? = null
                var renderer: PdfRenderer? = null
                try {
                    val docUri = doc.uri ?: return@withContext null
                    pfd = context.contentResolver.openFileDescriptor(docUri, "r")
                    if (pfd != null) {
                        renderer = PdfRenderer(pfd)
                        if (currentPageIndex in 0 until renderer.pageCount) {
                            renderer.openPage(currentPageIndex).use { page ->
                                val scale = 1.5f
                                val bmp = Bitmap.createBitmap(
                                    (page.width * scale).toInt().coerceAtMost(1400),
                                    (page.height * scale).toInt().coerceAtMost(1800),
                                    Bitmap.Config.ARGB_8888
                                )
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bmp
                            }
                        } else null
                    } else null
                } catch (_: Exception) {
                    null
                } finally {
                    try { renderer?.close() } catch (_: Exception) {}
                    try { pfd?.close() } catch (_: Exception) {}
                }
            }
        }
    }

    fun runDocumentAi(instruction: String) {
        val doc = parsedDoc ?: return
        if (doc.isScannedPdf) {
            aiResult = "This PDF appears to be scanned (no selectable text found). Offline OCR is required before summarizing scanned pages."
            aiStage = "Scanned PDF detected"
            activeTab = 1
            return
        }
        aiStage = "Preparing document..."
        val chunks = DocumentParser.chunkDocument(doc, maxCharsPerChunk = 800)
        if (chunks.isEmpty()) {
            aiResult = "No readable text found in this document."
            aiStage = "No text"
            activeTab = 1
            return
        }
        activeTab = 1
        aiResult = ""
        isAiRunning = true
        aiStage = if (LocalLlmManager.isModelLoaded()) "Generating results..." else "Loading AI model..."

        // Keep prompt <= 1400 chars (~350 tokens) so Gemma 3 1B responds fast within maxTokens=768
        val boundedContext = chunks.take(2).joinToString("\n\n") {
            "[Page ${it.pageNumber}]\n${it.text.take(650)}"
        }.take(1350)
        val prompt = "$instruction Cite [Page N].\n\n$boundedContext\n\nResponse:"

        LocalLlmManager.generateStream(
            context = context,
            prompt = prompt,
            scope = scope,
            onPartial = { token ->
                aiStage = "Generating results..."
                aiResult += token
            },
            onComplete = {
                isAiRunning = false
                aiStage = "Completed (Load: ${LocalLlmManager.lastLoadTimeMs}ms, Infer: ${LocalLlmManager.lastInferenceTimeMs}ms)"
            },
            onError = { err ->
                isAiRunning = false
                aiStage = "Failed"
                aiResult = err
            }
        )
    }

    fun askDocument(question: String) {
        val doc = parsedDoc ?: return
        if (question.isBlank()) return
        if (doc.isScannedPdf) {
            aiResult = "Cannot search a scanned PDF without text."
            activeTab = 1
            return
        }
        activeTab = 1
        aiResult = ""
        isAiRunning = true
        val relevant = DocumentParser.retrieveRelevantChunks(doc, question, topK = 3)
        val contextText = relevant.joinToString("\n\n") { "[Page ${it.pageNumber}]\n${it.text}" }
        val priorContext = if (aiResult.isNotBlank()) "\n\nPrevious answer:\n${aiResult.take(500)}" else ""
        val prompt = "Answer the question using ONLY the provided document excerpts. Cite page numbers. If the answer is not in the excerpts, say so clearly.\n\nExcerpts:\n$contextText$priorContext\n\nQuestion: $question\nAnswer:"

        LocalLlmManager.generateStream(
            context = context,
            prompt = prompt,
            scope = scope,
            onPartial = { token -> aiResult += token },
            onComplete = { isAiRunning = false },
            onError = { err ->
                isAiRunning = false
                aiResult = err
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                parsedDoc?.title ?: "Document Studio",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            parsedDoc?.let {
                                Text(
                                    "${it.extension.uppercase()} • ${it.totalPages} page(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
                    .padding(bottom = 24.dp)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                if (isParsing) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator()
                            Text("Extracting document offline...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } else if (parseError != null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(parseError!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
                    }
                } else if (parsedDoc != null) {
                    val doc = parsedDoc!!
                    if (doc.isScannedPdf) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    if (isOcrRunning) ocrProgressText else "Scanned PDF detected.",
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!isOcrRunning) {
                                    TextButton(onClick = {
                                        isOcrRunning = true
                                        ocrProgressText = "Starting offline OCR..."
                                        scope.launch {
                                            val ocrDoc = DocumentParser.runOfflineOcrOnPdf(context, doc) { cur, tot ->
                                                ocrProgressText = "Offline OCR: Page $cur / $tot"
                                            }
                                            parsedDoc = ocrDoc
                                            isOcrRunning = false
                                        }
                                    }) {
                                        Text("Run OCR", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    TabRow(selectedTabIndex = activeTab) {
                        Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Reader") })
                        Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("AI Studio") })
                    }

                    if (activeTab == 0) {
                        Column(modifier = Modifier.weight(1f).padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { if (currentPageIndex > 0) currentPageIndex-- },
                                    enabled = currentPageIndex > 0
                                ) { Text("Prev") }
                                Text("Page ${currentPageIndex + 1} / ${doc.totalPages.coerceAtLeast(1)}", fontWeight = FontWeight.SemiBold)
                                OutlinedButton(
                                    onClick = { if (currentPageIndex < doc.totalPages - 1) currentPageIndex++ },
                                    enabled = currentPageIndex < doc.totalPages - 1
                                ) { Text("Next") }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyColumn(modifier = Modifier.weight(1f)) {
                                if (doc.extension == "pdf" && pdfPageBitmap != null) {
                                    item {
                                        Image(
                                            bitmap = pdfPageBitmap!!.asImageBitmap(),
                                            contentDescription = "PDF Page ${currentPageIndex + 1}",
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                        )
                                    }
                                } else {
                                    val pageText = doc.pages.getOrNull(currentPageIndex)?.text ?: ""
                                    item {
                                        Text(pageText, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            // Contextual AI Action Bar directly inside the PDF/Document Reader
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item {
                                    AssistChip(
                                        onClick = { runDocumentAi("Provide a quick 3-bullet summary:") },
                                        label = { Text("Quick Summary", fontSize = 12.sp) },
                                        leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        shape = CircleShape
                                    )
                                }
                                item {
                                    AssistChip(
                                        onClick = { runDocumentAi("Extract the key points:") },
                                        label = { Text("Key Points", fontSize = 12.sp) },
                                        shape = CircleShape
                                    )
                                }
                                item {
                                    AssistChip(
                                        onClick = { activeTab = 1 },
                                        label = { Text("Ask PDF", fontSize = 12.sp) },
                                        shape = CircleShape
                                    )
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.weight(1f).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val actions = listOf(
                                "Quick Summary" to "Provide a quick 3-bullet summary:",
                                "Detailed Summary" to "Provide a detailed structured summary:",
                                "Key Points" to "Extract the key points:",
                                "Study Notes" to "Create organized study notes:",
                                "Action Items" to "Extract all action items and tasks:",
                                "Important Dates" to "Extract all important dates and deadlines:",
                                "Q&A" to "Generate 5 study questions and answers:"
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(actions) { (label, prompt) ->
                                    AssistChip(
                                        onClick = { runDocumentAi(prompt) },
                                        label = { Text(label, fontSize = 12.sp) },
                                        shape = CircleShape
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = askQuery,
                                    onValueChange = { askQuery = it },
                                    placeholder = { Text("Ask this document...", fontSize = 13.sp) },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = CircleShape
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                IconButton(
                                    onClick = {
                                        val q = askQuery
                                        askQuery = ""
                                        askDocument(q)
                                    },
                                    enabled = askQuery.isNotBlank() && !isAiRunning
                                ) {
                                    Icon(Icons.Default.Send, contentDescription = "Ask")
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            ) {
                                LazyColumn(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (aiStage.isNotEmpty()) {
                                        item {
                                            Text(
                                                aiStage,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    item {
                                        val displayText = when {
                                            isAiRunning && aiResult.isEmpty() -> androidx.compose.ui.text.AnnotatedString(aiStage.ifEmpty { "Loading AI..." })
                                            aiResult.isEmpty() -> androidx.compose.ui.text.AnnotatedString("Choose an AI action above or ask a question about this document.")
                                            else -> MarkdownFormatter.toAnnotatedString(aiResult)
                                        }
                                        Text(
                                            text = displayText,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isAiRunning) {
                                    Button(
                                        onClick = {
                                            LocalLlmManager.stopGeneration()
                                            isAiRunning = false
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Stop") }
                                } else if (aiResult.isNotBlank()) {
                                    FilledTonalButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(aiResult))
                                            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Copy") }
                                    FilledTonalButton(
                                        onClick = {
                                            onSaveAsNote("Summary: ${doc.title}", aiResult)
                                            Toast.makeText(context, "Saved to Notes!", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Save as Note") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.pocketcore.assistant.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pocketcore.assistant.core.ai.InpaintingModelManager
import com.pocketcore.assistant.core.ai.ObjectSegmentationManager
import com.pocketcore.assistant.core.cleaner.MagicEraserHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class EditorTab(val label: String) {
    ERASE("Erase"),
    AUTO("Auto"),
    CROP("Crop"),
    ADJUST("Adjust"),
    FILTERS("Filters"),
    MORE("More")
}

private data class PhotoEditSnapshot(
    val bitmap: Bitmap,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val activeFilter: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MagicEraserEditorDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var originalBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var currentBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var brushPoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var redoPoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
val brushOverlayColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    var detectedObjects by remember { mutableStateOf<List<com.pocketcore.assistant.core.ai.DetectedObjectMask>>(emptyList()) }
    var selectedObjectIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var zoomScale by remember { mutableStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var isZoomPanMode by remember { mutableStateOf(false) }

    var activeTab by remember { mutableStateOf(EditorTab.ERASE) }
    var isDeselectMode by remember { mutableStateOf(false) }
    var brushSize by remember { mutableStateOf(24f) }
    var showBefore by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }

    // Non-destructive Adjust & Filter state
    var brightness by remember { mutableStateOf(0f) } // -80..80
    var contrast by remember { mutableStateOf(1f) }   // 0.5..1.5
    var saturation by remember { mutableStateOf(1f) } // 0..2
    var activeFilter by remember { mutableStateOf("Original") }

    // Unified Photo Editor Undo / Redo history across Crop, Adjust, Filters, More & Erase
    var editUndoStack by remember { mutableStateOf<List<PhotoEditSnapshot>>(emptyList()) }
    var editRedoStack by remember { mutableStateOf<List<PhotoEditSnapshot>>(emptyList()) }

    fun pushEditSnapshot() {
        val bmp = currentBitmap ?: return
        editUndoStack = (editUndoStack + PhotoEditSnapshot(bmp, brightness, contrast, saturation, activeFilter)).takeLast(15)
        editRedoStack = emptyList()
    }

    fun undoPhotoEdit() {
        val prev = editUndoStack.lastOrNull() ?: return
        val curBmp = currentBitmap ?: return
        editRedoStack = editRedoStack + PhotoEditSnapshot(curBmp, brightness, contrast, saturation, activeFilter)
        editUndoStack = editUndoStack.dropLast(1)
        currentBitmap = prev.bitmap
        brightness = prev.brightness
        contrast = prev.contrast
        saturation = prev.saturation
        activeFilter = prev.activeFilter
    }

    fun redoPhotoEdit() {
        val next = editRedoStack.lastOrNull() ?: return
        val curBmp = currentBitmap ?: return
        editUndoStack = editUndoStack + PhotoEditSnapshot(curBmp, brightness, contrast, saturation, activeFilter)
        editRedoStack = editRedoStack.dropLast(1)
        currentBitmap = next.bitmap
        brightness = next.brightness
        contrast = next.contrast
        saturation = next.saturation
        activeFilter = next.activeFilter
    }

    val encPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = ObjectSegmentationManager.importEncoderFromUri(context, uri)
                statusMessage = res.fold(
                    onSuccess = { "MobileSAM Encoder imported." },
                    onFailure = { "Encoder import failed: ${it.message}" }
                )
            }
        }
    }

    val decPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = ObjectSegmentationManager.importDecoderFromUri(context, uri)
                statusMessage = res.fold(
                    onSuccess = { "MobileSAM Decoder imported." },
                    onFailure = { "Decoder import failed: ${it.message}" }
                )
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val raw = BitmapFactory.decodeStream(stream)
                        if (raw != null && (raw.width > 1280 || raw.height > 1280)) {
                            val scale = 1280f / maxOf(raw.width, raw.height)
                            Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true)
                        } else raw
                    }
                }
                originalBitmap = bmp
                currentBitmap = bmp
                brushPoints = emptyList()
                redoPoints = emptyList()
                brightness = 0f; contrast = 1f; saturation = 1f; activeFilter = "Original"
                statusMessage = ""
            }
        }
    }

    fun buildColorMatrix(): ColorMatrix {
        val cm = ColorMatrix()
        // Saturation
        val satMatrix = ColorMatrix().apply { setSaturation(saturation) }
        cm.postConcat(satMatrix)
        // Contrast & Brightness
        val t = (1f - contrast) * 128f + brightness
        val cbMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, t,
                0f, contrast, 0f, 0f, t,
                0f, 0f, contrast, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(cbMatrix)
        // Filter preset
        when (activeFilter) {
            "B&W" -> cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
            "Warm" -> cm.postConcat(ColorMatrix().apply { setScale(1.08f, 1.02f, 0.90f, 1f) })
            "Cool" -> cm.postConcat(ColorMatrix().apply { setScale(0.92f, 1.0f, 1.10f, 1f) })
            "Vivid" -> cm.postConcat(ColorMatrix().apply { setSaturation(1.35f) })
            "Natural" -> cm.postConcat(ColorMatrix().apply { setSaturation(1.12f) })
        }
        return cm
    }

    fun bakeColorEdits(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix())
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    fun applyAspectCrop(ratio: Float?) {
        val src = currentBitmap ?: return
        pushEditSnapshot()
        if (ratio == null) {
            currentBitmap = originalBitmap
            return
        }
        val targetW: Int
        val targetH: Int
        if (src.width.toFloat() / src.height > ratio) {
            targetH = src.height
            targetW = (src.height * ratio).toInt().coerceAtLeast(1)
        } else {
            targetW = src.width
            targetH = (src.width / ratio).toInt().coerceAtLeast(1)
        }
        val x = ((src.width - targetW) / 2).coerceAtLeast(0)
        val y = ((src.height - targetH) / 2).coerceAtLeast(0)
        currentBitmap = Bitmap.createBitmap(src, x, y, targetW, targetH)
        brushPoints = emptyList()
    }

    fun transformBitmap(rotateDeg: Float = 0f, flipX: Boolean = false, flipY: Boolean = false) {
        val src = currentBitmap ?: return
        pushEditSnapshot()
        val m = Matrix().apply {
            if (rotateDeg != 0f) postRotate(rotateDeg)
            if (flipX || flipY) postScale(if (flipX) -1f else 1f, if (flipY) -1f else 1f)
        }
        currentBitmap = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        brushPoints = emptyList()
    }

    // Render inside full-screen Surface with systemBarsPadding so bottomBar is NEVER clipped by Android nav bar
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (currentBitmap != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EditorTab.entries.forEach { tab ->
                                val selected = activeTab == tab
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable { activeTab = tab }
                                ) {
                                    if (selected) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(2.dp)
                                                .align(Alignment.TopCenter)
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                    }
                                    Text(
                                        text = tab.label,
                                        modifier = Modifier.align(Alignment.Center),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = { Text("Magic Eraser", fontWeight = FontWeight.Bold, fontSize = 18.sp) },
                    actions = {
                        if (currentBitmap != null) {
                            IconButton(
                                onClick = { isZoomPanMode = !isZoomPanMode }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ZoomIn,
                                    contentDescription = "Move / Zoom",
                                    tint = if (isZoomPanMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (zoomScale > 1.01f) {
                                TextButton(
                                    onClick = {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("100%", fontSize = 12.sp)
                                }
                            }
                            IconButton(
                                onClick = { undoPhotoEdit() },
                                enabled = editUndoStack.isNotEmpty()
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo Edit")
                            }
                            IconButton(
                                onClick = { redoPhotoEdit() },
                                enabled = editRedoStack.isNotEmpty()
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo Edit")
                            }
                            Surface(
                                onClick = { showBefore = !showBefore },
                                shape = CircleShape,
                                color = if (showBefore) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    if (showBefore) "Before" else "After",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val src = currentBitmap ?: return@Button
                                    scope.launch {
                                        val finalBmp = withContext(Dispatchers.Default) { bakeColorEdits(src) }
                                        val saved = MagicEraserHelper.saveBitmapToGallery(context, finalBmp)
                                        Toast.makeText(
                                            context,
                                            if (saved) "Saved to Pictures/Scout!" else "Save failed",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                            ) {
                                Text("Save", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                    }
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (currentBitmap == null) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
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
                    val bmp = (if (showBefore) originalBitmap else currentBitmap) ?: currentBitmap!!
                    if (statusMessage.isNotEmpty()) {
                        Text(
                            statusMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                    }

                    // Large Image Canvas
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        val composeColorFilter = remember(brightness, contrast, saturation, activeFilter, showBefore) {
                            if (showBefore) null
                            else ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(buildColorMatrix().array))
                        }
                        ComposeCanvas(
                            modifier = Modifier
                                .aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                                .clip(RoundedCornerShape(14.dp))
                                .graphicsLayer(
                                    scaleX = zoomScale,
                                    scaleY = zoomScale,
                                    translationX = panOffset.x,
                                    translationY = panOffset.y
                                )
                                .pointerInput(isZoomPanMode) {
                                    if (isZoomPanMode) {
                                        detectTransformGestures(panZoomLock = false) { _, pan, zoom, _ ->
                                            val newScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                            zoomScale = newScale
                                            panOffset = if (newScale <= 1f) Offset.Zero else panOffset + pan
                                        }
                                    }
                                }
                                .then(
                                    if (isZoomPanMode) {
                                        Modifier.pointerInput(Unit) {
                                            detectTapGestures(
                                                onDoubleTap = {
                                                    zoomScale = 1f
                                                    panOffset = Offset.Zero
                                                }
                                            )
                                        }
                                    } else {
                                        Modifier.pointerInput(bmp, activeTab) {
                                            detectTapGestures { offset ->
                                                if (activeTab == EditorTab.AUTO && !isProcessing) {
                                                    val bx = offset.x * bmp.width / size.width
                                                    val by = offset.y * bmp.height / size.height
                                                    isProcessing = true
                                                    statusMessage = "Running MobileSAM..."
                                                    scope.launch {
                                                        val (pts, msg) = ObjectSegmentationManager.segmentAtPoint(context, bmp, bx, by)
                                                        if (pts.isNotEmpty()) {
                                                            redoPoints = emptyList()
                                                            brushPoints = brushPoints + pts
                                                        }
                                                        statusMessage = msg
                                                        isProcessing = false
                                                    }
                                                }
                                            }
                                        }
                                    }
                                )
                                .then(
                                    if (isZoomPanMode) Modifier
                                    else Modifier.pointerInput(bmp, activeTab, isDeselectMode, brushSize) {
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                if (activeTab == EditorTab.ERASE) {
                                                    val bx = offset.x * bmp.width / size.width
                                                    val by = offset.y * bmp.height / size.height
                                                    if (isDeselectMode) {
                                                        val rSq = brushSize * brushSize
                                                        brushPoints = brushPoints.filterNot { (px, py) ->
                                                            val dx = px - bx; val dy = py - by
                                                            dx * dx + dy * dy <= rSq
                                                        }
                                                    } else {
                                                        redoPoints = emptyList()
                                                        brushPoints = brushPoints + (bx to by)
                                                    }
                                                }
                                            },
                                        onDrag = { change, _ ->
                                            if (isZoomPanMode) return@detectDragGestures
                                            if (activeTab == EditorTab.ERASE) {
                                                change.consume()
                                                val bx = change.position.x * bmp.width / size.width
                                                val by = change.position.y * bmp.height / size.height
                                                if (isDeselectMode) {
                                                    val rSq = brushSize * brushSize
                                                    brushPoints = brushPoints.filterNot { (px, py) ->
                                                        val dx = px - bx; val dy = py - by
                                                        dx * dx + dy * dy <= rSq
                                                    }
                                                } else {
                                                    brushPoints = brushPoints + (bx to by)
                                                }
                                            }
                                        }
                                    )
                                }
                                )
                        ) {
                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                                colorFilter = composeColorFilter
                            )
                            if (!showBefore) {
                                val radiusPx = brushSize * size.width / bmp.width
                                brushPoints.forEach { (bx, by) ->
                                    drawCircle(
                                        color = brushOverlayColor,
                                        radius = radiusPx,
                                        center = Offset(
                                            bx * size.width / bmp.width,
                                            by * size.height / bmp.height
                                        )
                                    )
                                }
                            }
                        }
                    }

                    // Contextual Tool Panel for the selected bottom tab
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                            when (activeTab) {
                                EditorTab.ERASE -> {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Brush ${brushSize.toInt()}px", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Slider(
                                            value = brushSize,
                                            onValueChange = { brushSize = it },
                                            valueRange = 10f..48f,
                                            modifier = Modifier.weight(1f).padding(start = 10.dp)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            FilterChip(selected = !isDeselectMode, onClick = { isDeselectMode = false }, label = { Text("Add", fontSize = 11.sp) })
                                            FilterChip(selected = isDeselectMode, onClick = { isDeselectMode = true }, label = { Text("Deselect", fontSize = 11.sp) })
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(
                                                onClick = {
                                                    if (brushPoints.isNotEmpty()) {
                                                        redoPoints = redoPoints + brushPoints.takeLast(8)
                                                        brushPoints = brushPoints.dropLast(8)
                                                    }
                                                },
                                                enabled = brushPoints.isNotEmpty(),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                            ) { Text("Undo stroke", fontSize = 12.sp) }
                                            TextButton(
                                                onClick = {
                                                    if (redoPoints.isNotEmpty()) {
                                                        brushPoints = brushPoints + redoPoints.takeLast(8)
                                                        redoPoints = redoPoints.dropLast(8)
                                                    }
                                                },
                                                enabled = redoPoints.isNotEmpty(),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                            ) { Text("Redo stroke", fontSize = 12.sp) }
                                        }
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedButton(
                                            onClick = { brushPoints = emptyList(); redoPoints = emptyList() },
                                            enabled = brushPoints.isNotEmpty() && !isProcessing,
                                            modifier = Modifier.weight(1f),
                                            shape = CircleShape
                                        ) { Text("Clear") }
                                        Button(
                                            onClick = {
                                                isProcessing = true
                                                statusMessage = "Running inpainting..."
                                                scope.launch {
                                                    val (res, engine) = InpaintingModelManager.inpaint(
                                                        context = context,
                                                        source = currentBitmap!!,
                                                        maskPoints = brushPoints,
                                                        brushRadiusPx = brushSize
                                                    )
                                                    currentBitmap = res
                                                    brushPoints = emptyList()
                                                    redoPoints = emptyList()
                                                    isProcessing = false
                                                    statusMessage = "Completed ($engine)"
                                                }
                                            },
                                            enabled = brushPoints.isNotEmpty() && !isProcessing,
                                            modifier = Modifier.weight(1f),
                                            shape = CircleShape
                                        ) { Text(if (isProcessing) "Erasing..." else "Erase") }
                                    }
                                }
                                EditorTab.AUTO -> {
                                    val hasEnc = ObjectSegmentationManager.getEncoderPath(context) != null
                                    val hasDec = ObjectSegmentationManager.getDecoderPath(context) != null
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = { encPicker.launch(arrayOf("*/*")) },
                                                modifier = Modifier.weight(1f),
                                                shape = CircleShape,
                                                contentPadding = PaddingValues(vertical = 6.dp)
                                            ) {
                                                Text(if (hasEnc) "Encoder ✓" else "Import Encoder", fontSize = 11.sp)
                                            }
                                            OutlinedButton(
                                                onClick = { decPicker.launch(arrayOf("*/*")) },
                                                modifier = Modifier.weight(1f),
                                                shape = CircleShape,
                                                contentPadding = PaddingValues(vertical = 6.dp)
                                            ) {
                                                Text(if (hasDec) "Decoder ✓" else "Import Decoder", fontSize = 11.sp)
                                            }
                                        }
                                        if (detectedObjects.isNotEmpty()) {
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                items(detectedObjects) { obj ->
                                                    val isSel = selectedObjectIds.contains(obj.id)
                                                    FilterChip(
                                                        selected = isSel,
                                                        onClick = {
                                                            selectedObjectIds = if (isSel) selectedObjectIds - obj.id else selectedObjectIds + obj.id
                                                            brushPoints = detectedObjects.filter { selectedObjectIds.contains(it.id) }.flatMap { it.points }
                                                        },
                                                        label = { Text("Obj ${obj.id}", fontSize = 11.sp) }
                                                    )
                                                }
                                            }
                                        }
                                        if (hasEnc && hasDec) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(
                                                    onClick = {
                                                        isProcessing = true
                                                        statusMessage = "Finding all objects..."
                                                        scope.launch {
                                                            val (objs, msg) = ObjectSegmentationManager.findAllObjects(context, currentBitmap!!)
                                                            detectedObjects = objs
                                                            selectedObjectIds = objs.map { it.id }.toSet()
                                                            brushPoints = objs.flatMap { it.points }
                                                            statusMessage = msg
                                                            isProcessing = false
                                                        }
                                                    },
                                                    enabled = !isProcessing,
                                                    modifier = Modifier.weight(1f),
                                                    shape = CircleShape
                                                ) { Text("Find All", fontSize = 11.sp) }
                                                Button(
                                                    onClick = {
                                                        isProcessing = true
                                                        statusMessage = "Erasing selected..."
                                                        scope.launch {
                                                            val (res, engine) = InpaintingModelManager.inpaint(
                                                                context = context,
                                                                source = currentBitmap!!,
                                                                maskPoints = brushPoints,
                                                                brushRadiusPx = brushSize
                                                            )
                                                            currentBitmap = res
                                                            brushPoints = emptyList()
                                                            detectedObjects = emptyList()
                                                            selectedObjectIds = emptySet()
                                                            isProcessing = false
                                                            statusMessage = "Completed ($engine)"
                                                        }
                                                    },
                                                    enabled = brushPoints.isNotEmpty() && !isProcessing,
                                                    modifier = Modifier.weight(1f),
                                                    shape = CircleShape
                                                ) { Text(if (isProcessing) "Working..." else "Erase Selected", fontSize = 11.sp) }
                                            }
                                        }
                                    }
                                }
                                EditorTab.CROP -> {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(listOf("Reset" to null, "1:1" to 1f, "4:3" to (4f / 3f), "16:9" to (16f / 9f))) { (label, ratio) ->
                                            AssistChip(onClick = { applyAspectCrop(ratio) }, label = { Text(label, fontSize = 12.sp) }, shape = CircleShape)
                                        }
                                    }
                                }
                                EditorTab.ADJUST -> {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Bright", fontSize = 11.sp, modifier = Modifier.width(52.dp))
                                        Slider(value = brightness, onValueChange = { brightness = it }, valueRange = -60f..60f, modifier = Modifier.weight(1f))
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Contrast", fontSize = 11.sp, modifier = Modifier.width(52.dp))
                                        Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.6f..1.4f, modifier = Modifier.weight(1f))
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Sat", fontSize = 11.sp, modifier = Modifier.width(52.dp))
                                        Slider(value = saturation, onValueChange = { saturation = it }, valueRange = 0f..2f, modifier = Modifier.weight(1f))
                                    }
                                }
                                EditorTab.FILTERS -> {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(listOf("Original", "Natural", "Warm", "Cool", "Vivid", "B&W")) { preset ->
                                            FilterChip(
                                                selected = activeFilter == preset,
                                                onClick = {
                                                    if (activeFilter != preset) {
                                                        pushEditSnapshot()
                                                        activeFilter = preset
                                                    }
                                                },
                                                label = { Text(preset, fontSize = 12.sp) }
                                            )
                                        }
                                    }
                                }
                                EditorTab.MORE -> {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        item { AssistChip(onClick = { transformBitmap(rotateDeg = 90f) }, label = { Text("Rotate 90°", fontSize = 12.sp) }) }
                                        item { AssistChip(onClick = { transformBitmap(flipX = true) }, label = { Text("Flip H", fontSize = 12.sp) }) }
                                        item { AssistChip(onClick = { transformBitmap(flipY = true) }, label = { Text("Flip V", fontSize = 12.sp) }) }
                                        item {
                                            AssistChip(
                                                onClick = {
                                                    currentBitmap = originalBitmap
                                                    brightness = 0f; contrast = 1f; saturation = 1f; activeFilter = "Original"
                                                    brushPoints = emptyList()
                                                },
                                                label = { Text("Reset All", fontSize = 12.sp) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                }
            }
        }
    }
}

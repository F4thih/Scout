package com.pocketcore.assistant.core.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer

data class DetectedObjectMask(
    val id: Int,
    val centerX: Float,
    val centerY: Float,
    val points: List<Pair<Float, Float>>
)

/**
 * Manages offline MobileSAM ONNX object segmentation (Image Encoder + Mask Decoder).
 * Keeps segmentation independent from LaMa inpainting and caches image embeddings
 * per bitmap so multiple taps on the same photo are fast.
 */
object ObjectSegmentationManager {

    private const val TAG_SEG = "SCOUT_SEG"
    private const val PREFS_NAME = "scout_prefs"
    private const val KEY_ENCODER_PATH = "local_seg_encoder_path"
    private const val KEY_DECODER_PATH = "local_seg_decoder_path"
    private const val SAM_INPUT_SIZE = 1024

    private var ortEnv: OrtEnvironment? = null
    private var encoderSession: OrtSession? = null
    private var decoderSession: OrtSession? = null
    private var cachedEmbeddings: FloatArray? = null
    private var cachedBitmapHash: Int = 0
    private var cachedScale: Float = 1f

    fun getEncoderPath(context: Context): String? {
        val path = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ENCODER_PATH, null)
        return if (path != null && File(path).exists()) path else null
    }

    fun getDecoderPath(context: Context): String? {
        val path = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DECODER_PATH, null)
        return if (path != null && File(path).exists()) path else null
    }

    fun isAvailable(context: Context): Boolean =
        getEncoderPath(context) != null && getDecoderPath(context) != null

    suspend fun importEncoderFromUri(context: Context, uri: Uri): Result<String> =
        importFile(context, uri, "mobile_sam_encoder.onnx", KEY_ENCODER_PATH)

    suspend fun importDecoderFromUri(context: Context, uri: Uri): Result<String> =
        importFile(context, uri, "mobile_sam_decoder.onnx", KEY_DECODER_PATH)

    private suspend fun importFile(
        context: Context,
        uri: Uri,
        fileName: String,
        prefKey: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            unloadModels()
            val dir = File(context.filesDir, "seg_models")
            if (!dir.exists()) dir.mkdirs()
            val destFile = File(dir, fileName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
            } ?: return@withContext Result.failure(IllegalStateException("Could not open ONNX file."))
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(prefKey, destFile.absolutePath).apply()
            Result.success(destFile.absolutePath)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun unloadModels() {
        try { encoderSession?.close() } catch (_: Exception) {}
        try { decoderSession?.close() } catch (_: Exception) {}
        encoderSession = null
        decoderSession = null
        cachedEmbeddings = null
        cachedBitmapHash = 0
    }

    /**
     * Runs MobileSAM encoder (cached per bitmap) + decoder for the tapped (tapX, tapY)
     * in original bitmap coordinates, returning sampled mask points for the editor.
     */
    suspend fun segmentAtPoint(
        context: Context,
        bitmap: Bitmap,
        tapX: Float,
        tapY: Float
    ): Pair<List<Pair<Float, Float>>, String> = withContext(Dispatchers.Default) {
        val encPath = getEncoderPath(context)
        val decPath = getDecoderPath(context)
        if (encPath == null || decPath == null) {
            return@withContext emptyList<Pair<Float, Float>>() to
                "Import both MobileSAM Encoder & Decoder .onnx files in Auto tab, or use Erase brush."
        }

        try {
            val startMs = System.currentTimeMillis()
            val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }

            val hash = bitmap.hashCode() xor (bitmap.width * 31 + bitmap.height)
            if (cachedEmbeddings == null || cachedBitmapHash != hash) {
                if (encoderSession == null) {
                    encoderSession = env.createSession(encPath, opts)
                }
                val enc = encoderSession!!

                val encInputName = enc.inputNames.first()
                val encInfo = enc.inputInfo[encInputName]?.info as? ai.onnxruntime.TensorInfo
                val encShape = encInfo?.shape ?: longArrayOf(1, 3, SAM_INPUT_SIZE.toLong(), SAM_INPUT_SIZE.toLong())
                Log.i(TAG_SEG, "Encoder input=$encInputName shape=${encShape.contentToString()} type=${encInfo?.type}")

                // Aspect-preserving resize into 1024x1024 with bottom-right zero padding (SAM standard)
                val scale = SAM_INPUT_SIZE.toFloat() / maxOf(bitmap.width, bitmap.height)
                cachedScale = scale
                val newW = (bitmap.width * scale).toInt().coerceIn(1, SAM_INPUT_SIZE)
                val newH = (bitmap.height * scale).toInt().coerceIn(1, SAM_INPUT_SIZE)
                val resized = Bitmap.createScaledBitmap(bitmap, newW, newH, true)

                val pixels = IntArray(newW * newH)
                resized.getPixels(pixels, 0, newW, 0, 0, newW, newH)
                resized.recycle()

                val mean = floatArrayOf(123.675f, 116.28f, 103.53f)
                val std = floatArrayOf(58.395f, 57.12f, 57.375f)
                val plane = SAM_INPUT_SIZE * SAM_INPUT_SIZE

                val encTensor = if (encShape.size == 3 && encShape[2] == 3L) {
                    // Rank-3 HWC [H, W, 3] (e.g., Acly/MobileSAM)
                    val hwc = FloatArray(SAM_INPUT_SIZE * SAM_INPUT_SIZE * 3)
                    for (y in 0 until newH) {
                        for (x in 0 until newW) {
                            val c = pixels[y * newW + x]
                            val base = (y * SAM_INPUT_SIZE + x) * 3
                            hwc[base] = (Color.red(c) - mean[0]) / std[0]
                            hwc[base + 1] = (Color.green(c) - mean[1]) / std[1]
                            hwc[base + 2] = (Color.blue(c) - mean[2]) / std[2]
                        }
                    }
                    OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(hwc),
                        longArrayOf(SAM_INPUT_SIZE.toLong(), SAM_INPUT_SIZE.toLong(), 3L)
                    )
                } else if (encShape.size == 3) {
                    // Rank-3 CHW [3, H, W]
                    val chw = FloatArray(3 * plane)
                    for (y in 0 until newH) {
                        for (x in 0 until newW) {
                            val c = pixels[y * newW + x]
                            val dstIdx = y * SAM_INPUT_SIZE + x
                            chw[dstIdx] = (Color.red(c) - mean[0]) / std[0]
                            chw[plane + dstIdx] = (Color.green(c) - mean[1]) / std[1]
                            chw[2 * plane + dstIdx] = (Color.blue(c) - mean[2]) / std[2]
                        }
                    }
                    OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(chw),
                        longArrayOf(3L, SAM_INPUT_SIZE.toLong(), SAM_INPUT_SIZE.toLong())
                    )
                } else {
                    // Rank-4 NCHW [1, 3, H, W]
                    val nchw = FloatArray(3 * plane)
                    for (y in 0 until newH) {
                        for (x in 0 until newW) {
                            val c = pixels[y * newW + x]
                            val dstIdx = y * SAM_INPUT_SIZE + x
                            nchw[dstIdx] = (Color.red(c) - mean[0]) / std[0]
                            nchw[plane + dstIdx] = (Color.green(c) - mean[1]) / std[1]
                            nchw[2 * plane + dstIdx] = (Color.blue(c) - mean[2]) / std[2]
                        }
                    }
                    OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(nchw),
                        longArrayOf(1L, 3L, SAM_INPUT_SIZE.toLong(), SAM_INPUT_SIZE.toLong())
                    )
                }
                val encOut = enc.run(mapOf(encInputName to encTensor))
                val embTensor = encOut[0] as OnnxTensor
                val embBuf = embTensor.floatBuffer
                val embArr = FloatArray(embBuf.remaining())
                embBuf.get(embArr)
                encTensor.close()
                encOut.close()

                cachedEmbeddings = embArr
                cachedBitmapHash = hash
                // Free encoder session on 4 GB devices once embeddings are cached
                try { encoderSession?.close() } catch (_: Exception) {}
                encoderSession = null
            }

            if (decoderSession == null) {
                decoderSession = env.createSession(decPath, opts)
            }
            val dec = decoderSession!!

            val scaledX = tapX * cachedScale
            val scaledY = tapY * cachedScale
            val inputs = mutableMapOf<String, OnnxTensor>()
            val decInputNames = dec.inputNames.toList()

            for (name in decInputNames) {
                when {
                    name.contains("emb", ignoreCase = true) -> {
                        inputs[name] = OnnxTensor.createTensor(
                            env,
                            FloatBuffer.wrap(cachedEmbeddings!!),
                            longArrayOf(1, 256, 64, 64)
                        )
                    }
                    name.contains("coord", ignoreCase = true) -> {
                        inputs[name] = OnnxTensor.createTensor(
                            env,
                            FloatBuffer.wrap(floatArrayOf(scaledX, scaledY, 0f, 0f)),
                            longArrayOf(1, 2, 2)
                        )
                    }
                    name.contains("label", ignoreCase = true) -> {
                        inputs[name] = OnnxTensor.createTensor(
                            env,
                            FloatBuffer.wrap(floatArrayOf(1f, -1f)),
                            longArrayOf(1, 2)
                        )
                    }
                    name.contains("has_mask", ignoreCase = true) -> {
                        inputs[name] = OnnxTensor.createTensor(
                            env,
                            FloatBuffer.wrap(floatArrayOf(0f)),
                            longArrayOf(1)
                        )
                    }
                    name.contains("mask_input", ignoreCase = true) -> {
                        inputs[name] = OnnxTensor.createTensor(
                            env,
                            FloatBuffer.wrap(FloatArray(1 * 1 * 256 * 256)),
                            longArrayOf(1, 1, 256, 256)
                        )
                    }
                    name.contains("orig_im_size", ignoreCase = true) -> {
                        inputs[name] = OnnxTensor.createTensor(
                            env,
                            FloatBuffer.wrap(floatArrayOf(bitmap.height.toFloat(), bitmap.width.toFloat())),
                            longArrayOf(2)
                        )
                    }
                }
            }

            val decOut = dec.run(inputs)
            inputs.values.forEach { it.close() }

            val maskTensor = decOut[0] as OnnxTensor
            val maskShape = maskTensor.info.shape
            val maskH = maskShape[maskShape.size - 2].toInt()
            val maskW = maskShape[maskShape.size - 1].toInt()
            val maskBuf = maskTensor.floatBuffer
            val maskArr = FloatArray(maskBuf.remaining())
            maskBuf.get(maskArr)
            decOut.close()

            // Convert positive mask logits into sampled bitmap-space points
            val points = mutableListOf<Pair<Float, Float>>()
            val step = maxOf(1, minOf(maskW, maskH) / 64)
            for (my in 0 until maskH step step) {
                for (mx in 0 until maskW step step) {
                    if (maskArr[my * maskW + mx] > 0f) {
                        val ox = mx.toFloat() * bitmap.width / maskW
                        val oy = my.toFloat() * bitmap.height / maskH
                        points.add(ox to oy)
                    }
                }
            }

            val dur = System.currentTimeMillis() - startMs
            Log.i(TAG_SEG, "MobileSAM segmented ${points.size} pts in ${dur}ms")
            if (points.isEmpty()) {
                emptyList<Pair<Float, Float>>() to "No object mask found at tap. Try tapping closer to center."
            } else {
                points to "Object selected (${dur}ms). Tap Erase or refine with brush."
            }
        } catch (t: Throwable) {
            Log.e(TAG_SEG, "MobileSAM failed: ${t.message}", t)
            emptyList<Pair<Float, Float>>() to "Segmentation error: ${t.javaClass.simpleName}"
        }
    }

    /**
     * Runs MobileSAM decoder over a 3x3 grid using cached embeddings to find distinct objects.
     */
    suspend fun findAllObjects(
        context: Context,
        bitmap: Bitmap
    ): Pair<List<DetectedObjectMask>, String> = withContext(Dispatchers.Default) {
        if (!isAvailable(context)) {
            return@withContext emptyList<DetectedObjectMask>() to "Import MobileSAM Encoder & Decoder first."
        }
        val candidates = mutableListOf<DetectedObjectMask>()
        val grid = listOf(0.2f, 0.4f, 0.6f, 0.8f)
        var nextId = 1
        // Max sampled grid points (~64x64 = 4096). Reject >50% (background/whole-image) and <10 (noise).
        val maxSamples = 64 * 64
        for (gy in grid) {
            for (gx in grid) {
                val tx = bitmap.width * gx
                val ty = bitmap.height * gy
                val (pts, _) = segmentAtPoint(context, bitmap, tx, ty)
                if (pts.size in 10..(maxSamples * 0.50f).toInt()) {
                    val avgX = pts.map { it.first }.average().toFloat()
                    val avgY = pts.map { it.second }.average().toFloat()
                    val ptsSet = pts.map { (it.first.toInt() / 16) to (it.second.toInt() / 16) }.toSet()
                    val isDuplicate = candidates.any { existing ->
                        val exSet = existing.points.map { (it.first.toInt() / 16) to (it.second.toInt() / 16) }.toSet()
                        val inter = ptsSet.intersect(exSet).size
                        val union = ptsSet.union(exSet).size.coerceAtLeast(1)
                        (inter.toFloat() / union) > 0.40f
                    }
                    if (!isDuplicate) {
                        candidates.add(DetectedObjectMask(nextId++, avgX, avgY, pts))
                        if (candidates.size >= 6) break
                    }
                }
            }
            if (candidates.size >= 6) break
        }
        if (candidates.isEmpty()) {
            emptyList<DetectedObjectMask>() to "No distinct objects found. Tap an object directly."
        } else {
            candidates to "Found ${candidates.size} object(s). Tap chips to toggle."
        }
    }
}

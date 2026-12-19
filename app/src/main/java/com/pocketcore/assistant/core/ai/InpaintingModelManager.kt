package com.pocketcore.assistant.core.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Log
import com.pocketcore.assistant.core.cleaner.MagicEraserHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer

enum class InpaintingModelStatus {
    NOT_IMPORTED,
    IMPORTED,
    VALIDATING,
    READY,
    FAILED
}

/**
 * Manages the optional local ONNX Image Inpainting model (e.g. LaMa FP32/INT8)
 * with automatic fallback to MagicEraserHelper neighborhood inpainting.
 */
object InpaintingModelManager {

    private const val TAG_INPAINT = "SCOUT_INPAINT"
    private const val PREFS_NAME = "scout_prefs"
    private const val KEY_INPAINT_MODEL_PATH = "local_inpaint_model_path"

    private var ortEnv: OrtEnvironment? = null
    private var ortSession: OrtSession? = null
    private var loadedPath: String? = null

    @Volatile
    var currentStatus: InpaintingModelStatus = InpaintingModelStatus.NOT_IMPORTED
        private set

    fun refreshStatus(context: Context): InpaintingModelStatus {
        val path = getModelPath(context)
        currentStatus = when {
            path == null -> InpaintingModelStatus.NOT_IMPORTED
            ortSession != null && loadedPath == path -> InpaintingModelStatus.READY
            else -> InpaintingModelStatus.IMPORTED
        }
        return currentStatus
    }

    fun getModelPath(context: Context): String? {
        val path = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_INPAINT_MODEL_PATH, null)
        return if (path != null && File(path).exists()) path else null
    }

    fun getModelName(context: Context): String? = getModelPath(context)?.let { File(it).name }

    fun getModelSizeMb(context: Context): Long {
        val path = getModelPath(context) ?: return 0L
        return File(path).length() / (1024 * 1024)
    }

    fun isModelLoaded(): Boolean = ortSession != null

    suspend fun importModelFromUri(context: Context, uri: Uri, displayName: String?): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                unloadModel()
                val dir = File(context.filesDir, "inpaint_models")
                if (!dir.exists()) dir.mkdirs()
                dir.listFiles()?.forEach { it.delete() }

                val safeName = (displayName ?: "lama_inpaint.onnx").replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val destFile = File(dir, safeName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Could not open selected ONNX file."))

                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(KEY_INPAINT_MODEL_PATH, destFile.absolutePath).apply()
                Result.success(destFile.absolutePath)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun removeModel(context: Context) {
        unloadModel()
        getModelPath(context)?.let { File(it).delete() }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_INPAINT_MODEL_PATH).apply()
    }

    fun unloadModel() {
        try {
            ortSession?.close()
        } catch (_: Exception) {}
        ortSession = null
        loadedPath = null
    }

    /**
     * Runs AI inpainting if an ONNX model is imported and resources permit,
     * otherwise falls back cleanly to MagicEraserHelper.
     */
    suspend fun inpaint(
        context: Context,
        source: Bitmap,
        maskPoints: List<Pair<Float, Float>>,
        brushRadiusPx: Float
    ): Pair<Bitmap, String> {
        val modelPath = getModelPath(context)
        if (modelPath == null) {
            Log.i(TAG_INPAINT, "ONNX model not imported; using Legacy Inpainting fallback.")
            val fallback = MagicEraserHelper.inpaintBitmap(source, maskPoints, brushRadiusPx)
            return fallback to "Legacy Fallback (No .onnx model imported)"
        }
        if (!AiResourceCoordinator.prepareForImageAi(context)) {
            Log.w(TAG_INPAINT, "Low memory; using Legacy Inpainting fallback.")
            val fallback = MagicEraserHelper.inpaintBitmap(source, maskPoints, brushRadiusPx)
            return fallback to "Legacy Fallback (Low RAM)"
        }

        return withContext(Dispatchers.Default) {
            try {
                val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
                if (ortSession == null || loadedPath != modelPath) {
                    unloadModel()
                    val opts = OrtSession.SessionOptions().apply {
                        setIntraOpNumThreads(2)
                    }
                    ortSession = env.createSession(modelPath, opts)
                    loadedPath = modelPath
                }

                val session = ortSession!!
                // Standard LaMa input size: 512x512
                val targetSize = 512
                val scaled = Bitmap.createScaledBitmap(source, targetSize, targetSize, true)
                val imgData = FloatArray(1 * 3 * targetSize * targetSize)
                val maskData = FloatArray(1 * 1 * targetSize * targetSize)

                val scaleX = targetSize.toFloat() / source.width
                val scaleY = targetSize.toFloat() / source.height
                // Slight 15% mask dilation improves LaMa boundary coverage in a single pass
                val dilatedRadius = brushRadiusPx * 1.15f
                val scaledRadius = (dilatedRadius * scaleX).coerceAtLeast(5f)
                val rSq = scaledRadius * scaledRadius

                val pixels = IntArray(targetSize * targetSize)
                scaled.getPixels(pixels, 0, targetSize, 0, 0, targetSize, targetSize)

                for (y in 0 until targetSize) {
                    for (x in 0 until targetSize) {
                        val idx = y * targetSize + x
                        val c = pixels[idx]
                        imgData[idx] = Color.red(c) / 255f
                        imgData[targetSize * targetSize + idx] = Color.green(c) / 255f
                        imgData[2 * targetSize * targetSize + idx] = Color.blue(c) / 255f
                    }
                }

                for ((cx, cy) in maskPoints) {
                    val sx = cx * scaleX
                    val sy = cy * scaleY
                    val minX = (sx - scaledRadius).toInt().coerceIn(0, targetSize - 1)
                    val maxX = (sx + scaledRadius).toInt().coerceIn(0, targetSize - 1)
                    val minY = (sy - scaledRadius).toInt().coerceIn(0, targetSize - 1)
                    val maxY = (sy + scaledRadius).toInt().coerceIn(0, targetSize - 1)
                    for (y in minY..maxY) {
                        val dy = y - sy
                        for (x in minX..maxX) {
                            val dx = x - sx
                            if (dx * dx + dy * dy <= rSq) {
                                maskData[y * targetSize + x] = 1f
                            }
                        }
                    }
                }

                val imgTensor = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(imgData),
                    longArrayOf(1, 3, targetSize.toLong(), targetSize.toLong())
                )
                val maskTensor = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(maskData),
                    longArrayOf(1, 1, targetSize.toLong(), targetSize.toLong())
                )

                val inputNames = session.inputNames.toList()
                val inputs = mapOf(
                    inputNames[0] to imgTensor,
                    inputNames[1] to maskTensor
                )
                val outputs = session.run(inputs)
                val outTensor = outputs[0] as OnnxTensor
                val outBuf = outTensor.floatBuffer
                val outArr = FloatArray(outBuf.remaining())
                outBuf.get(outArr)

                imgTensor.close()
                maskTensor.close()
                outputs.close()

                // Diagnostic statistics on output tensor
                var minVal = Float.POSITIVE_INFINITY
                var maxVal = Float.NEGATIVE_INFINITY
                var sumVal = 0.0
                var inUnitRange = 0
                var invalidCount = 0
                for (v in outArr) {
                    if (v.isNaN() || v.isInfinite()) {
                        invalidCount++
                    } else {
                        if (v < minVal) minVal = v
                        if (v > maxVal) maxVal = v
                        sumVal += v
                        if (v in 0f..1f) inUnitRange++
                    }
                }
                val validCount = (outArr.size - invalidCount).coerceAtLeast(1)
                val meanVal = (sumVal / validCount).toFloat()
                val unitPct = (inUnitRange * 100f / outArr.size)
                val first30 = outArr.take(30).joinToString(",") { "%.3f".format(it) }
                Log.i(TAG_INPAINT, "Output stats: len=${outArr.size} min=$minVal max=$maxVal mean=$meanVal unitPct=$unitPct% invalid=$invalidCount")
                Log.i(TAG_INPAINT, "Output first30: [$first30]")

                if (invalidCount > 0 || maxVal <= minVal + 1e-4f) {
                    Log.e(TAG_INPAINT, "Invalid or uniform ONNX output; preserving original image.")
                    return@withContext source to "AI Inpainting Failed (Invalid/uniform output: min=$minVal max=$maxVal)"
                }

                // Auto-detect [0..255] vs [0..1] output range (Carve/LaMa-ONNX outputs [0..255])
                val is255Range = maxVal > 2.0f
                val outPixels = IntArray(targetSize * targetSize)
                for (i in 0 until targetSize * targetSize) {
                    val rRaw = outArr[i]
                    val gRaw = outArr[targetSize * targetSize + i]
                    val bRaw = outArr[2 * targetSize * targetSize + i]
                    val r = if (is255Range) rRaw.coerceIn(0f, 255f).toInt() else (rRaw.coerceIn(0f, 1f) * 255f).toInt()
                    val g = if (is255Range) gRaw.coerceIn(0f, 255f).toInt() else (gRaw.coerceIn(0f, 1f) * 255f).toInt()
                    val b = if (is255Range) bRaw.coerceIn(0f, 255f).toInt() else (bRaw.coerceIn(0f, 1f) * 255f).toInt()
                    outPixels[i] = Color.rgb(r, g, b)
                }

                val outSmall = Bitmap.createBitmap(outPixels, targetSize, targetSize, Bitmap.Config.ARGB_8888)
                val scaledBack = Bitmap.createScaledBitmap(outSmall, source.width, source.height, true)

                // Composite ONLY the masked pixels onto the original sharp bitmap so unmasked areas stay 100% untouched
                val result = source.copy(Bitmap.Config.ARGB_8888, true)
                val rOrigSq = dilatedRadius * dilatedRadius
                for ((cx, cy) in maskPoints) {
                    val minX = (cx - dilatedRadius).toInt().coerceIn(0, result.width - 1)
                    val maxX = (cx + dilatedRadius).toInt().coerceIn(0, result.width - 1)
                    val minY = (cy - dilatedRadius).toInt().coerceIn(0, result.height - 1)
                    val maxY = (cy + dilatedRadius).toInt().coerceIn(0, result.height - 1)
                    for (y in minY..maxY) {
                        val dy = y - cy
                        for (x in minX..maxX) {
                            val dx = x - cx
                            if (dx * dx + dy * dy <= rOrigSq) {
                                result.setPixel(x, y, scaledBack.getPixel(x, y))
                            }
                        }
                    }
                }
                outSmall.recycle()
                scaledBack.recycle()
                currentStatus = InpaintingModelStatus.READY
                result to "AI Inpainting (ONNX)"
            } catch (t: Throwable) {
                Log.e(TAG_INPAINT, "ONNX inference failed: ${t.message}", t)
                currentStatus = InpaintingModelStatus.FAILED
                val fallback = MagicEraserHelper.inpaintBitmap(source, maskPoints, brushRadiusPx)
                fallback to "Legacy Fallback (ONNX error: ${t.javaClass.simpleName})"
            }
        }
    }

    /**
     * Validates the imported ONNX model's input/output tensors and runs a real 512x512 test inference.
     */
    suspend fun validateAndTestModel(context: Context): String = withContext(Dispatchers.Default) {
        val path = getModelPath(context)
            ?: return@withContext "Status: NOT_IMPORTED\nNo .onnx model file imported."
        currentStatus = InpaintingModelStatus.VALIDATING
        val sb = StringBuilder()
        sb.append("File: ${File(path).name} (${getModelSizeMb(context)} MB)\n")
        val startMs = System.currentTimeMillis()
        try {
            val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            unloadModel()
            val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
            val session = env.createSession(path, opts)
            ortSession = session
            loadedPath = path

            val inputsDesc = session.inputInfo.entries.joinToString { "${it.key}:${it.value.info}" }
            val outputsDesc = session.outputInfo.entries.joinToString { "${it.key}:${it.value.info}" }
            sb.append("Inputs: $inputsDesc\n")
            sb.append("Outputs: $outputsDesc\n")

            val inputNames = session.inputNames.toList()
            if (inputNames.size < 2) {
                currentStatus = InpaintingModelStatus.FAILED
                return@withContext "${sb}Status: FAILED\nExpected 2 inputs (image + mask), found ${inputNames.size}."
            }

            val targetSize = 512
            val imgTensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(FloatArray(1 * 3 * targetSize * targetSize)),
                longArrayOf(1, 3, targetSize.toLong(), targetSize.toLong())
            )
            val maskTensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(FloatArray(1 * 1 * targetSize * targetSize)),
                longArrayOf(1, 1, targetSize.toLong(), targetSize.toLong())
            )
            val outputs = session.run(mapOf(inputNames[0] to imgTensor, inputNames[1] to maskTensor))
            imgTensor.close()
            maskTensor.close()
            outputs.close()

            val dur = System.currentTimeMillis() - startMs
            currentStatus = InpaintingModelStatus.READY
            sb.append("Test Inference: PASS (${dur} ms)\nStatus: READY")
        } catch (t: Throwable) {
            currentStatus = InpaintingModelStatus.FAILED
            sb.append("Status: FAILED\nError: ${t.javaClass.simpleName}: ${t.message}")
        }
        sb.toString()
    }
}

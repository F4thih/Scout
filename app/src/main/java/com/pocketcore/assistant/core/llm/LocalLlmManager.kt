package com.pocketcore.assistant.core.llm

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.ProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Manages the offline MediaPipe LlmInference lifecycle with low-RAM guardrails
 * and automatic idle unloading to keep battery & memory usage minimal on 2-4 GB RAM devices.
 */
object LocalLlmManager {

    private const val PREFS_NAME = "scout_prefs"
    private const val KEY_MODEL_PATH = "local_llm_model_path"
    private const val KEY_AI_FALLBACK = "local_llm_fallback_enabled"
    private const val IDLE_UNLOAD_MS = 120_000L // 2 minutes

    private const val TAG_LLM = "SCOUT_LLM"
    private const val TAG_MODEL = "SCOUT_MODEL"
    private const val TAG_MEMORY = "SCOUT_MEMORY"

    private val initMutex = Mutex()
    private val generationCounter = AtomicLong(0L)
    @Volatile
    private var activeInferenceDeferred: CompletableDeferred<Unit>? = null
    private var llmInference: LlmInference? = null
    private var loadedModelPath: String? = null
    private var idleUnloadJob: Job? = null
    private var timeoutJob: Job? = null
    @Volatile
    private var isGenerating = false

    @Volatile
    var lastLoadTimeMs: Long = 0L
        private set

    @Volatile
    var lastInferenceTimeMs: Long = 0L
        private set

    fun getModelPath(context: Context): String? {
        val path = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_MODEL_PATH, null)
        return if (path != null && File(path).exists()) path else null
    }

    fun getModelName(context: Context): String? {
        return getModelPath(context)?.let { File(it).name }
    }

    fun isModelLoaded(): Boolean = llmInference != null

    fun isAiFallbackEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AI_FALLBACK, true)
    }

    fun setAiFallbackEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AI_FALLBACK, enabled).apply()
    }

    suspend fun importModelFromUri(context: Context, uri: Uri, displayName: String?): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                unloadModel()
                val dir = File(context.filesDir, "llm_models")
                if (!dir.exists()) dir.mkdirs()
                // Clean old models to save storage on low-end devices
                dir.listFiles()?.forEach { it.delete() }

                val safeName = (displayName ?: "scout_model.task").replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val destFile = File(dir, safeName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Could not open selected file."))

                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(KEY_MODEL_PATH, destFile.absolutePath).apply()

                Result.success(destFile.absolutePath)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun removeModel(context: Context) {
        unloadModel()
        getModelPath(context)?.let { File(it).delete() }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_MODEL_PATH).apply()
    }

    fun hasEnoughRam(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val availMb = memInfo.availMem / (1024 * 1024)
        return !memInfo.lowMemory && availMb >= 600
    }

    fun generateStream(
        context: Context,
        prompt: String,
        scope: CoroutineScope,
        onPartial: (String) -> Unit,
        onComplete: () -> Unit,
        onError: (String) -> Unit
    ) {
        val modelPath = getModelPath(context)
        if (modelPath == null) {
            onError("No offline AI model selected. Add a .task model in Settings -> Local AI Model.")
            return
        }
        if (!com.pocketcore.assistant.core.ai.AiResourceCoordinator.prepareForTextLlm(context)) {
            onError("Device RAM is currently too low to load the AI model safely. Close background apps and try again.")
            return
        }

        idleUnloadJob?.cancel()
        timeoutJob?.cancel()
        val myGenId = generationCounter.incrementAndGet()
        isGenerating = true

        // Watchdog timeout so UI never hangs indefinitely if MediaPipe stalls
        timeoutJob = scope.launch(Dispatchers.Main) {
            delay(65_000L)
            if (isGenerating && generationCounter.get() == myGenId) {
                isGenerating = false
                onError("AI generation timed out after 65s. Try a shorter document or Lite profile.")
            }
        }

        scope.launch(Dispatchers.IO) {
            try {
                // Serialize native MediaPipe invocations: wait for any cancelled/previous invocation to finish done=True
                val prev = activeInferenceDeferred
                if (prev != null && !prev.isCompleted) {
                    Log.i(TAG_LLM, "Waiting for previous native invocation to finish before starting #$myGenId")
                    val finished = withTimeoutOrNull(8_000L) { prev.await() }
                    if (finished == null) {
                        Log.w(TAG_LLM, "Previous invocation did not finish in 8s; resetting session")
                        closeInferenceOnly()
                    }
                }

                if (generationCounter.get() != myGenId) {
                    return@launch
                }

                initMutex.withLock {
                    if (llmInference == null || loadedModelPath != modelPath) {
                        closeInferenceOnly()
                        val modelFile = File(modelPath)
                        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                        val memInfo = ActivityManager.MemoryInfo()
                        am.getMemoryInfo(memInfo)
                        val availMb = memInfo.availMem / (1024 * 1024)
                        val heapUsedMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)

                        Log.i(TAG_MODEL, "Init start: path=$modelPath exists=${modelFile.exists()} sizeBytes=${modelFile.length()}")
                        Log.i(TAG_MEMORY, "Before load: availRam=${availMb}MB heapUsed=${heapUsedMb}MB")

                        val loadStart = System.currentTimeMillis()
                        val options = LlmInference.LlmInferenceOptions.builder()
                            .setModelPath(modelPath)
                            .setMaxTokens(768)
                            .setPreferredBackend(LlmInference.Backend.CPU)
                            .build()

                        llmInference = LlmInference.createFromOptions(context, options)
                        loadedModelPath = modelPath
                        lastLoadTimeMs = System.currentTimeMillis() - loadStart
                        Log.i(TAG_LLM, "Model initialized in ${lastLoadTimeMs}ms")
                    }
                }

                val myDeferred = CompletableDeferred<Unit>()
                activeInferenceDeferred = myDeferred
                val inferStart = System.currentTimeMillis()

                llmInference?.generateResponseAsync(
                    prompt,
                    ProgressListener { partialResult, done ->
                        if (done) {
                            myDeferred.complete(Unit)
                        }
                        if (!isGenerating || generationCounter.get() != myGenId) {
                            return@ProgressListener
                        }
                        scope.launch(Dispatchers.Main) {
                            if (generationCounter.get() != myGenId) return@launch
                            if (partialResult.isNotEmpty()) {
                                onPartial(partialResult)
                            }
                            if (done) {
                                timeoutJob?.cancel()
                                isGenerating = false
                                lastInferenceTimeMs = System.currentTimeMillis() - inferStart
                                scheduleIdleUnload(scope)
                                onComplete()
                            }
                        }
                    }
                ) ?: run {
                    myDeferred.complete(Unit)
                    timeoutJob?.cancel()
                    isGenerating = false
                    withContext(Dispatchers.Main) {
                        onError("Failed to initialize local AI session.")
                    }
                }
            } catch (e: OutOfMemoryError) {
                Log.e(TAG_MEMORY, "OutOfMemoryError during LLM init/inference", e)
                timeoutJob?.cancel()
                isGenerating = false
                unloadModel()
                withContext(Dispatchers.Main) {
                    onError("Not enough free RAM to run this model.")
                }
            } catch (e: Exception) {
                Log.e(TAG_LLM, "LLM init/inference exception: ${e.message}", e)
                timeoutJob?.cancel()
                isGenerating = false
                withContext(Dispatchers.Main) {
                    onError(e.message ?: "Failed to run local AI model.")
                }
            }
        }
    }

    fun stopGeneration() {
        Log.i(TAG_LLM, "Stop requested for generation #${generationCounter.get()}")
        generationCounter.incrementAndGet()
        timeoutJob?.cancel()
        isGenerating = false
    }

    private fun scheduleIdleUnload(scope: CoroutineScope) {
        idleUnloadJob?.cancel()
        idleUnloadJob = scope.launch(Dispatchers.IO) {
            delay(IDLE_UNLOAD_MS)
            unloadModel()
        }
    }

    private fun closeInferenceOnly() {
        try {
            llmInference?.close()
        } catch (_: Exception) {}
        llmInference = null
        loadedModelPath = null
    }

    fun unloadModel() {
        Log.i(TAG_LLM, "Unloading model")
        idleUnloadJob?.cancel()
        timeoutJob?.cancel()
        isGenerating = false
        closeInferenceOnly()
    }

    /**
     * Diagnostic action: verifies file existence, size, SHA-256, available RAM,
     * attempts MediaPipe initialization, records duration, and safely releases the model.
     */
    suspend fun testLocalModel(context: Context): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val path = getModelPath(context)
        if (path == null) {
            return@withContext "Status: FAIL\nReason: No .task model file imported."
        }
        val file = File(path)
        sb.append("Path: $path\n")
        sb.append("Exists: ${file.exists()}, Readable: ${file.canRead()}\n")
        sb.append("Size: ${file.length()} bytes (${file.length() / (1024 * 1024)} MB)\n")

        val sha256 = try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { fis ->
                val buf = ByteArray(64 * 1024)
                var read: Int
                while (fis.read(buf).also { read = it } != -1) {
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }.take(16) + "..."
        } catch (e: Exception) {
            "Error (${e.message})"
        }
        sb.append("SHA-256 (prefix): $sha256\n")

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val availMb = memInfo.availMem / (1024 * 1024)
        sb.append("Available RAM: ${availMb} MB (lowMemory=${memInfo.lowMemory})\n")

        val startMs = System.currentTimeMillis()
        try {
            initMutex.withLock {
                closeInferenceOnly()
                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(path)
                    .setMaxTokens(768)
                    .setPreferredBackend(LlmInference.Backend.CPU)
                    .build()
                val testInstance = LlmInference.createFromOptions(context, options)
                val dur = System.currentTimeMillis() - startMs
                testInstance.close()
                sb.append("Init Result: PASS (${dur} ms)")
            }
        } catch (t: Throwable) {
            val dur = System.currentTimeMillis() - startMs
            Log.e(TAG_LLM, "Diagnostic init failed after ${dur}ms", t)
            sb.append("Init Result: FAIL (${dur} ms)\nError: ${t.javaClass.simpleName}: ${t.message}")
        }
        sb.toString()
    }
}

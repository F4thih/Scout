package com.pocketcore.assistant.core.ai

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

object BundledModelExtractor {
    private const val PREFS_NAME = "scout_prefs"
    private val _isExtracting = MutableStateFlow(false)
    val isExtracting: StateFlow<Boolean> = _isExtracting.asStateFlow()

    private data class BundledModelSpec(
        val fileName: String,
        val targetSubDir: String,
        val prefKey: String
    )

    private val modelSpecs = listOf(
        BundledModelSpec("gemma3-1b-it-int4.task", "llm_models", "local_llm_model_path"),
        BundledModelSpec("lama_fp32.onnx", "inpaint_models", "local_inpaint_model_path"),
        BundledModelSpec("mobile_sam_image_encoder.onnx", "seg_models", "local_seg_encoder_path"),
        BundledModelSpec("sam_mask_decoder_single.onnx", "seg_models", "local_seg_decoder_path")
    )

    fun extractIfNeeded(context: Context) {
        val assetFiles = try {
            context.assets.list("bundled_models")?.toSet() ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
        if (assetFiles.isEmpty()) return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _isExtracting.value = true
        try {
            for (spec in modelSpecs) {
            if (!assetFiles.contains(spec.fileName)) continue
            val outDir = File(context.filesDir, spec.targetSubDir)
            if (!outDir.exists()) outDir.mkdirs()
            val outFile = File(outDir, spec.fileName)

            if (!outFile.exists() || outFile.length() == 0L) {
                val tmpFile = File(outDir, "${spec.fileName}.tmp")
                try {
                    context.assets.open("bundled_models/${spec.fileName}").use { input ->
                        tmpFile.outputStream().use { output ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        }
                    }
                    if (outFile.exists()) outFile.delete()
                    tmpFile.renameTo(outFile)
                } catch (_: Exception) {
                    if (tmpFile.exists()) tmpFile.delete()
                }
            }

            if (outFile.exists() && outFile.length() > 0L) {
                val existing = prefs.getString(spec.prefKey, null)
                if (existing.isNullOrBlank() || !File(existing).exists()) {
                    prefs.edit().putString(spec.prefKey, outFile.absolutePath).apply()
                }
            }
        }
        } finally {
            _isExtracting.value = false
        }
    }
}

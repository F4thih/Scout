package com.pocketcore.assistant.core.ai

import android.content.Context
import java.io.File

object BundledModelExtractor {
    private val modelTargets = mapOf(
        "gemma3-1b-it-int4.task" to "llm_models",
        "lama_fp32.onnx" to "inpaint_models",
        "mobile_sam_image_encoder.onnx" to "seg_models",
        "sam_mask_decoder_single.onnx" to "seg_models"
    )

    fun extractIfNeeded(context: Context) {
        val assetFiles = try {
            context.assets.list("bundled_models")?.toSet() ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
        if (assetFiles.isEmpty()) return

        for ((fileName, targetSubDir) in modelTargets) {
            if (!assetFiles.contains(fileName)) continue
            val outDir = File(context.filesDir, targetSubDir)
            if (!outDir.exists()) outDir.mkdirs()
            val outFile = File(outDir, fileName)
            if (outFile.exists() && outFile.length() > 0L) continue

            val tmpFile = File(outDir, "$fileName.tmp")
            try {
                context.assets.open("bundled_models/$fileName").use { input ->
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
    }
}

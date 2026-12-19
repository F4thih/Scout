package com.pocketcore.assistant.core.cleaner

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 100% offline, low-RAM Magic Eraser using iterative multi-pass neighborhood inpainting.
 * Runs locally on Android Bitmap without internet or heavy ML models.
 */
object MagicEraserHelper {

    suspend fun inpaintBitmap(
        source: Bitmap,
        maskPoints: List<Pair<Float, Float>>,
        brushRadiusPx: Float
    ): Bitmap = withContext(Dispatchers.Default) {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        val mask = BooleanArray(width * height)
        val rSq = brushRadiusPx * brushRadiusPx

        for ((cx, cy) in maskPoints) {
            val minX = (cx - brushRadiusPx).toInt().coerceIn(0, width - 1)
            val maxX = (cx + brushRadiusPx).toInt().coerceIn(0, width - 1)
            val minY = (cy - brushRadiusPx).toInt().coerceIn(0, height - 1)
            val maxY = (cy + brushRadiusPx).toInt().coerceIn(0, height - 1)
            for (y in minY..maxY) {
                val dy = y - cy
                for (x in minX..maxX) {
                    val dx = x - cx
                    if (dx * dx + dy * dy <= rSq) {
                        mask[y * width + x] = true
                    }
                }
            }
        }

        // Iterative diffusion inpainting from known boundary pixels inward
        val remaining = mask.copyOf()
        val nextPixels = pixels.copyOf()
        val maxPasses = (brushRadiusPx * 2.5f).toInt().coerceIn(12, 80)

        for (pass in 0 until maxPasses) {
            var changed = false
            val newlyFilled = mutableListOf<Int>()
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val idx = y * width + x
                    if (!remaining[idx]) continue

                    var rSum = 0
                    var gSum = 0
                    var bSum = 0
                    var count = 0

                    for (ny in (y - 1).coerceAtLeast(0)..(y + 1).coerceAtMost(height - 1)) {
                        for (nx in (x - 1).coerceAtLeast(0)..(x + 1).coerceAtMost(width - 1)) {
                            val nIdx = ny * width + nx
                            if (!remaining[nIdx]) {
                                val c = pixels[nIdx]
                                rSum += Color.red(c)
                                gSum += Color.green(c)
                                bSum += Color.blue(c)
                                count++
                            }
                        }
                    }

                    if (count > 0) {
                        nextPixels[idx] = Color.rgb(rSum / count, gSum / count, bSum / count)
                        newlyFilled.add(idx)
                        changed = true
                    }
                }
            }
            if (!changed) break
            for (idx in newlyFilled) {
                pixels[idx] = nextPixels[idx]
                remaining[idx] = false
            }
        }

        Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    suspend fun saveBitmapToGallery(context: Context, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
        try {
            val filename = "scout_erased_${System.currentTimeMillis()}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Scout")
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}

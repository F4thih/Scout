package com.pocketcore.assistant.core.cleaner

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CleanableImage(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val reason: String
)

object ImageCleanerHelper {

    suspend fun scanClutterImages(context: Context): List<CleanableImage> = withContext(Dispatchers.IO) {
        val results = mutableListOf<CleanableImage>()
        val seenSizeDims = mutableMapOf<String, Long>()

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.RELATIVE_PATH
        )

        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val pathCol = cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)

                var count = 0
                while (cursor.moveToNext() && count < 500) {
                    count++
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "image.jpg"
                    val size = cursor.getLong(sizeCol)
                    val width = cursor.getInt(widthCol)
                    val height = cursor.getInt(heightCol)
                    val relPath = if (pathCol >= 0) cursor.getString(pathCol) ?: "" else ""

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id
                    )

                    val sig = "${size}_${width}x${height}"
                    val isDuplicate = seenSizeDims.containsKey(sig) && size > 0
                    if (!seenSizeDims.containsKey(sig)) {
                        seenSizeDims[sig] = id
                    }

                    val isScreenshot = relPath.contains("Screenshot", ignoreCase = true) ||
                        name.startsWith("Screenshot", ignoreCase = true)
                    val isLarge = size >= 3L * 1024L * 1024L

                    val reason = when {
                        isDuplicate -> "Possible Duplicate"
                        isScreenshot -> "Screenshot"
                        isLarge -> "Large (${size / (1024 * 1024)} MB)"
                        else -> null
                    }

                    if (reason != null) {
                        results.add(
                            CleanableImage(
                                id = id,
                                uri = contentUri,
                                displayName = name,
                                sizeBytes = size,
                                reason = reason
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        results
    }
}

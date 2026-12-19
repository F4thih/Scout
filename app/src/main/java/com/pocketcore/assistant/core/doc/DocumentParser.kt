package com.pocketcore.assistant.core.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.zip.ZipInputStream

data class DocumentPage(
    val pageNumber: Int,
    val text: String
)

data class ParsedDocument(
    val uri: Uri? = null,
    val title: String,
    val extension: String,
    val pages: List<DocumentPage>,
    val isScannedPdf: Boolean = false
) {
    val totalPages: Int get() = pages.size
    val fullTextPreview: String
        get() = pages.joinToString("\n\n") { "[Page ${it.pageNumber}]\n${it.text}" }
}

data class DocumentChunk(
    val pageNumber: Int,
    val text: String
)

object DocumentParser {

    fun getFileName(context: Context, uri: Uri): String {
        var name = "Document"
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    name = cursor.getString(idx) ?: name
                }
            }
        } catch (_: Exception) {}
        return name
    }

    suspend fun parseDocument(context: Context, uri: Uri): Result<ParsedDocument> = withContext(Dispatchers.IO) {
        try {
            val title = getFileName(context, uri)
            val ext = title.substringAfterLast('.', "").lowercase()
            val mime = context.contentResolver.getType(uri)?.lowercase() ?: ""

            val pages: List<DocumentPage> = when {
                ext == "pdf" || mime.contains("pdf") -> parsePdf(context, uri)
                ext == "docx" || mime.contains("wordprocessingml") -> parseDocx(context, uri)
                ext == "pptx" || mime.contains("presentationml") -> parsePptx(context, uri)
                ext == "xlsx" || mime.contains("spreadsheetml") -> parseXlsx(context, uri)
                else -> parsePlainText(context, uri)
            }

            val totalChars = pages.sumOf { it.text.trim().length }
            val isScanned = (ext == "pdf" || mime.contains("pdf")) && pages.isNotEmpty() && totalChars < 40

            Result.success(
                ParsedDocument(
                    uri = uri,
                    title = title,
                    extension = ext.ifBlank { "txt" },
                    pages = pages,
                    isScannedPdf = isScanned
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parsePdf(context: Context, uri: Uri): List<DocumentPage> {
        PDFBoxResourceLoader.init(context.applicationContext)
        val pages = mutableListOf<DocumentPage>()
        context.contentResolver.openInputStream(uri)?.use { stream ->
            PDDocument.load(stream).use { doc ->
                val stripper = PDFTextStripper()
                val total = doc.numberOfPages.coerceAtMost(80) // Bounded for low-RAM safety
                for (i in 1..total) {
                    stripper.startPage = i
                    stripper.endPage = i
                    val text = stripper.getText(doc)?.trim() ?: ""
                    pages.add(DocumentPage(pageNumber = i, text = text))
                }
            }
        }
        return pages
    }

    private fun parseDocx(context: Context, uri: Uri): List<DocumentPage> {
        val sb = StringBuilder()
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ZipInputStream(stream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name == "word/document.xml") {
                        val xml = zis.bufferedReader().readText()
                        sb.append(extractXmlText(xml, "t"))
                        break
                    }
                    entry = zis.nextEntry
                }
            }
        }
        return splitIntoVirtualPages(sb.toString())
    }

    private fun parsePptx(context: Context, uri: Uri): List<DocumentPage> {
        val slides = mutableListOf<Pair<Int, String>>()
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ZipInputStream(stream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name.startsWith("ppt/slides/slide") && entry.name.endsWith(".xml")) {
                        val num = entry.name.removePrefix("ppt/slides/slide").removeSuffix(".xml").toIntOrNull() ?: 1
                        val xml = zis.bufferedReader().readText()
                        slides.add(num to extractXmlText(xml, "t"))
                    }
                    entry = zis.nextEntry
                }
            }
        }
        return slides.sortedBy { it.first }.map { DocumentPage(it.first, it.second) }
    }

    private fun parseXlsx(context: Context, uri: Uri): List<DocumentPage> {
        val sharedStrings = mutableListOf<String>()
        val sheets = mutableListOf<Pair<Int, String>>()
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ZipInputStream(stream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    when {
                        entry.name == "xl/sharedStrings.xml" -> {
                            val xml = zis.bufferedReader().readText()
                            sharedStrings.addAll(extractXmlText(xml, "t").lines().filter { it.isNotBlank() })
                        }
                        entry.name.startsWith("xl/worksheets/sheet") && entry.name.endsWith(".xml") -> {
                            val num = entry.name.removePrefix("xl/worksheets/sheet").removeSuffix(".xml").toIntOrNull() ?: 1
                            val xml = zis.bufferedReader().readText()
                            sheets.add(num to extractXmlText(xml, "v"))
                        }
                    }
                    entry = zis.nextEntry
                }
            }
        }
        val combined = buildString {
            if (sharedStrings.isNotEmpty()) {
                append("Values:\n").append(sharedStrings.take(300).joinToString(", "))
            } else {
                sheets.sortedBy { it.first }.forEach { (n, txt) ->
                    append("Sheet $n:\n$txt\n\n")
                }
            }
        }
        return splitIntoVirtualPages(combined)
    }

    private fun parsePlainText(context: Context, uri: Uri): List<DocumentPage> {
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
            it.readText().take(80_000)
        } ?: ""
        return splitIntoVirtualPages(text)
    }

    private fun extractXmlText(xml: String, targetTag: String): String {
        val sb = StringBuilder()
        try {
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var eventType = parser.eventType
            var insideTarget = false
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        if (parser.name == targetTag || parser.name.endsWith(":$targetTag")) {
                            insideTarget = true
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (insideTarget) {
                            sb.append(parser.text).append(" ")
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == targetTag || parser.name.endsWith(":$targetTag")) {
                            insideTarget = false
                            sb.append("\n")
                        }
                    }
                }
                eventType = parser.next()
            }
        } catch (_: Exception) {}
        return sb.toString().trim()
    }

    private fun splitIntoVirtualPages(text: String, charsPerPage: Int = 1800): List<DocumentPage> {
        if (text.isBlank()) return emptyList()
        val pages = mutableListOf<DocumentPage>()
        var idx = 0
        var pageNum = 1
        while (idx < text.length) {
            val end = (idx + charsPerPage).coerceAtMost(text.length)
            pages.add(DocumentPage(pageNum++, text.substring(idx, end).trim()))
            idx = end
        }
        return pages
    }

    fun chunkDocument(doc: ParsedDocument, maxCharsPerChunk: Int = 1200): List<DocumentChunk> {
        val chunks = mutableListOf<DocumentChunk>()
        for (page in doc.pages) {
            if (page.text.isBlank()) continue
            var start = 0
            while (start < page.text.length) {
                val end = (start + maxCharsPerChunk).coerceAtMost(page.text.length)
                chunks.add(DocumentChunk(page.pageNumber, page.text.substring(start, end)))
                if (end == page.text.length) break
                start += (maxCharsPerChunk - 150).coerceAtLeast(200)
            }
        }
        return chunks
    }

    /**
     * Lexical retrieval for "Ask This Document" with page citations.
     */
    fun retrieveRelevantChunks(doc: ParsedDocument, query: String, topK: Int = 3): List<DocumentChunk> {
        val chunks = chunkDocument(doc)
        if (chunks.isEmpty()) return emptyList()
        val terms = query.lowercase()
            .split(Regex("\\W+"))
            .filter { it.length >= 3 }
            .toSet()
        if (terms.isEmpty()) return chunks.take(topK)

        return chunks
            .map { chunk ->
                val lower = chunk.text.lowercase()
                val score = terms.count { lower.contains(it) }
                Pair(chunk, score)
            }
            .sortedByDescending { it.second }
            .take(topK)
            .map { it.first }
    }

    /**
     * Runs 100% offline ML Kit OCR on scanned PDF pages one page at a time,
     * recycling each bitmap immediately for 4 GB RAM safety.
     */
    suspend fun runOfflineOcrOnPdf(
        context: Context,
        doc: ParsedDocument,
        onProgress: (currentPage: Int, totalPages: Int) -> Unit
    ): ParsedDocument = withContext(Dispatchers.IO) {
        val docUri = doc.uri ?: return@withContext doc
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val updatedPages = doc.pages.toMutableList()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = context.contentResolver.openFileDescriptor(docUri, "r")
            if (pfd != null) {
                renderer = PdfRenderer(pfd)
                val total = renderer.pageCount.coerceAtMost(20) // Bounded for low-RAM responsiveness
                for (i in 0 until total) {
                    val existingText = updatedPages.getOrNull(i)?.text?.trim() ?: ""
                    if (existingText.length >= 40) continue
                    withContext(Dispatchers.Main) { onProgress(i + 1, total) }
                    val bmp = renderer.openPage(i).use { page ->
                        val scale = 1.5f
                        val b = Bitmap.createBitmap(
                            (page.width * scale).toInt().coerceAtMost(1400),
                            (page.height * scale).toInt().coerceAtMost(1800),
                            Bitmap.Config.ARGB_8888
                        )
                        b.eraseColor(android.graphics.Color.WHITE)
                        page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        b
                    }
                    try {
                        val image = InputImage.fromBitmap(bmp, 0)
                        val visionText = com.google.android.gms.tasks.Tasks.await(recognizer.process(image))
                        val ocrText = visionText.text.trim()
                        if (i < updatedPages.size) {
                            updatedPages[i] = DocumentPage(i + 1, ocrText)
                        } else {
                            updatedPages.add(DocumentPage(i + 1, ocrText))
                        }
                    } finally {
                        bmp.recycle()
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { recognizer.close() } catch (_: Exception) {}
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }
        val hasText = updatedPages.sumOf { it.text.trim().length } >= 40
        doc.copy(pages = updatedPages, isScannedPdf = !hasText)
    }
}

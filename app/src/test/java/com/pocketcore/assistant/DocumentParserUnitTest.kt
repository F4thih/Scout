package com.pocketcore.assistant

import android.net.Uri
import com.pocketcore.assistant.core.ai.ScoutContext
import com.pocketcore.assistant.core.ai.ScoutContextEngine
import com.pocketcore.assistant.core.ai.ScoutContextType
import com.pocketcore.assistant.core.doc.DocumentPage
import com.pocketcore.assistant.core.doc.DocumentParser
import com.pocketcore.assistant.core.doc.ParsedDocument
import org.junit.Assert.*
import org.junit.Test

class DocumentParserUnitTest {

    @Test
    fun testEmptyDocumentChunking() {
        val emptyDoc = ParsedDocument(
            uri = null,
            title = "empty.txt",
            extension = "txt",
            pages = emptyList()
        )
        val chunks = DocumentParser.chunkDocument(emptyDoc)
        assertTrue(chunks.isEmpty())
    }

    @Test
    fun testChunkingAndLexicalRetrievalWithPageCitations() {
        val doc = ParsedDocument(
            uri = null,
            title = "report.pdf",
            extension = "pdf",
            pages = listOf(
                DocumentPage(1, "Introduction to solar panels and renewable energy."),
                DocumentPage(2, "Quarterly budget report: revenue grew by 25 percent in Q3."),
                DocumentPage(3, "Conclusion and future roadmap for 2027.")
            )
        )
        val chunks = DocumentParser.chunkDocument(doc, maxCharsPerChunk = 800)
        assertEquals(3, chunks.size)

        val retrieved = DocumentParser.retrieveRelevantChunks(doc, "revenue budget Q3", topK = 1)
        assertEquals(1, retrieved.size)
        assertEquals(2, retrieved.first().pageNumber)
    }

    @Test
    fun testContextEngineActions() {
        ScoutContextEngine.updateContext(ScoutContext(ScoutContextType.PDF_OPEN, "notes.pdf"))
        val pdfActions = ScoutContextEngine.getContextualActions()
        assertTrue(pdfActions.any { it.id == "summarize_doc" })

        ScoutContextEngine.clearContext()
        assertTrue(ScoutContextEngine.getContextualActions().isEmpty())
    }
}

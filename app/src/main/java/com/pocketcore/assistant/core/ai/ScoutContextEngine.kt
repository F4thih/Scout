package com.pocketcore.assistant.core.ai

enum class ScoutContextType {
    NONE,
    PDF_OPEN,
    DOCX_OPEN,
    PPTX_OPEN,
    DATA_OPEN,
    NOTE_OPEN,
    IMAGE_OPEN
}

data class ScoutContext(
    val type: ScoutContextType = ScoutContextType.NONE,
    val title: String = "",
    val snippet: String = "",
    val document: com.pocketcore.assistant.core.doc.ParsedDocument? = null
)

data class ContextualAction(
    val id: String,
    val label: String,
    val promptPrefix: String = ""
)

/**
 * Tracks the active in-app context so the Assistant Overlay can surface
 * relevant contextual actions without reading other apps' private data.
 */
object ScoutContextEngine {
    @Volatile
    var currentContext: ScoutContext = ScoutContext()
        private set

    fun updateContext(context: ScoutContext) {
        currentContext = context
    }

    fun clearContext() {
        currentContext = ScoutContext()
    }

    fun getContextualActions(): List<ContextualAction> {
        return when (currentContext.type) {
            ScoutContextType.PDF_OPEN -> listOf(
                ContextualAction("summarize_doc", "Summarize PDF"),
                ContextualAction("ask_doc", "Ask PDF"),
                ContextualAction("key_points", "Extract Key Points")
            )
            ScoutContextType.DOCX_OPEN -> listOf(
                ContextualAction("summarize_doc", "Summarize Document"),
                ContextualAction("key_points", "Extract Important Info")
            )
            ScoutContextType.PPTX_OPEN -> listOf(
                ContextualAction("summarize_doc", "Summarize Slides"),
                ContextualAction("study_notes", "Generate Study Notes")
            )
            ScoutContextType.DATA_OPEN -> listOf(
                ContextualAction("summarize_doc", "Explain Data"),
                ContextualAction("key_points", "Extract Insights")
            )
            ScoutContextType.NOTE_OPEN -> listOf(
                ContextualAction("summarize_note", "Summarize Note"),
                ContextualAction("polish_note", "Polish Note"),
                ContextualAction("todo_note", "Generate To-Do List")
            )
            ScoutContextType.IMAGE_OPEN -> listOf(
                ContextualAction("magic_eraser", "Remove Object"),
                ContextualAction("magic_eraser", "Open Magic Eraser")
            )
            ScoutContextType.NONE -> emptyList()
        }
    }
}

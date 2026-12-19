package com.pocketcore.assistant.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

object MarkdownFormatter {

    /**
     * Normalizes escaped/raw markdown into clean lines while preserving bold markers
     * for AnnotatedString rendering.
     */
    fun normalizeLines(raw: String): List<String> {
        val unescaped = raw
            .replace("\\*\\*", "**")
            .replace("\\*", "*")
            .replace("\\#", "#")

        return unescaped.lines().map { line ->
            val trimmed = line.trimEnd()
            when {
                trimmed.startsWith("### ") -> "**${trimmed.removePrefix("### ").trim()}**"
                trimmed.startsWith("## ") -> "**${trimmed.removePrefix("## ").trim()}**"
                trimmed.startsWith("# ") -> "**${trimmed.removePrefix("# ").trim()}**"
                trimmed.startsWith("* ") -> "• ${trimmed.removePrefix("* ").trim()}"
                trimmed.startsWith("- ") -> "• ${trimmed.removePrefix("- ").trim()}"
                else -> trimmed
            }
        }
    }

    /**
     * Renders **bold** spans cleanly into a Compose AnnotatedString with no visible ** markers.
     */
    fun toAnnotatedString(raw: String): AnnotatedString {
        val lines = normalizeLines(raw)
        return buildAnnotatedString {
            lines.forEachIndexed { index, line ->
                var cursor = 0
                val boldRegex = Regex("\\*\\*(.+?)\\*\\*")
                for (match in boldRegex.findAll(line)) {
                    if (match.range.first > cursor) {
                        append(line.substring(cursor, match.range.first))
                    }
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(match.groupValues[1])
                    }
                    cursor = match.range.last + 1
                }
                if (cursor < line.length) {
                    append(line.substring(cursor))
                }
                if (index < lines.lastIndex) {
                    append("\n")
                }
            }
        }
    }

    /**
     * Strips all markdown markers for plain-text copy/export.
     */
    fun toPlainText(raw: String): String {
        return normalizeLines(raw)
            .joinToString("\n") { it.replace("**", "") }
    }
}

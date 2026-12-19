package com.pocketcore.assistant

import com.pocketcore.assistant.ui.MarkdownFormatter
import org.junit.Assert.*
import org.junit.Test

class MarkdownFormatterUnitTest {

    @Test
    fun testBoldHeadingsBulletsAndEscapedMarkers() {
        val raw = """
            ## Key Takeaways
            * **Important**: Revenue grew by 25%.
            - \*\*Action\*\*: Review Q3 report.
            1. **Next Step**: Schedule meeting.
        """.trimIndent()

        val rendered = MarkdownFormatter.toAnnotatedString(raw).text
        assertFalse(rendered.contains("**"))
        assertFalse(rendered.contains("\\*\\*"))
        assertFalse(rendered.contains("##"))
        assertTrue(rendered.contains("Key Takeaways"))
        assertTrue(rendered.contains("• Important: Revenue grew by 25%."))
        assertTrue(rendered.contains("• Action: Review Q3 report."))
        assertTrue(rendered.contains("1. Next Step: Schedule meeting."))

        val plain = MarkdownFormatter.toPlainText(raw)
        assertFalse(plain.contains("**"))
    }
}

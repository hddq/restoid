package io.github.hddq.restoid.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogDialogTest {

    @Test
    fun parseChangelogItems_stripsBulletsAndBlankLines() {
        val raw = """
            * Select specific calendars and contact accounts during restore

            - Show live condition status for backup schedules
            • Plain bullet item
            Unprefixed note
        """.trimIndent()

        assertEquals(
            listOf(
                "Select specific calendars and contact accounts during restore",
                "Show live condition status for backup schedules",
                "Plain bullet item",
                "Unprefixed note"
            ),
            parseChangelogItems(raw)
        )
    }

    @Test
    fun parseChangelogItems_returnsEmptyForBlankInput() {
        assertEquals(emptyList<String>(), parseChangelogItems("   \n\t\n "))
    }

    @Test
    fun parseFullChangelogSections_groupsHeadingsAndBullets() {
        val raw = """
            ### New Features

            - **Shell** – Run `restic` commands
            - Second feature

            ### Bug Fixes

            * Fixed a crash
        """.trimIndent()

        assertEquals(
            listOf(
                ChangelogSection(
                    heading = "New Features",
                    items = listOf("**Shell** – Run `restic` commands", "Second feature")
                ),
                ChangelogSection(
                    heading = "Bug Fixes",
                    items = listOf("Fixed a crash")
                )
            ),
            parseFullChangelogSections(raw)
        )
    }

    @Test
    fun parseFullChangelogSections_handlesUnheadedBullets() {
        val raw = "- Item one\n- Item two"
        assertEquals(
            listOf(ChangelogSection(heading = null, items = listOf("Item one", "Item two"))),
            parseFullChangelogSections(raw)
        )
    }

    @Test
    fun parseFullChangelogSections_preservesHashPrefixedItemText() {
        val raw = """
            - Existing change
            #123 fixes restore
        """.trimIndent()
        assertEquals(
            listOf(ChangelogSection(heading = null, items = listOf("Existing change", "#123 fixes restore"))),
            parseFullChangelogSections(raw)
        )
    }

    @Test
    fun buildChangelogInlineText_formatsBoldAndCodeSpans() {
        val formatted = buildChangelogInlineText(
            text = "**Shell** – Run `restic` with `--parent`",
            boldColor = Color.Black,
            codeColor = Color.DarkGray,
            codeBackground = Color.LightGray
        )

        assertEquals("Shell – Run restic with --parent", formatted.text)
        assertEquals(3, formatted.spanStyles.size)
        assertEquals(FontWeight.SemiBold, formatted.spanStyles[0].item.fontWeight)
        assertEquals(FontFamily.Monospace, formatted.spanStyles[1].item.fontFamily)
        assertEquals(FontFamily.Monospace, formatted.spanStyles[2].item.fontFamily)
    }

    @Test
    fun buildChangelogInlineText_formatsCodeInsideBold() {
        val formatted = buildChangelogInlineText(
            text = "**Run `restic` now**",
            boldColor = Color.Black,
            codeColor = Color.DarkGray,
            codeBackground = Color.LightGray
        )

        assertEquals("Run restic now", formatted.text)
        assertEquals(2, formatted.spanStyles.size)
        assertEquals(FontWeight.SemiBold, formatted.spanStyles[0].item.fontWeight)
        assertEquals(FontFamily.Monospace, formatted.spanStyles[1].item.fontFamily)
        assertEquals(4, formatted.spanStyles[1].start)
        assertEquals(10, formatted.spanStyles[1].end)
    }
}

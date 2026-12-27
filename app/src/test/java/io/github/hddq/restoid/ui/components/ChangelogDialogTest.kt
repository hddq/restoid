package io.github.hddq.restoid.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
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
                    blocks = listOf(
                        ChangelogBlock.BulletList(
                            listOf("**Shell** – Run `restic` commands", "Second feature")
                        )
                    )
                ),
                ChangelogSection(
                    heading = "Bug Fixes",
                    blocks = listOf(
                        ChangelogBlock.BulletList(listOf("Fixed a crash"))
                    )
                )
            ),
            parseFullChangelogSections(raw)
        )
    }

    @Test
    fun parseFullChangelogSections_handlesUnheadedBullets() {
        val raw = "- Item one\n- Item two"
        assertEquals(
            listOf(
                ChangelogSection(
                    heading = null,
                    blocks = listOf(ChangelogBlock.BulletList(listOf("Item one", "Item two")))
                )
            ),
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
            listOf(
                ChangelogSection(
                    heading = null,
                    blocks = listOf(
                        ChangelogBlock.BulletList(listOf("Existing change", "#123 fixes restore"))
                    )
                )
            ),
            parseFullChangelogSections(raw)
        )
    }

    @Test
    fun parseFullChangelogSections_parsesTablesWithAlignmentsAndMixedBullets() {
        val raw = """
            ### Releases

            - Summary before table

            | Variant | ABI | Size |
            | :--- | :---: | ---: |
            | `standalone` | `arm64-v8a` | 12 MB |
            | [standard](https://example.com/std) | `x86_64\|arm` | 10 MB |

            - Summary after table
        """.trimIndent()

        assertEquals(
            listOf(
                ChangelogSection(
                    heading = "Releases",
                    blocks = listOf(
                        ChangelogBlock.BulletList(listOf("Summary before table")),
                        ChangelogBlock.Table(
                            headers = listOf("Variant", "ABI", "Size"),
                            alignments = listOf(
                                ChangelogTableAlignment.Start,
                                ChangelogTableAlignment.Center,
                                ChangelogTableAlignment.End
                            ),
                            rows = listOf(
                                listOf("`standalone`", "`arm64-v8a`", "12 MB"),
                                listOf("[standard](https://example.com/std)", "`x86_64|arm`", "10 MB")
                            )
                        ),
                        ChangelogBlock.BulletList(listOf("Summary after table"))
                    )
                )
            ),
            parseFullChangelogSections(raw)
        )
    }

    @Test
    fun parseFullChangelogSections_normalizesShortAndLongTableRows() {
        val raw = """
            Col A | Col B
            --- | ---
            | Only A |
            A | B | Extra
        """.trimIndent()

        assertEquals(
            listOf(
                ChangelogSection(
                    heading = null,
                    blocks = listOf(
                        ChangelogBlock.Table(
                            headers = listOf("Col A", "Col B"),
                            alignments = listOf(
                                ChangelogTableAlignment.Start,
                                ChangelogTableAlignment.Start
                            ),
                            rows = listOf(
                                listOf("Only A", ""),
                                listOf("A", "B")
                            )
                        )
                    )
                )
            ),
            parseFullChangelogSections(raw)
        )
    }

    @Test
    fun parseFullChangelogSections_ignoresInvalidTableSeparator() {
        val raw = """
            | Not | A Table |
            | foo | bar |
        """.trimIndent()

        assertEquals(
            listOf(
                ChangelogSection(
                    heading = null,
                    blocks = listOf(
                        ChangelogBlock.BulletList(listOf("| Not | A Table |", "| foo | bar |"))
                    )
                )
            ),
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

    @Test
    fun buildChangelogInlineText_parsesMarkdownLinksWithNestedFormattingAndParens() {
        val formatted = buildChangelogInlineText(
            text = "See [**Docs**](https://example.com/wiki/Foo_(bar)) and [`restic`](https://restic.net)",
            boldColor = Color.Black,
            codeColor = Color.DarkGray,
            codeBackground = Color.LightGray,
            linkColor = Color.Blue
        )

        assertEquals("See Docs and restic", formatted.text)
        val links = formatted.getLinkAnnotations(0, formatted.length)
        assertEquals(2, links.size)
        assertEquals("https://example.com/wiki/Foo_(bar)", (links[0].item as LinkAnnotation.Url).url)
        assertEquals("Docs", formatted.text.substring(links[0].start, links[0].end))
        assertEquals("https://restic.net", (links[1].item as LinkAnnotation.Url).url)
        assertEquals("restic", formatted.text.substring(links[1].start, links[1].end))
        assertEquals(Color.Unspecified, formatted.spanStyles[0].item.color)
        assertEquals(Color.Unspecified, formatted.spanStyles[1].item.color)
    }

    @Test
    fun buildChangelogInlineText_parsesBareAndAngleBracketUrlsAndTrimsPunctuation() {
        val formatted = buildChangelogInlineText(
            text = "Visit (https://example.com/release.) or <https://example.org/docs>!",
            boldColor = Color.Black,
            codeColor = Color.DarkGray,
            codeBackground = Color.LightGray,
            linkColor = Color.Blue
        )

        assertEquals("Visit (https://example.com/release.) or https://example.org/docs!", formatted.text)
        val links = formatted.getLinkAnnotations(0, formatted.length)
        assertEquals(2, links.size)
        assertEquals("https://example.com/release", (links[0].item as LinkAnnotation.Url).url)
        assertEquals("https://example.org/docs", (links[1].item as LinkAnnotation.Url).url)
    }

    @Test
    fun buildChangelogInlineText_excludesOptionalLinkTitlesFromDestination() {
        val formatted = buildChangelogInlineText(
            text = """See [Docs](https://example.com/docs "Documentation") and [Notes](<https://example.org/notes> 'Release Notes')""",
            boldColor = Color.Black,
            codeColor = Color.DarkGray,
            codeBackground = Color.LightGray,
            linkColor = Color.Blue
        )

        assertEquals("See Docs and Notes", formatted.text)
        val links = formatted.getLinkAnnotations(0, formatted.length)
        assertEquals(2, links.size)
        assertEquals("https://example.com/docs", (links[0].item as LinkAnnotation.Url).url)
        assertEquals("https://example.org/notes", (links[1].item as LinkAnnotation.Url).url)
    }

    @Test
    fun buildChangelogInlineText_handlesLongUnmatchedBracketInput() {
        val raw = "[".repeat(4096) + " end"
        val formatted = buildChangelogInlineText(
            text = raw,
            boldColor = Color.Black,
            codeColor = Color.DarkGray,
            codeBackground = Color.LightGray,
            linkColor = Color.Blue
        )

        assertEquals(raw, formatted.text)
        assertEquals(0, formatted.getLinkAnnotations(0, formatted.length).size)
    }

    @Test
    fun buildChangelogInlineText_ignoresUnsupportedLinkSchemes() {
        val formatted = buildChangelogInlineText(
            text = "Keep [note](javascript:alert(1)) as plain text",
            boldColor = Color.Black,
            codeColor = Color.DarkGray,
            codeBackground = Color.LightGray,
            linkColor = Color.Blue
        )

        assertEquals("Keep [note](javascript:alert(1)) as plain text", formatted.text)
        assertEquals(0, formatted.getLinkAnnotations(0, formatted.length).size)
    }
}

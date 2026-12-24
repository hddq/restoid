@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R

internal data class ChangelogSection(
    val heading: String?,
    val items: List<String>
)

internal fun parseChangelogItems(rawChangelog: String): List<String> =
    rawChangelog
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { line -> stripBulletPrefix(line) }
        .filter { it.isNotEmpty() }
        .toList()

private val MARKDOWN_HEADING_REGEX = Regex("""^#{1,6}\s+(.+)$""")

internal fun parseFullChangelogSections(rawFullChangelog: String): List<ChangelogSection> {
    if (rawFullChangelog.isBlank()) return emptyList()
    val sections = mutableListOf<ChangelogSection>()
    var currentHeading: String? = null
    val currentItems = mutableListOf<String>()

    fun flush() {
        if (currentItems.isNotEmpty()) {
            sections.add(ChangelogSection(heading = currentHeading, items = currentItems.toList()))
            currentItems.clear()
        }
    }

    rawFullChangelog
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .lineSequence()
        .forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed == "---") return@forEach
            val headingMatch = MARKDOWN_HEADING_REGEX.matchEntire(trimmed)
            if (headingMatch != null) {
                val heading = headingMatch.groupValues[1].trim()
                if (heading.isNotEmpty()) {
                    flush()
                    currentHeading = heading
                    return@forEach
                }
            }
            val item = stripBulletPrefix(trimmed)
            if (item.isNotEmpty()) {
                currentItems.add(item)
            }
        }
    flush()
    return sections
}

private fun stripBulletPrefix(line: String): String =
    line.removePrefix("* ")
        .removePrefix("- ")
        .removePrefix("• ")
        .trim()

internal fun buildChangelogInlineText(
    text: String,
    boldColor: Color,
    codeColor: Color,
    codeBackground: Color
): AnnotatedString = buildAnnotatedString {
    val boldStyle = SpanStyle(fontWeight = FontWeight.SemiBold, color = boldColor)
    val codeStyle = SpanStyle(
        fontFamily = FontFamily.Monospace,
        color = codeColor,
        background = codeBackground
    )

    fun AnnotatedString.Builder.appendWithInlineCode(segment: String) {
        var i = 0
        while (i < segment.length) {
            if (segment[i] == '`') {
                val end = segment.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(codeStyle) {
                        append(segment.substring(i + 1, end))
                    }
                    i = end + 1
                    continue
                }
            }
            append(segment[i])
            i++
        }
    }

    var index = 0
    while (index < text.length) {
        if (text.startsWith("**", index)) {
            val end = text.indexOf("**", index + 2)
            if (end > index + 2) {
                withStyle(boldStyle) {
                    appendWithInlineCode(text.substring(index + 2, end))
                }
                index = end + 2
                continue
            }
        } else if (text[index] == '`') {
            val end = text.indexOf('`', index + 1)
            if (end > index + 1) {
                withStyle(codeStyle) {
                    append(text.substring(index + 1, end))
                }
                index = end + 1
                continue
            }
        }
        append(text[index])
        index++
    }
}

@Composable
fun ChangelogContent(
    highlights: List<String>,
    fullChangelog: String,
    modifier: Modifier = Modifier
) {
    val fullSections = remember(fullChangelog) { parseFullChangelogSections(fullChangelog) }
    val hasHighlights = highlights.isNotEmpty()
    val hasFull = fullSections.isNotEmpty()
    if (!hasHighlights && !hasFull) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (hasHighlights) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (hasFull) {
                    ExpressiveSectionHeader(title = stringResource(R.string.changelog_section_highlights))
                }
                ChangelogBulletList(items = highlights, formatMarkdown = false)
            }
        }

        if (hasFull) {
            fullSections.forEach { section ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    val title = section.heading ?: if (hasHighlights) {
                        stringResource(R.string.changelog_section_full)
                    } else {
                        null
                    }
                    if (!title.isNullOrBlank()) {
                        ExpressiveSectionHeader(title = title)
                    }
                    ChangelogBulletList(items = section.items, formatMarkdown = true)
                }
            }
        }
    }
}

@Composable
private fun ChangelogBulletList(
    items: List<String>,
    formatMarkdown: Boolean
) {
    val boldColor = MaterialTheme.colorScheme.onSurface
    val codeColor = MaterialTheme.colorScheme.onSurface
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = "•",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (formatMarkdown) {
                    val formatted = remember(item, boldColor, codeColor, codeBackground) {
                        buildChangelogInlineText(
                            text = item,
                            boldColor = boldColor,
                            codeColor = codeColor,
                            codeBackground = codeBackground
                        )
                    }
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = item,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun ChangelogDialog(
    versionName: String,
    items: List<String>,
    fullChangelogUrl: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    fullChangelog: String = ""
) {
    val uriHandler = LocalUriHandler.current
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.NewReleases,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.changelog_dialog_title, versionName),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp)
            ) {
                ChangelogContent(
                    highlights = items,
                    fullChangelog = fullChangelog
                )
                if (fullChangelogUrl.isBlank()) {
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                }
            }

            if (fullChangelogUrl.isNotBlank()) {
                val ctaHeight = ButtonDefaults.MediumContainerHeight
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { translationY = -sheetState.offsetOrZero() }
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.union(WindowInsets(bottom = 12.dp))
                        )
                        .padding(top = 8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            runCatching { uriHandler.openUri(fullChangelogUrl) }
                                .onSuccess { onDismiss() }
                        },
                        shapes = ButtonDefaults.shapesFor(ctaHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ctaHeight)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                if (fullChangelog.isNotBlank()) {
                                    R.string.action_view_on_github
                                } else {
                                    R.string.action_full_changelog
                                }
                            ),
                            style = ButtonDefaults.textStyleFor(ctaHeight)
                        )
                    }
                }
            }
        }
    }
}

private fun SheetState.offsetOrZero(): Float =
    runCatching { requireOffset() }.getOrDefault(0f).coerceAtLeast(0f)

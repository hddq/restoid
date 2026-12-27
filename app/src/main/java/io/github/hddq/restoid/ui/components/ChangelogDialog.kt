@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R
import kotlin.math.roundToInt

internal enum class ChangelogTableAlignment {
    Start, Center, End
}

internal sealed interface ChangelogBlock {
    data class BulletList(val items: List<String>) : ChangelogBlock
    data class Table(
        val headers: List<String>,
        val alignments: List<ChangelogTableAlignment>,
        val rows: List<List<String>>
    ) : ChangelogBlock
}

internal data class ChangelogSection(
    val heading: String?,
    val blocks: List<ChangelogBlock>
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
private val TABLE_SEPARATOR_CELL_REGEX = Regex("""^:?-{1,}:?$""")
private val BARE_URL_REGEX = Regex("""https?://[^\s<>]+""", RegexOption.IGNORE_CASE)

internal fun parseFullChangelogSections(rawFullChangelog: String): List<ChangelogSection> {
    if (rawFullChangelog.isBlank()) return emptyList()
    val sections = mutableListOf<ChangelogSection>()
    var currentHeading: String? = null
    val currentBlocks = mutableListOf<ChangelogBlock>()
    val currentBullets = mutableListOf<String>()

    fun flushBullets() {
        if (currentBullets.isNotEmpty()) {
            currentBlocks.add(ChangelogBlock.BulletList(currentBullets.toList()))
            currentBullets.clear()
        }
    }

    fun flushSection() {
        flushBullets()
        if (currentBlocks.isNotEmpty()) {
            sections.add(ChangelogSection(heading = currentHeading, blocks = currentBlocks.toList()))
            currentBlocks.clear()
        }
    }

    val lines = rawFullChangelog
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .lines()

    var i = 0
    while (i < lines.size) {
        val trimmed = lines[i].trim()
        if (trimmed.isEmpty() || trimmed == "---") {
            i++
            continue
        }

        val headingMatch = MARKDOWN_HEADING_REGEX.matchEntire(trimmed)
        if (headingMatch != null) {
            val heading = headingMatch.groupValues[1].trim()
            if (heading.isNotEmpty()) {
                flushSection()
                currentHeading = heading
                i++
                continue
            }
        }

        if (i + 1 < lines.size) {
            val parsedHeader = tryParseTableHeader(trimmed, lines[i + 1].trim())
            if (parsedHeader != null) {
                val (headers, alignments) = parsedHeader
                flushBullets()
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size) {
                    val rowLine = lines[i].trim()
                    if (rowLine.isEmpty() ||
                        rowLine == "---" ||
                        MARKDOWN_HEADING_REGEX.matches(rowLine) ||
                        !isTableBodyRow(rowLine)
                    ) {
                        break
                    }
                    val rawCells = splitTableRow(rowLine) ?: break
                    rows.add(List(headers.size) { col -> rawCells.getOrElse(col) { "" } })
                    i++
                }
                currentBlocks.add(
                    ChangelogBlock.Table(
                        headers = headers,
                        alignments = alignments,
                        rows = rows
                    )
                )
                continue
            }
        }

        val item = stripBulletPrefix(trimmed)
        if (item.isNotEmpty()) {
            currentBullets.add(item)
        }
        i++
    }
    flushSection()
    return sections
}

private fun tryParseTableHeader(
    headerLine: String,
    separatorLine: String
): Pair<List<String>, List<ChangelogTableAlignment>>? {
    val headerCells = splitTableRow(headerLine) ?: return null
    val separatorCells = splitTableRow(separatorLine) ?: return null
    if (headerCells.isEmpty() || headerCells.size != separatorCells.size) return null
    if (separatorCells.any { !TABLE_SEPARATOR_CELL_REGEX.matches(it) }) return null

    val alignments = separatorCells.map { cell ->
        when {
            cell.startsWith(':') && cell.endsWith(':') -> ChangelogTableAlignment.Center
            cell.endsWith(':') -> ChangelogTableAlignment.End
            else -> ChangelogTableAlignment.Start
        }
    }
    return headerCells to alignments
}

private fun isTableBodyRow(line: String): Boolean {
    if (!line.startsWith('|') &&
        (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• "))
    ) {
        return false
    }
    return splitTableRow(line) != null
}

private fun splitTableRow(line: String): List<String>? {
    var hasUnescapedPipe = false
    var inCode = false
    var i = 0
    while (i < line.length) {
        val ch = line[i]
        if (ch == '\\' && !inCode && i + 1 < line.length) {
            i += 2
            continue
        }
        if (ch == '`') {
            inCode = !inCode
        } else if (ch == '|' && !inCode) {
            hasUnescapedPipe = true
            break
        }
        i++
    }
    if (!hasUnescapedPipe) return null

    val start = if (line.startsWith('|')) 1 else 0
    val end = if (line.length > start && line.endsWith('|') && !isEscaped(line, line.lastIndex)) {
        line.lastIndex
    } else {
        line.length
    }

    val cells = mutableListOf<String>()
    val current = StringBuilder()
    inCode = false
    i = start
    while (i < end) {
        val ch = line[i]
        if (ch == '\\' && i + 1 < end && line[i + 1] == '|') {
            current.append('|')
            i += 2
            continue
        }
        if (ch == '`') {
            inCode = !inCode
            current.append(ch)
        } else if (ch == '|' && !inCode) {
            cells.add(current.toString().trim())
            current.clear()
        } else {
            current.append(ch)
        }
        i++
    }
    cells.add(current.toString().trim())
    return cells
}

private fun isEscaped(text: String, index: Int): Boolean {
    var backslashes = 0
    var i = index - 1
    while (i >= 0 && text[i] == '\\') {
        backslashes++
        i--
    }
    return backslashes % 2 == 1
}

private fun stripBulletPrefix(line: String): String =
    line.removePrefix("* ")
        .removePrefix("- ")
        .removePrefix("• ")
        .trim()

private fun isSupportedLinkUrl(url: String): Boolean {
    val lower = url.lowercase()
    return lower.startsWith("https://") ||
        lower.startsWith("http://") ||
        lower.startsWith("mailto:")
}

private const val MAX_MARKDOWN_LINK_LABEL_LENGTH = 256

private fun isMarkdownLinkTitle(text: String): Boolean =
    text.length >= 2 && (
        (text.startsWith('"') && text.endsWith('"')) ||
            (text.startsWith('\'') && text.endsWith('\'')) ||
            (text.startsWith('(') && text.endsWith(')'))
        )

private fun findMarkdownLink(text: String, startIndex: Int): Triple<String, String, Int>? {
    if (startIndex >= text.length || text[startIndex] != '[') return null
    var i = startIndex + 1
    var bracketDepth = 1
    var inCode = false
    val labelEndLimit = minOf(text.length, startIndex + 1 + MAX_MARKDOWN_LINK_LABEL_LENGTH)
    while (i < labelEndLimit && bracketDepth > 0) {
        val ch = text[i]
        if (ch == '`') {
            inCode = !inCode
        } else if (!inCode) {
            if (ch == '[') bracketDepth++
            else if (ch == ']') bracketDepth--
        }
        if (bracketDepth > 0) i++
    }
    if (bracketDepth != 0 || i + 1 >= text.length || text[i + 1] != '(') return null

    val label = text.substring(startIndex + 1, i)
    if (label.isEmpty()) return null

    var urlEnd = i + 2
    var parenDepth = 1
    while (urlEnd < text.length && parenDepth > 0) {
        when (text[urlEnd]) {
            '(' -> parenDepth++
            ')' -> parenDepth--
        }
        if (parenDepth > 0) urlEnd++
    }
    if (parenDepth != 0) return null

    val rawTarget = text.substring(i + 2, urlEnd).trim()
    val (url, trailing) = if (rawTarget.startsWith('<')) {
        val closeAngle = rawTarget.indexOf('>')
        if (closeAngle <= 1) return null
        rawTarget.substring(1, closeAngle) to rawTarget.substring(closeAngle + 1).trim()
    } else {
        val firstSpace = rawTarget.indexOfFirst { it.isWhitespace() }
        if (firstSpace < 0) {
            rawTarget to ""
        } else {
            rawTarget.substring(0, firstSpace) to rawTarget.substring(firstSpace + 1).trim()
        }
    }
    if (url.any { it.isWhitespace() } || !isSupportedLinkUrl(url)) return null
    if (trailing.isNotEmpty() && !isMarkdownLinkTitle(trailing)) return null

    return Triple(label, url, urlEnd + 1)
}

private fun trimTrailingUrlPunctuation(rawUrl: String): String {
    var end = rawUrl.length
    while (end > 0) {
        val last = rawUrl[end - 1]
        when {
            last in ".,;:!?" -> end--
            last == ')' -> {
                val slice = rawUrl.substring(0, end)
                if (slice.count { it == ')' } > slice.count { it == '(' }) end-- else break
            }
            last == ']' -> {
                val slice = rawUrl.substring(0, end)
                if (slice.count { it == ']' } > slice.count { it == '[' }) end-- else break
            }
            else -> break
        }
    }
    return rawUrl.substring(0, end)
}

internal fun buildChangelogInlineText(
    text: String,
    boldColor: Color,
    codeColor: Color,
    codeBackground: Color,
    linkColor: Color = boldColor,
    onLinkClick: ((String) -> Unit)? = null
): AnnotatedString = buildAnnotatedString {
    val boldStyle = SpanStyle(fontWeight = FontWeight.SemiBold, color = boldColor)
    val codeStyle = SpanStyle(
        fontFamily = FontFamily.Monospace,
        color = codeColor,
        background = codeBackground
    )
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline
        )
    )
    val linkListener = onLinkClick?.let { handler ->
        LinkInteractionListener { link ->
            if (link is LinkAnnotation.Url) {
                handler(link.url)
            }
        }
    }

    fun AnnotatedString.Builder.appendFormatted(
        segment: String,
        allowLinks: Boolean,
        allowBold: Boolean
    ) {
        var index = 0
        while (index < segment.length) {
            if (allowLinks && segment[index] == '[') {
                val linkMatch = findMarkdownLink(segment, index)
                if (linkMatch != null) {
                    val (label, url, nextIndex) = linkMatch
                    withLink(
                        LinkAnnotation.Url(
                            url = url,
                            styles = linkStyles,
                            linkInteractionListener = linkListener
                        )
                    ) {
                        appendFormatted(label, allowLinks = false, allowBold = allowBold)
                    }
                    index = nextIndex
                    continue
                }
            }
            if (allowLinks && segment[index] == '<') {
                val end = segment.indexOf('>', index + 1)
                if (end > index + 1) {
                    val candidate = segment.substring(index + 1, end).trim()
                    if (isSupportedLinkUrl(candidate) && !candidate.any { it.isWhitespace() }) {
                        withLink(
                            LinkAnnotation.Url(
                                url = candidate,
                                styles = linkStyles,
                                linkInteractionListener = linkListener
                            )
                        ) {
                            append(candidate)
                        }
                        index = end + 1
                        continue
                    }
                }
            }
            if (allowLinks &&
                (segment.startsWith("https://", index, ignoreCase = true) ||
                    segment.startsWith("http://", index, ignoreCase = true))
            ) {
                val match = BARE_URL_REGEX.matchAt(segment, index)
                if (match != null) {
                    val url = trimTrailingUrlPunctuation(match.value)
                    if (isSupportedLinkUrl(url)) {
                        withLink(
                            LinkAnnotation.Url(
                                url = url,
                                styles = linkStyles,
                                linkInteractionListener = linkListener
                            )
                        ) {
                            append(url)
                        }
                        index += url.length
                        continue
                    }
                }
            }
            if (allowBold && segment.startsWith("**", index)) {
                val end = segment.indexOf("**", index + 2)
                if (end > index + 2) {
                    val effectiveBoldStyle = if (allowLinks) {
                        boldStyle
                    } else {
                        boldStyle.copy(color = Color.Unspecified)
                    }
                    withStyle(effectiveBoldStyle) {
                        appendFormatted(
                            segment.substring(index + 2, end),
                            allowLinks = allowLinks,
                            allowBold = false
                        )
                    }
                    index = end + 2
                    continue
                }
            }
            if (segment[index] == '`') {
                val end = segment.indexOf('`', index + 1)
                if (end > index + 1) {
                    val effectiveCodeStyle = if (allowLinks) {
                        codeStyle
                    } else {
                        codeStyle.copy(color = Color.Unspecified)
                    }
                    withStyle(effectiveCodeStyle) {
                        append(segment.substring(index + 1, end))
                    }
                    index = end + 1
                    continue
                }
            }
            append(segment[index])
            index++
        }
    }

    appendFormatted(text, allowLinks = true, allowBold = true)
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
                ChangelogBulletList(items = highlights)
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
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        section.blocks.forEach { block ->
                            when (block) {
                                is ChangelogBlock.BulletList -> ChangelogBulletList(items = block.items)
                                is ChangelogBlock.Table -> ChangelogTable(table = block)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberChangelogFormattedText(
    text: String,
    boldColor: Color = MaterialTheme.colorScheme.onSurface,
    codeColor: Color = MaterialTheme.colorScheme.onSurface,
    codeBackground: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    linkColor: Color = MaterialTheme.colorScheme.primary
): AnnotatedString {
    val uriHandler = LocalUriHandler.current
    return remember(text, boldColor, codeColor, codeBackground, linkColor, uriHandler) {
        buildChangelogInlineText(
            text = text,
            boldColor = boldColor,
            codeColor = codeColor,
            codeBackground = codeBackground,
            linkColor = linkColor,
            onLinkClick = { url ->
                try {
                    uriHandler.openUri(url)
                } catch (_: Exception) {
                }
            }
        )
    }
}

@Composable
private fun ChangelogBulletList(items: List<String>) {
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
                Text(
                    text = rememberChangelogFormattedText(item),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ChangelogTable(
    table: ChangelogBlock.Table,
    modifier: Modifier = Modifier
) {
    val columnCount = table.headers.size
    if (columnCount == 0) return

    val headerContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val dividerColor = MaterialTheme.colorScheme.outlineVariant
    val density = LocalDensity.current
    val minColWidthPx = with(density) { 72.dp.roundToPx() }
    val maxColWidthPx = with(density) { 240.dp.roundToPx() }
    val borderWidthPx = with(density) { 1.dp.roundToPx() }
    val dividerThicknessPx = with(density) { 1.dp.toPx() }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableWidthPx = (constraints.maxWidth - borderWidthPx * 2).coerceAtLeast(0)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, dividerColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                val allRows = remember(table) {
                    buildList(table.rows.size + 1) {
                        add(table.headers)
                        addAll(table.rows)
                    }
                }
                val rowHeightsState = remember(allRows.size) { IntArray(allRows.size) }

                Layout(
                    modifier = Modifier.drawBehind {
                        if (rowHeightsState.isNotEmpty() && rowHeightsState[0] > 0) {
                            drawRect(
                                color = headerContainerColor,
                                size = Size(size.width, rowHeightsState[0].toFloat())
                            )
                        }
                        var y = 0f
                        for (r in 0 until rowHeightsState.lastIndex) {
                            y += rowHeightsState[r]
                            drawLine(
                                color = dividerColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = dividerThicknessPx
                            )
                        }
                    },
                    content = {
                        allRows.forEachIndexed { rowIndex, row ->
                            val isHeader = rowIndex == 0
                            row.forEachIndexed { colIndex, cell ->
                                val alignment = table.alignments.getOrElse(colIndex) {
                                    ChangelogTableAlignment.Start
                                }
                                val boxAlignment = when (alignment) {
                                    ChangelogTableAlignment.Start -> Alignment.TopStart
                                    ChangelogTableAlignment.Center -> Alignment.TopCenter
                                    ChangelogTableAlignment.End -> Alignment.TopEnd
                                }
                                val textAlign = when (alignment) {
                                    ChangelogTableAlignment.Start -> TextAlign.Start
                                    ChangelogTableAlignment.Center -> TextAlign.Center
                                    ChangelogTableAlignment.End -> TextAlign.End
                                }
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    contentAlignment = boxAlignment
                                ) {
                                    Text(
                                        text = rememberChangelogFormattedText(cell),
                                        style = if (isHeader) {
                                            MaterialTheme.typography.labelLarge
                                        } else {
                                            MaterialTheme.typography.bodySmall
                                        },
                                        fontWeight = if (isHeader) FontWeight.SemiBold else null,
                                        color = if (isHeader) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        textAlign = textAlign
                                    )
                                }
                            }
                        }
                    }
                ) { measurables, _ ->
                    val rowCount = allRows.size
                    val colWidths = IntArray(columnCount) { col ->
                        var intrinsic = minColWidthPx
                        for (row in 0 until rowCount) {
                            val w = measurables[row * columnCount + col]
                                .maxIntrinsicWidth(Constraints.Infinity)
                            if (w > intrinsic) intrinsic = w
                        }
                        intrinsic.coerceIn(minColWidthPx, maxColWidthPx)
                    }

                    val naturalTotalWidth = colWidths.sum()
                    if (naturalTotalWidth < availableWidthPx && naturalTotalWidth > 0) {
                        val extra = availableWidthPx - naturalTotalWidth
                        var distributed = 0
                        for (col in 0 until columnCount) {
                            val share = if (col == columnCount - 1) {
                                extra - distributed
                            } else {
                                (extra.toFloat() * colWidths[col] / naturalTotalWidth).roundToInt()
                            }
                            colWidths[col] += share
                            distributed += share
                        }
                    }

                    val placeables = Array(rowCount) { row ->
                        Array(columnCount) { col ->
                            measurables[row * columnCount + col].measure(
                                Constraints.fixedWidth(colWidths[col])
                            )
                        }
                    }

                    var totalHeight = 0
                    for (row in 0 until rowCount) {
                        var maxRowHeight = 0
                        for (col in 0 until columnCount) {
                            val h = placeables[row][col].height
                            if (h > maxRowHeight) maxRowHeight = h
                        }
                        rowHeightsState[row] = maxRowHeight
                        totalHeight += maxRowHeight
                    }

                    val totalWidth = colWidths.sum()
                    layout(totalWidth, totalHeight) {
                        var y = 0
                        for (row in 0 until rowCount) {
                            var x = 0
                            for (col in 0 until columnCount) {
                                placeables[row][col].placeRelative(x, y)
                                x += colWidths[col]
                            }
                            y += rowHeightsState[row]
                        }
                    }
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
                PinnedSheetActionBar(sheetState = sheetState) {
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

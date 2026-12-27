package io.github.hddq.restoid.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.hddq.restoid.R

/**
 * Default Material 3 Expressive colors for [androidx.compose.material3.SegmentedListItem]
 * placed on Restoid's `surface` background.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun expressiveListItemColors(
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    leadingContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailingContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    supportingContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledContainerColor: Color = containerColor,
    selectedContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    selectedContentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer
): ListItemColors = ListItemDefaults.segmentedColors(
    containerColor = containerColor,
    contentColor = contentColor,
    leadingContentColor = leadingContentColor,
    trailingContentColor = trailingContentColor,
    supportingContentColor = supportingContentColor,
    disabledContainerColor = disabledContainerColor,
    selectedContainerColor = selectedContainerColor,
    selectedContentColor = selectedContentColor,
    selectedLeadingContentColor = selectedContentColor,
    selectedTrailingContentColor = selectedContentColor,
    selectedSupportingContentColor = selectedContentColor,
    selectedOverlineContentColor = selectedContentColor
)

/**
 * A vertical column of Material 3 Expressive [androidx.compose.material3.SegmentedListItem]s
 * separated by [ListItemDefaults.SegmentedGap].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveCardGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        content = content
    )
}

/**
 * Section header styled according to Material 3 Expressive guidelines.
 */
@Composable
fun ExpressiveSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(bottom = 8.dp)
    )
}

/**
 * Small rounded text label for metadata such as hostnames, backend types, or backup contents.
 */
@Composable
fun ExpressiveLabel(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        contentColor = contentColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Centered empty or status state with a prominent icon, title, optional subtitle, and optional action.
 */
@Composable
fun ExpressiveEmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(48.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = titleColor,
            textAlign = TextAlign.Center
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        if (action != null) {
            Spacer(Modifier.height(4.dp))
            action()
        }
    }
}

/**
 * Quiet informational footer displayed below a list or card group, styled after
 * Android Settings Material 3 footers (outlined info icon above muted body text).
 */
@Composable
fun ExpressiveInfoFooter(
    text: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Tonal callout card with a leading icon, a headline, and optional supporting content.
 */
@Composable
fun ExpressiveCallout(
    icon: ImageVector,
    headline: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = contentColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = if (supportingContent != null) Alignment.Top else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(if (supportingContent != null) 24.dp else 20.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = headline,
                    style = if (supportingContent != null) {
                        MaterialTheme.typography.titleSmallEmphasized
                    } else {
                        MaterialTheme.typography.bodySmall
                    },
                    color = contentColor
                )
                if (supportingContent != null) {
                    CompositionLocalProvider(
                        LocalContentColor provides contentColor.copy(alpha = 0.9f),
                        LocalTextStyle provides MaterialTheme.typography.bodySmall
                    ) {
                        supportingContent()
                    }
                }
            }
        }
    }
}

/**
 * Formats a swipe hint string whose `%1$s` is the start-to-end swipe direction and `%2$s` is
 * the end-to-start swipe direction, adapting to the current [LocalLayoutDirection].
 */
@Composable
fun swipeActionHint(@StringRes hintRes: Int): String {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val startToEndDirection = stringResource(if (isRtl) R.string.direction_left else R.string.direction_right)
    val endToStartDirection = stringResource(if (isRtl) R.string.direction_right else R.string.direction_left)
    return stringResource(hintRes, startToEndDirection, endToStartDirection)
}

@OptIn(ExperimentalMaterial3Api::class)
fun SheetState.sheetOffsetOrZero(): Float =
    runCatching { requireOffset() }.getOrDefault(0f).coerceAtLeast(0f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinnedSheetActionBar(
    sheetState: SheetState,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    windowInsets: WindowInsets = WindowInsets.navigationBars.union(WindowInsets(bottom = 12.dp)),
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = -sheetState.sheetOffsetOrZero() }
            .background(containerColor)
            .windowInsetsPadding(windowInsets)
            .padding(top = 8.dp),
        content = content
    )
}

fun Context.openUrlOrCopy(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("URL", url))
        Toast.makeText(this, getString(R.string.no_browser_available), Toast.LENGTH_SHORT).show()
    }
}

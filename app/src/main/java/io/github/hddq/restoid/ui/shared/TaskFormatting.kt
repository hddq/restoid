@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.shared

import android.text.format.DateUtils
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.hddq.restoid.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val LastRunDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

internal fun formatExactLastRunTimestamp(
    timestampMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault()
): String = Instant.ofEpochMilli(timestampMillis).atZone(zoneId).format(LastRunDateFormatter)

@Composable
fun formatLastRunTimestamp(timestampMillis: Long?): String {
    if (timestampMillis == null) return stringResource(R.string.schedule_never_run)
    val relativeTime = DateUtils.getRelativeTimeSpanString(
        timestampMillis,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS
    ).toString()
    val exactTime = formatExactLastRunTimestamp(timestampMillis)
    return stringResource(R.string.schedule_last_run, relativeTime, exactTime)
}

@Composable
fun formatIntervalHours(intervalHours: Int): String = when (intervalHours) {
    168 -> stringResource(R.string.preset_1_week)
    720 -> stringResource(R.string.preset_1_month)
    else -> stringResource(R.string.preset_hours, intervalHours)
}

@Composable
fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String = stringResource(R.string.action_cancel),
    isDestructive: Boolean = false
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (isDestructive) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.textButtonColors()
                },
                shapes = ButtonDefaults.shapes()
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(dismissLabel)
            }
        }
    )
}

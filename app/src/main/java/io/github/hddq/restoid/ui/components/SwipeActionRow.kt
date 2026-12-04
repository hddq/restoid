package io.github.hddq.restoid.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val SWIPE_TRIGGER_THRESHOLD_FRACTION = 0.35f

@Immutable
data class SwipeAction(
    val icon: ImageVector,
    val label: String,
    val containerColor: Color,
    val contentColor: Color,
    val enabled: Boolean = true,
    val onTrigger: () -> Unit
)

/**
 * Wraps a list item in a Material 3 Expressive spring-back swipe container.
 * Swiping past the threshold triggers the action and springs the item back to rest
 * instead of dismissing it from the list.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveSwipeActionRow(
    shape: Shape,
    modifier: Modifier = Modifier,
    startToEndAction: SwipeAction? = null,
    endToStartAction: SwipeAction? = null,
    content: @Composable () -> Unit
) {
    if (startToEndAction == null && endToStartAction == null) {
        Box(modifier = modifier.fillMaxWidth()) {
            content()
        }
        return
    }

    val currentStartToEnd by rememberUpdatedState(startToEndAction)
    val currentEndToStart by rememberUpdatedState(endToStartAction)
    val hapticFeedback = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    val canSwipeStartToEnd = startToEndAction?.enabled == true
    val canSwipeEndToStart = endToStartAction?.enabled == true

    val dismissState = rememberSwipeToDismissBoxState(
        positionalThreshold = { totalDistance ->
            totalDistance * SWIPE_TRIGGER_THRESHOLD_FRACTION
        }
    )

    val armedDirection by remember(dismissState) {
        derivedStateOf {
            val direction = dismissState.dismissDirection
            if (
                dismissState.currentValue == SwipeToDismissBoxValue.Settled &&
                direction != SwipeToDismissBoxValue.Settled &&
                dismissState.progress >= SWIPE_TRIGGER_THRESHOLD_FRACTION
            ) {
                direction
            } else {
                SwipeToDismissBoxValue.Settled
            }
        }
    }

    LaunchedEffect(armedDirection) {
        if (armedDirection != SwipeToDismissBoxValue.Settled) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape),
        enableDismissFromStartToEnd = canSwipeStartToEnd,
        enableDismissFromEndToStart = canSwipeEndToStart,
        gesturesEnabled = canSwipeStartToEnd || canSwipeEndToStart,
        onDismiss = { direction ->
            when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    val action = currentStartToEnd
                    if (action != null && action.enabled) {
                        action.onTrigger()
                    }
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    val action = currentEndToStart
                    if (action != null && action.enabled) {
                        action.onTrigger()
                    }
                }
                SwipeToDismissBoxValue.Settled -> Unit
            }
            coroutineScope.launch {
                dismissState.reset()
            }
        },
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val action = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> startToEndAction
                SwipeToDismissBoxValue.EndToStart -> endToStartAction
                SwipeToDismissBoxValue.Settled -> null
            }

            if (action != null && direction != SwipeToDismissBoxValue.Settled) {
                val isArmed = armedDirection == direction
                val motionScheme = MaterialTheme.motionScheme
                val backgroundColor by animateColorAsState(
                    targetValue = if (isArmed) {
                        action.containerColor
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    animationSpec = motionScheme.fastEffectsSpec(),
                    label = "swipe_action_background"
                )
                val foregroundColor by animateColorAsState(
                    targetValue = if (isArmed) {
                        action.contentColor
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = motionScheme.fastEffectsSpec(),
                    label = "swipe_action_foreground"
                )
                val iconScale by animateFloatAsState(
                    targetValue = if (isArmed) 1.15f else 0.9f,
                    animationSpec = motionScheme.fastSpatialSpec(),
                    label = "swipe_action_icon_scale"
                )

                val alignment = if (direction == SwipeToDismissBoxValue.StartToEnd) {
                    Alignment.CenterStart
                } else {
                    Alignment.CenterEnd
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(backgroundColor)
                        .padding(horizontal = 20.dp),
                    contentAlignment = alignment
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (direction == SwipeToDismissBoxValue.StartToEnd) {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = null,
                                tint = foregroundColor,
                                modifier = Modifier.graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                            )
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = foregroundColor
                            )
                        } else {
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = foregroundColor
                            )
                            Icon(
                                imageVector = action.icon,
                                contentDescription = null,
                                tint = foregroundColor,
                                modifier = Modifier.graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                            )
                        }
                    }
                }
            }
        },
        content = {
            content()
        }
    )
}

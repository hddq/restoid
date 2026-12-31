package io.github.hddq.restoid

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuOpen
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationItemIconPosition
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarArrangement
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailState
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.window.core.layout.WindowSizeClass
import kotlinx.coroutines.launch

internal enum class AdaptiveNavigationLayout {
    BottomBarCompact,
    BottomBarMedium,
    RailCollapsed,
    RailExpanded
}

private data class TopLevelDestination(
    val screen: Screen,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TopLevelDestinations = listOf(
    TopLevelDestination(Screen.Home, Icons.Filled.Home, Icons.Outlined.Home),
    TopLevelDestination(Screen.Presets, Icons.Filled.Bookmarks, Icons.Outlined.Bookmarks),
    TopLevelDestination(Screen.Schedules, Icons.Filled.Schedule, Icons.Outlined.Schedule),
    TopLevelDestination(Screen.Settings, Icons.Filled.Settings, Icons.Outlined.Settings)
)

@Composable
internal fun rememberAdaptiveNavigationLayout(): AdaptiveNavigationLayout {
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val windowSizeClass = adaptiveInfo.windowSizeClass
    val isMediumWidth = windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val isExpandedWidth = windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
    val isMediumHeight = windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)

    return when {
        adaptiveInfo.windowPosture.isTabletop -> {
            if (isMediumWidth) AdaptiveNavigationLayout.BottomBarMedium
            else AdaptiveNavigationLayout.BottomBarCompact
        }
        !isMediumWidth -> AdaptiveNavigationLayout.BottomBarCompact
        !isMediumHeight -> AdaptiveNavigationLayout.BottomBarMedium
        isExpandedWidth -> AdaptiveNavigationLayout.RailExpanded
        else -> AdaptiveNavigationLayout.RailCollapsed
    }
}

@Composable
internal fun RestoidShortNavigationBar(
    layout: AdaptiveNavigationLayout,
    selectedScreen: Screen,
    interactionEnabled: Boolean = true,
    onSelectScreen: (Screen) -> Unit
) {
    val isHorizontal = layout == AdaptiveNavigationLayout.BottomBarMedium
    val iconCrossfadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    ShortNavigationBar(
        modifier = Modifier.blockPointerInput(!interactionEnabled),
        arrangement = if (isHorizontal) {
            ShortNavigationBarArrangement.Centered
        } else {
            ShortNavigationBarArrangement.EqualWeight
        }
    ) {
        TopLevelDestinations.forEach { destination ->
            val selected = destination.screen == selectedScreen
            ShortNavigationBarItem(
                selected = selected,
                onClick = {
                    if (interactionEnabled && !selected) {
                        onSelectScreen(destination.screen)
                    }
                },
                iconPosition = if (isHorizontal) {
                    NavigationItemIconPosition.Start
                } else {
                    NavigationItemIconPosition.Top
                },
                icon = {
                    Crossfade(
                        targetState = selected,
                        animationSpec = iconCrossfadeSpec,
                        label = "navIconCrossfade_${destination.screen.route}"
                    ) { isSelected ->
                        Icon(
                            imageVector = if (isSelected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = null
                        )
                    }
                },
                label = {
                    Text(
                        text = stringResource(destination.screen.titleRes),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}

@Composable
internal fun RestoidNavigationRail(
    state: WideNavigationRailState,
    selectedScreen: Screen,
    interactionEnabled: Boolean = true,
    onSelectScreen: (Screen) -> Unit
) {
    val scope = rememberCoroutineScope()
    val railExpanded = state.targetValue == WideNavigationRailValue.Expanded
    val iconCrossfadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val toggleDescription = stringResource(
        if (railExpanded) R.string.cd_collapse_navigation_rail else R.string.cd_expand_navigation_rail
    )

    WideNavigationRail(
        state = state,
        modifier = Modifier.blockPointerInput(!interactionEnabled),
        header = {
            IconButton(
                modifier = Modifier.padding(start = 24.dp),
                shapes = IconButtonDefaults.shapes(),
                onClick = {
                    if (interactionEnabled) {
                        scope.launch {
                            if (railExpanded) state.collapse() else state.expand()
                        }
                    }
                }
            ) {
                Icon(
                    imageVector = if (railExpanded) {
                        Icons.AutoMirrored.Outlined.MenuOpen
                    } else {
                        Icons.Outlined.Menu
                    },
                    contentDescription = toggleDescription
                )
            }
        }
    ) {
        TopLevelDestinations.forEach { destination ->
            val selected = destination.screen == selectedScreen
            WideNavigationRailItem(
                railExpanded = railExpanded,
                selected = selected,
                onClick = {
                    if (interactionEnabled && !selected) {
                        onSelectScreen(destination.screen)
                    }
                },
                icon = {
                    Crossfade(
                        targetState = selected,
                        animationSpec = iconCrossfadeSpec,
                        label = "railIconCrossfade_${destination.screen.route}"
                    ) { isSelected ->
                        Icon(
                            imageVector = if (isSelected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = null
                        )
                    }
                },
                label = {
                    Text(
                        text = stringResource(destination.screen.titleRes),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}

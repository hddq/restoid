package io.github.hddq.restoid

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.window.core.layout.WindowSizeClass
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box

val LocalAppBarActions = compositionLocalOf<MutableState<(@Composable RowScope.() -> Unit)?>> {
    error("LocalAppBarActions not provided")
}

@OptIn(ExperimentalMaterial3Api::class)
val LocalTopAppBarState = compositionLocalOf<TopAppBarState?> { null }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DestinationScaffold(
    titleRes: Int,
    isTopLevel: Boolean,
    reserveBottomNavSpace: Boolean = false,
    isHome: Boolean = false,
    collapsingTopBar: Boolean = true,
    isExiting: Boolean = false,
    titleOverride: String? = null,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    val appBarActions = remember { mutableStateOf<(@Composable RowScope.() -> Unit)?>(null) }
    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val isMediumHeight = windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
    val useCollapsingBar = collapsingTopBar && isMediumHeight
    val scrollBehavior = if (useCollapsingBar) {
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    } else {
        null
    }
    val titleColor = if (isHome) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val topBarColors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.background,
        scrolledContainerColor = MaterialTheme.colorScheme.background,
        titleContentColor = titleColor
    )
    val navigationIcon: @Composable () -> Unit = {
        if (!isTopLevel) {
            FilledTonalIconButton(
                onClick = onBack,
                modifier = Modifier.padding(start = 8.dp),
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back)
                )
            }
        }
    }
    val topBarActions: @Composable RowScope.() -> Unit = {
        actions()
        if (!isTopLevel) {
            appBarActions.value?.invoke(this)
        }
    }

    CompositionLocalProvider(
        LocalAppBarActions provides appBarActions,
        LocalTopAppBarState provides scrollBehavior?.state
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (scrollBehavior != null) {
                        Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                    } else {
                        Modifier
                    }
                )
                .blockPointerInput(isExiting),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                if (scrollBehavior != null) {
                    LargeFlexibleTopAppBar(
                        colors = topBarColors,
                        expandedHeight = 180.dp,
                        title = {
                            Text(
                                text = titleOverride ?: stringResource(titleRes),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = navigationIcon,
                        actions = topBarActions,
                        scrollBehavior = scrollBehavior
                    )
                } else {
                    TopAppBar(
                        colors = topBarColors,
                        title = {
                            Text(
                                text = titleOverride ?: stringResource(titleRes),
                                style = if (isTopLevel) {
                                    MaterialTheme.typography.headlineMediumEmphasized
                                } else {
                                    MaterialTheme.typography.titleLargeEmphasized
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = navigationIcon,
                        actions = topBarActions
                    )
                }
            },
            bottomBar = {
                if (reserveBottomNavSpace) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(ShortNavigationBarDefaults.windowInsets)
                            .height(64.dp)
                    )
                }
            },
            floatingActionButton = floatingActionButton
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = innerPadding.calculateStartPadding(layoutDirection),
                        top = innerPadding.calculateTopPadding(),
                        end = innerPadding.calculateEndPadding(layoutDirection)
                    )
            ) {
                content(PaddingValues(bottom = innerPadding.calculateBottomPadding()))
            }
        }
    }
}

internal fun Modifier.blockPointerInput(blocked: Boolean): Modifier =
    pointerInput(blocked) {
        if (blocked) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                }
            }
        }
    }

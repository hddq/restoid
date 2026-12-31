package io.github.hddq.restoid

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.fillMaxSize

@Composable
internal fun TopLevelTabHost(
    selectedTab: Screen,
    tabOrder: Map<String, Int>,
    isParentExiting: Boolean,
    content: @Composable (tab: Screen, isExiting: Boolean) -> Unit
) {
    val saveableStateHolder = rememberSaveableStateHolder()
    val fadeOutEasing = remember { CubicBezierEasing(0.4f, 0.0f, 1.0f, 1.0f) }
    val motionScheme = MaterialTheme.motionScheme
    val tabSlideEnterSpec = motionScheme.defaultSpatialSpec<IntOffset>()
    val tabSlideExitSpec = motionScheme.fastSpatialSpec<IntOffset>()
    val tabEnterScaleSpec = motionScheme.defaultSpatialSpec<Float>()
    val tabEnterEffectsSpec = motionScheme.defaultEffectsSpec<Float>()

    val parentLifecycleOwner = LocalLifecycleOwner.current
    val activeTab = if (isParentExiting) null else selectedTab
    val currentActiveTab by rememberUpdatedState(activeTab)
    val tabLifecycleOwners = remember(parentLifecycleOwner) {
        mutableMapOf<String, TabLifecycleOwner>()
    }

    AnimatedContent(
        targetState = selectedTab,
        modifier = Modifier.fillMaxSize(),
        contentKey = { it.route },
        transitionSpec = {
            val fromIndex = tabOrder[initialState.route] ?: 0
            val toIndex = tabOrder[targetState.route] ?: 0
            val slideDirection = if (toIndex > fromIndex) {
                AnimatedContentTransitionScope.SlideDirection.Start
            } else {
                AnimatedContentTransitionScope.SlideDirection.End
            }
            ContentTransform(
                targetContentEnter = slideIntoContainer(
                    towards = slideDirection,
                    animationSpec = tabSlideEnterSpec,
                    initialOffset = { it / 12 }
                ) + scaleIn(
                    initialScale = 0.97f,
                    animationSpec = tabEnterScaleSpec
                ) + fadeIn(animationSpec = tabEnterEffectsSpec),
                initialContentExit = slideOutOfContainer(
                    towards = slideDirection,
                    animationSpec = tabSlideExitSpec,
                    targetOffset = { it / 16 }
                ) + fadeOut(
                    animationSpec = tween(durationMillis = 100, easing = fadeOutEasing)
                ),
                sizeTransform = null
            )
        },
        label = "topLevelTabContent"
    ) { tab ->
        val isTabExiting = transition.targetState == EnterExitState.PostExit
        val isExiting = isParentExiting || isTabExiting
        val tabLifecycleOwner = remember(parentLifecycleOwner, tab.route) {
            tabLifecycleOwners.getOrPut(tab.route) { TabLifecycleOwner() }
        }
        DisposableEffect(tabLifecycleOwner) {
            onDispose {
                if (tabLifecycleOwners[tab.route] === tabLifecycleOwner) {
                    tabLifecycleOwners.remove(tab.route)
                }
                tabLifecycleOwner.destroy()
            }
        }
        saveableStateHolder.SaveableStateProvider(tab.route) {
            CompositionLocalProvider(LocalLifecycleOwner provides tabLifecycleOwner) {
                content(tab, isExiting)
            }
        }
    }

    DisposableEffect(parentLifecycleOwner) {
        val observer = LifecycleEventObserver { source, _ ->
            syncTabLifecycles(
                owners = tabLifecycleOwners,
                parentState = source.lifecycle.currentState,
                activeRoute = currentActiveTab?.route
            )
        }
        parentLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            parentLifecycleOwner.lifecycle.removeObserver(observer)
            tabLifecycleOwners.values.toList().forEach { it.destroy() }
            tabLifecycleOwners.clear()
        }
    }

    DisposableEffect(parentLifecycleOwner, activeTab) {
        syncTabLifecycles(
            owners = tabLifecycleOwners,
            parentState = parentLifecycleOwner.lifecycle.currentState,
            activeRoute = activeTab?.route
        )
        onDispose { }
    }
}

private fun syncTabLifecycles(
    owners: Map<String, TabLifecycleOwner>,
    parentState: Lifecycle.State,
    activeRoute: String?
) {
    // Demote outgoing/inactive tabs before promoting the active tab so ON_RESUME never sees two RESUMED tabs.
    owners.entries.toList().forEach { (route, owner) ->
        if (route != activeRoute) {
            owner.updateState(parentState, isActive = false)
        }
    }
    if (activeRoute != null) {
        owners[activeRoute]?.updateState(parentState, isActive = true)
    }
}

internal fun resolveTabLifecycleState(parentState: Lifecycle.State, isActive: Boolean): Lifecycle.State =
    when {
        parentState == Lifecycle.State.DESTROYED -> Lifecycle.State.DESTROYED
        !isActive && parentState.isAtLeast(Lifecycle.State.STARTED) -> Lifecycle.State.STARTED
        else -> parentState
    }

private class TabLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry(this)

    override val lifecycle: Lifecycle
        get() = registry

    fun updateState(parentState: Lifecycle.State, isActive: Boolean) {
        if (registry.currentState == Lifecycle.State.DESTROYED) return
        val targetState = resolveTabLifecycleState(parentState, isActive)
        if (targetState == Lifecycle.State.DESTROYED && registry.currentState == Lifecycle.State.INITIALIZED) {
            return
        }
        if (registry.currentState != targetState) {
            registry.currentState = targetState
        }
    }

    fun destroy() {
        if (registry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}

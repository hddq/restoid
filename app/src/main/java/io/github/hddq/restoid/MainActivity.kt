package io.github.hddq.restoid

import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuOpen
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationItemIconPosition
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarArrangement
import androidx.compose.material3.ShortNavigationBarDefaults
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailState
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.window.core.layout.WindowSizeClass
import kotlinx.coroutines.launch
import io.github.hddq.restoid.data.NotificationRepository
import io.github.hddq.restoid.ui.components.AppSortMenuButton
import io.github.hddq.restoid.ui.components.ChangelogDialog
import io.github.hddq.restoid.ui.components.parseChangelogItems
import io.github.hddq.restoid.ui.home.HomeViewModel
import io.github.hddq.restoid.ui.home.HomeViewModelFactory
import io.github.hddq.restoid.ui.presets.AddEditPresetScreen
import io.github.hddq.restoid.ui.presets.PresetBackupConfigScreen
import io.github.hddq.restoid.ui.presets.PresetCheckConfigScreen
import io.github.hddq.restoid.ui.presets.PresetCustomDirectoriesConfigScreen
import io.github.hddq.restoid.ui.presets.PresetDeviceDataConfigScreen
import io.github.hddq.restoid.ui.presets.PresetForgetConfigScreen
import io.github.hddq.restoid.ui.presets.PresetForgetDryRunScreen
import io.github.hddq.restoid.ui.presets.PresetsRoutes
import io.github.hddq.restoid.ui.presets.PresetsScreen
import io.github.hddq.restoid.ui.presets.PresetsViewModel
import io.github.hddq.restoid.ui.presets.PresetsViewModelFactory
import io.github.hddq.restoid.ui.restore.RestoreViewModel
import io.github.hddq.restoid.ui.restore.RestoreViewModelFactory
import io.github.hddq.restoid.ui.runtasks.BackupConfigScreen
import io.github.hddq.restoid.ui.runtasks.CustomDirectoriesConfigScreen
import io.github.hddq.restoid.ui.runtasks.CheckConfigScreen
import io.github.hddq.restoid.ui.runtasks.DeviceDataConfigScreen
import io.github.hddq.restoid.ui.runtasks.ForgetConfigScreen
import io.github.hddq.restoid.ui.runtasks.ForgetDryRunScreen
import io.github.hddq.restoid.ui.runtasks.RunTasksRoutes
import io.github.hddq.restoid.ui.runtasks.RunTasksScreen
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import io.github.hddq.restoid.ui.runtasks.RunTasksViewModel
import io.github.hddq.restoid.ui.runtasks.RunTasksViewModelFactory
import io.github.hddq.restoid.ui.schedules.AddEditScheduleScreen
import io.github.hddq.restoid.ui.schedules.SchedulesRoutes
import io.github.hddq.restoid.ui.schedules.SchedulesScreen
import io.github.hddq.restoid.ui.schedules.SchedulesViewModel
import io.github.hddq.restoid.ui.schedules.SchedulesViewModelFactory
import io.github.hddq.restoid.ui.operation.OperationLogsViewModel
import io.github.hddq.restoid.ui.operation.OperationLogsViewModelFactory
import io.github.hddq.restoid.ui.screens.HomeScreen
import io.github.hddq.restoid.ui.screens.LicensesScreen
import io.github.hddq.restoid.ui.screens.OperationLogsScreen
import io.github.hddq.restoid.ui.screens.OperationProgressScreen
import io.github.hddq.restoid.ui.screens.RestoreScreen
import io.github.hddq.restoid.ui.screens.SettingsScreen
import io.github.hddq.restoid.ui.screens.SNAPSHOT_FORGOTTEN_RESULT_KEY
import io.github.hddq.restoid.ui.screens.SnapshotDetailsScreen
import io.github.hddq.restoid.ui.screens.WelcomeScreen
import io.github.hddq.restoid.ui.settings.SettingsViewModel
import io.github.hddq.restoid.ui.settings.SettingsViewModelFactory
import io.github.hddq.restoid.ui.theme.RestoidTheme
import io.github.hddq.restoid.updater.AppUpdateManager
import io.github.hddq.restoid.updater.AppUpdateProvider

val LocalAppBarActions = compositionLocalOf<MutableState<(@Composable RowScope.() -> Unit)?>> {
    error("LocalAppBarActions not provided")
}

class MainActivity : FragmentActivity() {
    private companion object {
        const val TOP_LEVEL_ROUTE = "top_level"
        const val STATE_APP_UNLOCKED = "state_app_unlocked"
        const val STATE_OPEN_OPERATION_PROGRESS = "state_open_operation_progress"
        const val STATE_OPEN_OPERATION_LOG_ID = "state_open_operation_log_id"
        const val STATE_OPEN_APP_UPDATE = "state_open_app_update"
        const val APP_UNLOCK_BACKGROUND_TIMEOUT_MS = 60_000L
    }

    private var isAppUnlocked by mutableStateOf(false)
    private var isContentInitialized = false
    private var backgroundedAtElapsedRealtimeMs: Long? = null
    private var isAuthenticationInProgress = false
    private var openOperationProgressOnLaunch by mutableStateOf(false)
    private var openOperationLogIdOnLaunch by mutableStateOf<String?>(null)
    private var openAppUpdateOnLaunch by mutableStateOf(false)

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                isAppUnlocked = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext as RestoidApplication
        isAppUnlocked = savedInstanceState?.getBoolean(STATE_APP_UNLOCKED) ?: false
        openOperationProgressOnLaunch = savedInstanceState?.getBoolean(STATE_OPEN_OPERATION_PROGRESS)
            ?: consumeOpenOperationProgressFlag(intent)
        openOperationLogIdOnLaunch = savedInstanceState?.getString(STATE_OPEN_OPERATION_LOG_ID)
            ?: consumeOpenOperationLogIdFlag(intent)
        openAppUpdateOnLaunch = savedInstanceState?.getBoolean(STATE_OPEN_APP_UPDATE)
            ?: consumeOpenAppUpdateFlag(intent)
        if (openOperationLogIdOnLaunch != null) {
            openOperationProgressOnLaunch = false
        }
        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        enableEdgeToEdge()

        launchAppContent(app)

        if (app.preferencesRepository.loadRequireAppUnlock() && !isAppUnlocked) {
            authenticateAndLaunch(app)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_APP_UNLOCKED, isAppUnlocked)
        outState.putBoolean(STATE_OPEN_OPERATION_PROGRESS, openOperationProgressOnLaunch)
        outState.putString(STATE_OPEN_OPERATION_LOG_ID, openOperationLogIdOnLaunch)
        outState.putBoolean(STATE_OPEN_APP_UPDATE, openAppUpdateOnLaunch)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()

        val app = applicationContext as RestoidApplication
        if (!app.preferencesRepository.loadRequireAppUnlock()) {
            backgroundedAtElapsedRealtimeMs = null
            return
        }

        if (!isAppUnlocked) {
            authenticateAndLaunch(app)
        } else {
            val backgroundedAt = backgroundedAtElapsedRealtimeMs
            backgroundedAtElapsedRealtimeMs = null
            if (backgroundedAt != null) {
                val timeInBackgroundMs = SystemClock.elapsedRealtime() - backgroundedAt
                if (timeInBackgroundMs >= APP_UNLOCK_BACKGROUND_TIMEOUT_MS) {
                    isAppUnlocked = false
                    authenticateAndLaunch(app)
                }
            }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(screenOffReceiver)
        super.onDestroy()
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            backgroundedAtElapsedRealtimeMs = SystemClock.elapsedRealtime()
        }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val shouldOpenProgress = consumeOpenOperationProgressFlag(intent)
        val logId = consumeOpenOperationLogIdFlag(intent)
        if (consumeOpenAppUpdateFlag(intent)) {
            openAppUpdateOnLaunch = true
        }
        if (logId != null) {
            openOperationLogIdOnLaunch = logId
            openOperationProgressOnLaunch = false
        } else if (shouldOpenProgress) {
            openOperationProgressOnLaunch = true
            openOperationLogIdOnLaunch = null
        }
    }

    private fun consumeOpenAppUpdateFlag(sourceIntent: Intent?): Boolean {
        if (sourceIntent == null) return false
        val shouldOpen = sourceIntent.getBooleanExtra(AppUpdateManager.EXTRA_OPEN_APP_UPDATE, false)
        if (shouldOpen) {
            sourceIntent.removeExtra(AppUpdateManager.EXTRA_OPEN_APP_UPDATE)
        }
        setIntent(sourceIntent)
        return shouldOpen
    }

    private fun consumeOpenOperationLogIdFlag(sourceIntent: Intent?): String? {
        if (sourceIntent == null) return null
        val logId = sourceIntent.getStringExtra(NotificationRepository.EXTRA_OPEN_OPERATION_LOG_ID)
        if (logId != null) {
            sourceIntent.removeExtra(NotificationRepository.EXTRA_OPEN_OPERATION_LOG_ID)
        }
        setIntent(sourceIntent)
        return logId
    }

    private fun consumeOpenOperationProgressFlag(sourceIntent: Intent?): Boolean {
        if (sourceIntent == null) return false
        val shouldOpen = sourceIntent.getBooleanExtra(NotificationRepository.EXTRA_OPEN_OPERATION_PROGRESS, false)
        if (shouldOpen) {
            sourceIntent.removeExtra(NotificationRepository.EXTRA_OPEN_OPERATION_PROGRESS)
        }
        setIntent(sourceIntent)
        return shouldOpen
    }

    private fun authenticateAndLaunch(app: RestoidApplication) {
        if (isAuthenticationInProgress) {
            return
        }

        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val canAuthenticate = BiometricManager.from(this).canAuthenticate(authenticators)

        if (canAuthenticate != BiometricManager.BIOMETRIC_SUCCESS) {
            isAppUnlocked = true
            launchAppContent(app)
            return
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.app_unlock_prompt_title))
            .setSubtitle(getString(R.string.app_unlock_prompt_subtitle))
            .setAllowedAuthenticators(authenticators)
            .build()

        val biometricPrompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    isAuthenticationInProgress = false
                    isAppUnlocked = true
                    launchAppContent(app)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    isAuthenticationInProgress = false
                }
            }
        )

        isAuthenticationInProgress = true
        biometricPrompt.authenticate(promptInfo)
    }

    private fun launchAppContent(app: RestoidApplication) {
        if (isContentInitialized) {
            return
        }
        isContentInitialized = true

        setContent {
            RestoidTheme {
                androidx.compose.material3.Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.background
                ) {
                    if (!isAppUnlocked && app.preferencesRepository.loadRequireAppUnlock()) {
                        androidx.compose.foundation.layout.Box(
                            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                            contentAlignment = androidx.compose.ui.Alignment.Center
                        ) {
                            val unlockButtonHeight = ButtonDefaults.MediumContainerHeight
                            androidx.compose.material3.Button(
                                onClick = { authenticateAndLaunch(app) },
                                shapes = ButtonDefaults.shapesFor(unlockButtonHeight),
                                contentPadding = ButtonDefaults.contentPaddingFor(unlockButtonHeight),
                                modifier = Modifier.heightIn(min = unlockButtonHeight)
                            ) {
                                androidx.compose.material3.Text(
                                    text = getString(R.string.app_unlock_prompt_title),
                                    style = ButtonDefaults.textStyleFor(unlockButtonHeight)
                                )
                            }
                        }
                        return@Surface
                    }

                    val startDestination = remember {
                        if (app.preferencesRepository.loadOnboardingCompleted()) {
                            TOP_LEVEL_ROUTE
                        } else if (app.repositoriesRepository.hasAnyConfiguredRepositories()) {
                            app.preferencesRepository.saveOnboardingCompleted(true)
                            TOP_LEVEL_ROUTE
                        } else {
                            Screen.Welcome.route
                        }
                    }
                    val navController = key(TOP_LEVEL_ROUTE) { rememberNavController() }
                    val topLevelTabOrder = remember {
                        mapOf(
                            Screen.Home.route to 0,
                            Screen.Presets.route to 1,
                            Screen.Schedules.route to 2,
                            Screen.Settings.route to 3
                        )
                    }
                    val navBackStackEntry by navController.currentBackStackEntryAsState()
                    val currentRoute = navBackStackEntry?.destination?.route
                    val showBottomBar = currentRoute == TOP_LEVEL_ROUTE ||
                        (currentRoute == null && startDestination == TOP_LEVEL_ROUTE)
                    var selectedTabRoute by rememberSaveable { mutableStateOf(Screen.Home.route) }
                    var selectCreatedPresetInSchedule by rememberSaveable { mutableStateOf(false) }
                    val selectedTopLevelScreen = when (selectedTabRoute) {
                        Screen.Presets.route -> Screen.Presets
                        Screen.Schedules.route -> Screen.Schedules
                        Screen.Settings.route -> Screen.Settings
                        else -> Screen.Home
                    }

                    val homeViewModel: HomeViewModel = viewModel(
                        factory = HomeViewModelFactory(
                            app,
                            app.repositoriesRepository,
                            app.resticBinaryManager,
                            app.resticRepository,
                            app.appInfoRepository,
                            app.metadataRepository,
                            app.operationWorkRepository,
                            app.rootRepository,
                            app.storagePermissionRepository,
                            app.tagRepository
                        )
                    )
                    val homeUiState by homeViewModel.uiState.collectAsStateWithLifecycle()

                    val isNavigationAllowed = isAppUnlocked || !app.preferencesRepository.loadRequireAppUnlock()

                    if (openOperationLogIdOnLaunch != null && isNavigationAllowed) {
                        val targetLogId = openOperationLogIdOnLaunch
                        androidx.compose.runtime.LaunchedEffect(targetLogId, isNavigationAllowed) {
                            navController.navigate("${Screen.OperationLogs.route}?logId=$targetLogId") {
                                launchSingleTop = true
                            }
                            openOperationLogIdOnLaunch = null
                        }
                    }

                    if (openOperationProgressOnLaunch && isNavigationAllowed) {
                        androidx.compose.runtime.LaunchedEffect(openOperationProgressOnLaunch, isNavigationAllowed) {
                            navController.navigate(Screen.OperationProgress.route) {
                                launchSingleTop = true
                            }
                            openOperationProgressOnLaunch = false
                        }
                    }

                    val changelogItems = remember { parseChangelogItems(BuildConfig.APP_CHANGELOG) }
                    var showChangelogDialog by remember {
                        mutableStateOf(
                            startDestination == TOP_LEVEL_ROUTE &&
                                changelogItems.isNotEmpty() &&
                                app.preferencesRepository.loadLastSeenChangelogVersionCode() != BuildConfig.BASE_VERSION_CODE
                        )
                    }
                    if (showChangelogDialog && showBottomBar && isNavigationAllowed) {
                        ChangelogDialog(
                            versionName = BuildConfig.VERSION_NAME,
                            items = changelogItems,
                            onDismiss = {
                                app.preferencesRepository.saveLastSeenChangelogVersionCode(BuildConfig.BASE_VERSION_CODE)
                                showChangelogDialog = false
                            }
                        )
                    }

                    val activityLifecycleOwner = LocalLifecycleOwner.current
                    DisposableEffect(activityLifecycleOwner, startDestination, isNavigationAllowed) {
                        val observer = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_START &&
                                startDestination == TOP_LEVEL_ROUTE &&
                                isNavigationAllowed
                            ) {
                                app.appUpdateManager.checkForUpdates(manual = false)
                            }
                        }
                        activityLifecycleOwner.lifecycle.addObserver(observer)
                        onDispose { activityLifecycleOwner.lifecycle.removeObserver(observer) }
                    }

                    if (openAppUpdateOnLaunch && isNavigationAllowed) {
                        LaunchedEffect(openAppUpdateOnLaunch, isNavigationAllowed) {
                            app.appUpdateManager.openUpdateDialogFromNotification()
                            openAppUpdateOnLaunch = false
                        }
                    }

                    AppUpdateProvider.UpdateDialogHost(
                        updateManager = app.appUpdateManager,
                        allowShowing = showBottomBar && isNavigationAllowed && !showChangelogDialog
                    )

                    val standardEasing = remember { CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f) }
                    val predictiveEasing = remember { CubicBezierEasing(0.4f, 0.0f, 0.2f, 1.0f) }
                    val fadeOutEasing = remember { CubicBezierEasing(0.4f, 0.0f, 1.0f, 1.0f) }
                    val motionScheme = MaterialTheme.motionScheme
                    val bottomBarEnterSpatialSpec = motionScheme.defaultSpatialSpec<IntOffset>()
                    val bottomBarExitSpatialSpec = motionScheme.fastSpatialSpec<IntOffset>()
                    val bottomBarEnterEffectsSpec = motionScheme.defaultEffectsSpec<Float>()
                    val bottomBarExitEffectsSpec = motionScheme.fastEffectsSpec<Float>()

                    val selectTopLevelTab: (Screen) -> Unit = { screen ->
                        val liveRoute = navController.currentBackStackEntry?.destination?.route
                        if ((liveRoute == null || liveRoute == TOP_LEVEL_ROUTE) && screen.route != selectedTabRoute) {
                            selectedTabRoute = screen.route
                        }
                    }

                    val navigateFromTab: (Screen, () -> Unit) -> Unit = { tab, action ->
                        if (
                            selectedTabRoute == tab.route &&
                            navController.currentBackStackEntry?.destination?.route == TOP_LEVEL_ROUTE
                        ) {
                            action()
                        }
                    }

                    val navigationLayout = rememberAdaptiveNavigationLayout()
                    val useNavigationRail = navigationLayout == AdaptiveNavigationLayout.RailCollapsed ||
                        navigationLayout == AdaptiveNavigationLayout.RailExpanded
                    val railDefaultValue = if (navigationLayout == AdaptiveNavigationLayout.RailExpanded) {
                        WideNavigationRailValue.Expanded
                    } else {
                        WideNavigationRailValue.Collapsed
                    }
                    val railState = rememberWideNavigationRailState(initialValue = railDefaultValue)
                    LaunchedEffect(railDefaultValue) {
                        if (railDefaultValue == WideNavigationRailValue.Expanded) {
                            railState.expand()
                        } else {
                            railState.collapse()
                        }
                    }

                    Row(modifier = Modifier.fillMaxSize()) {
                        AnimatedVisibility(
                            visible = showBottomBar && useNavigationRail,
                            enter = expandHorizontally(
                                animationSpec = motionScheme.defaultSpatialSpec(),
                                expandFrom = Alignment.Start
                            ) + fadeIn(animationSpec = bottomBarEnterEffectsSpec),
                            exit = shrinkHorizontally(
                                animationSpec = motionScheme.fastSpatialSpec(),
                                shrinkTowards = Alignment.Start
                            ) + fadeOut(animationSpec = bottomBarExitEffectsSpec)
                        ) {
                            RestoidNavigationRail(
                                state = railState,
                                selectedScreen = selectedTopLevelScreen,
                                interactionEnabled = showBottomBar && useNavigationRail,
                                onSelectScreen = selectTopLevelTab
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                        ) {
                        NavHost(
                            navController = navController,
                            startDestination = startDestination,
                            modifier = Modifier.fillMaxSize(),
                            enterTransition = {
                                slideIntoContainer(
                                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                                    animationSpec = tween(320, easing = standardEasing),
                                    initialOffset = { it / 4 }
                                ) + scaleIn(
                                    initialScale = 0.95f,
                                    animationSpec = tween(320, easing = standardEasing)
                                ) + fadeIn(animationSpec = tween(200, easing = standardEasing))
                            },
                            exitTransition = {
                                slideOutOfContainer(
                                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                                    animationSpec = tween(320, easing = standardEasing),
                                    targetOffset = { it / 6 }
                                ) + scaleOut(
                                    targetScale = 0.95f,
                                    animationSpec = tween(320, easing = standardEasing)
                                ) + fadeOut(animationSpec = tween(1, delayMillis = 320))
                            },
                            popEnterTransition = {
                                slideIntoContainer(
                                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                                    animationSpec = tween(320, easing = predictiveEasing),
                                    initialOffset = { it / 5 }
                                ) + scaleIn(
                                    initialScale = 0.94f,
                                    animationSpec = tween(320, easing = predictiveEasing)
                                ) + fadeIn(
                                    initialAlpha = 0.6f,
                                    animationSpec = tween(320, easing = predictiveEasing)
                                )
                            },
                            popExitTransition = {
                                scaleOut(
                                    targetScale = 0.92f,
                                    animationSpec = tween(320, easing = predictiveEasing)
                                ) + slideOutOfContainer(
                                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                                    animationSpec = tween(320, easing = predictiveEasing),
                                    targetOffset = { it / 4 }
                                ) + fadeOut(
                                    animationSpec = tween(190, delayMillis = 130, easing = fadeOutEasing)
                                )
                            },
                            predictivePopEnterTransition = { swipeEdge ->
                                val slideDirection = if (swipeEdge == BackEventCompat.EDGE_RIGHT) {
                                    AnimatedContentTransitionScope.SlideDirection.Left
                                } else {
                                    AnimatedContentTransitionScope.SlideDirection.Right
                                }
                                slideIntoContainer(
                                    towards = slideDirection,
                                    animationSpec = tween(350, easing = predictiveEasing),
                                    initialOffset = { it / 5 }
                                ) + scaleIn(
                                    initialScale = 0.94f,
                                    animationSpec = tween(350, easing = predictiveEasing)
                                ) + fadeIn(
                                    initialAlpha = 0.6f,
                                    animationSpec = tween(350, easing = predictiveEasing)
                                )
                            },
                            predictivePopExitTransition = { swipeEdge ->
                                val slideDirection = if (swipeEdge == BackEventCompat.EDGE_RIGHT) {
                                    AnimatedContentTransitionScope.SlideDirection.Left
                                } else {
                                    AnimatedContentTransitionScope.SlideDirection.Right
                                }
                                val pivotX = if (swipeEdge == BackEventCompat.EDGE_RIGHT) 0.25f else 0.75f
                                scaleOut(
                                    targetScale = 0.92f,
                                    transformOrigin = TransformOrigin(pivotX, 0.5f),
                                    animationSpec = tween(350, easing = predictiveEasing)
                                ) + slideOutOfContainer(
                                    towards = slideDirection,
                                    animationSpec = tween(350, easing = predictiveEasing),
                                    targetOffset = { it / 4 }
                                ) + fadeOut(
                                    animationSpec = tween(210, delayMillis = 140, easing = fadeOutEasing)
                                )
                            }
                        ) {
                        composable(Screen.Welcome.route) { welcomeEntry ->
                            val vm: SettingsViewModel = viewModel(
                                viewModelStoreOwner = welcomeEntry,
                                factory = SettingsViewModelFactory(
                                    applicationContext,
                                    app.rootRepository,
                                    app.shizukuRepository,
                                    app.resticBinaryManager,
                                    app.resticRepository,
                                    app.repositoriesRepository,
                                    app.scheduleRepository,
                                    app.notificationRepository,
                                    app.preferencesRepository,
                                    app.storagePermissionRepository,
                                    app.localNetworkPermissionRepository
                                )
                            )
                            WelcomeScreen(
                                viewModel = vm,
                                onFinish = {
                                    app.preferencesRepository.saveOnboardingCompleted(true)
                                    app.preferencesRepository.saveLastSeenChangelogVersionCode(BuildConfig.BASE_VERSION_CODE)
                                    navController.navigate(TOP_LEVEL_ROUTE) {
                                        popUpTo(Screen.Welcome.route) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }
                        composable(TOP_LEVEL_ROUTE) { topLevelEntry ->
                            val isNavDestinationExiting = transition.targetState == EnterExitState.PostExit
                            BackHandler(enabled = selectedTopLevelScreen != Screen.Home && currentRoute == TOP_LEVEL_ROUTE) {
                                selectTopLevelTab(Screen.Home)
                            }
                            TopLevelTabHost(
                                selectedTab = selectedTopLevelScreen,
                                tabOrder = topLevelTabOrder,
                                isParentExiting = isNavDestinationExiting
                            ) { tab, isExiting ->
                                when (tab) {
                                            Screen.Home -> {
                                                val isRepoReady = homeUiState.isRepoReady
                                                DestinationScaffold(
                                                    titleRes = R.string.home_title,
                                                    isTopLevel = true,
                                                    reserveBottomNavSpace = !useNavigationRail,
                                                    isHome = true,
                                                    isExiting = isExiting,
                                                    onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() },
                                                    actions = {
                                                        IconButton(
                                                            onClick = {
                                                                navigateFromTab(Screen.Home) {
                                                                    navController.navigate(Screen.OperationLogs.route) {
                                                                        launchSingleTop = true
                                                                    }
                                                                }
                                                            },
                                                            shapes = IconButtonDefaults.shapes()
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                                                                contentDescription = stringResource(R.string.screen_operation_logs)
                                                            )
                                                        }
                                                    },
                                                    floatingActionButton = {
                                                        if (homeUiState.selectedSnapshotIds.isEmpty()) {
                                                            ExtendedFloatingActionButton(
                                                                text = { Text(stringResource(R.string.screen_tasks)) },
                                                                icon = { Icon(Icons.Outlined.PlayArrow, contentDescription = stringResource(R.string.screen_tasks)) },
                                                                onClick = {
                                                                    if (isRepoReady) {
                                                                        navigateFromTab(Screen.Home) {
                                                                            navController.navigate(Screen.RunTasks.route) {
                                                                                launchSingleTop = true
                                                                            }
                                                                        }
                                                                    }
                                                                },
                                                                shape = RoundedCornerShape(20.dp),
                                                                containerColor = if (isRepoReady) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                                contentColor = if (isRepoReady) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                                            )
                                                        }
                                                    }
                                                ) { contentPadding ->
                                                    HomeScreen(
                                                        onSnapshotClick = { snapshotId ->
                                                            navigateFromTab(Screen.Home) {
                                                                navController.navigate("${Screen.SnapshotDetails.route}/$snapshotId")
                                                            }
                                                        },
                                                        onRestoreSnapshotClick = { snapshotId ->
                                                            navigateFromTab(Screen.Home) {
                                                                navController.navigate("${Screen.Restore.route}/$snapshotId")
                                                            }
                                                        },
                                                        onRequestForgetSnapshot = { snapshotId -> homeViewModel.requestForgetSnapshot(snapshotId) },
                                                        onRequestForgetSelectedSnapshots = { homeViewModel.requestForgetSelectedSnapshots() },
                                                        onConfirmForgetSnapshot = { homeViewModel.confirmForgetSnapshot() },
                                                        onDismissForgetDialog = { homeViewModel.dismissForgetDialog() },
                                                        onDismissForgetErrorDialog = { homeViewModel.dismissForgetErrorDialog() },
                                                        onToggleSnapshotSelection = { snapshotId -> homeViewModel.toggleSnapshotSelection(snapshotId) },
                                                        onSelectAllSnapshots = { snapshotIds -> homeViewModel.selectAllSnapshots(snapshotIds) },
                                                        onClearSnapshotSelection = { homeViewModel.clearSnapshotSelection() },
                                                        uiState = homeUiState,
                                                        onRefresh = { homeViewModel.refreshSnapshots() },
                                                        onCheckStoragePermission = { homeViewModel.checkStoragePermission() },
                                                        onPasswordEntered = { p, s -> homeViewModel.onPasswordEntered(p, s) },
                                                        onSftpPasswordEntered = { keyOrPassword, passphrase, save ->
                                                            homeViewModel.onSftpPasswordEntered(keyOrPassword, passphrase, save)
                                                        },
                                                        onRestCredentialsEntered = { u, p, s -> homeViewModel.onRestCredentialsEntered(u, p, s) },
                                                        onS3CredentialsEntered = { u, p, s -> homeViewModel.onS3CredentialsEntered(u, p, s) },
                                                        onRetryRepositoryPasswordEntry = { homeViewModel.onRetryRepositoryPasswordEntry() },
                                                        onRetrySftpPasswordEntry = { homeViewModel.onRetrySftpPasswordEntry() },
                                                        onRetryRestCredentialsEntry = { homeViewModel.onRetryRestCredentialsEntry() },
                                                        onRetryS3CredentialsEntry = { homeViewModel.onRetryS3CredentialsEntry() },
                                                        onDismissCredentialPrompt = { homeViewModel.onDismissCredentialPrompt() },
                                                        onOpenOperationProgress = {
                                                            navigateFromTab(Screen.Home) {
                                                                navController.navigate(Screen.OperationProgress.route) {
                                                                    launchSingleTop = true
                                                                }
                                                            }
                                                        },
                                                        onForceStopOperation = { homeViewModel.forceStopOperation() },
                                                        onToggleFilterTag = { homeViewModel.toggleFilterTag(it) },
                                                        onClearFilterTags = { homeViewModel.clearFilterTags() },
                                                        onRefreshRepoTags = { homeViewModel.refreshRepoTags() },
                                                        contentPadding = contentPadding
                                                    )
                                                }
                                            }
                                            Screen.Presets -> {
                                                val vm: PresetsViewModel = viewModel(
                                                    viewModelStoreOwner = topLevelEntry,
                                                    factory = PresetsViewModelFactory(
                                                        app,
                                                        app.taskPresetRepository,
                                                        app.scheduleRepository,
                                                        app.repositoriesRepository,
                                                        app.appInfoRepository,
                                                        app.rootRepository,
                                                        app.resticBinaryManager,
                                                        app.resticRepository,
                                                        app.preferencesRepository,
                                                        app.operationWorkRepository,
                                                        app.tagRepository
                                                    )
                                                )
                                                val presetsUiState by vm.uiState.collectAsStateWithLifecycle()
                                                val isRepoSelected = presetsUiState.selectedRepoKey != null
                                                DestinationScaffold(
                                                    titleRes = R.string.topbar_presets,
                                                    isTopLevel = true,
                                                    reserveBottomNavSpace = !useNavigationRail,
                                                    isExiting = isExiting,
                                                    onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() },
                                                    floatingActionButton = {
                                                        ExtendedFloatingActionButton(
                                                            onClick = {
                                                                if (isRepoSelected) {
                                                                    navigateFromTab(Screen.Presets) {
                                                                        selectCreatedPresetInSchedule = false
                                                                        vm.startAddPreset()
                                                                        navController.navigate(PresetsRoutes.AddEdit)
                                                                    }
                                                                }
                                                            },
                                                            icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                                                            text = { Text(stringResource(R.string.fab_new_preset)) },
                                                            shape = RoundedCornerShape(20.dp),
                                                            containerColor = if (isRepoSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                            contentColor = if (isRepoSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                                        )
                                                    }
                                                ) { contentPadding ->
                                                    PresetsScreen(
                                                        viewModel = vm,
                                                        onEditPreset = { preset ->
                                                            navigateFromTab(Screen.Presets) {
                                                                selectCreatedPresetInSchedule = false
                                                                vm.startEditPreset(preset)
                                                                navController.navigate(PresetsRoutes.AddEdit)
                                                            }
                                                        },
                                                        onDuplicatePreset = { preset ->
                                                            navigateFromTab(Screen.Presets) {
                                                                selectCreatedPresetInSchedule = false
                                                                vm.startEditPreset(preset, asCopy = true)
                                                                navController.navigate(PresetsRoutes.AddEdit)
                                                            }
                                                        },
                                                        onNavigateToOperationProgress = {
                                                            navigateFromTab(Screen.Presets) {
                                                                navController.navigate(Screen.OperationProgress.route) {
                                                                    launchSingleTop = true
                                                                }
                                                            }
                                                        },
                                                        contentPadding = contentPadding
                                                    )
                                                }
                                            }
                                            Screen.Schedules -> {
                                                val vm: SchedulesViewModel = viewModel(
                                                    viewModelStoreOwner = topLevelEntry,
                                                    factory = SchedulesViewModelFactory(
                                                        app,
                                                        app.scheduleRepository,
                                                        app.taskPresetRepository,
                                                        app.repositoriesRepository,
                                                        app.rootRepository
                                                    )
                                                )
                                                val schedulesUiState by vm.uiState.collectAsStateWithLifecycle()
                                                val isRepoSelected = schedulesUiState.selectedRepoKey != null
                                                DestinationScaffold(
                                                    titleRes = R.string.topbar_schedules,
                                                    isTopLevel = true,
                                                    reserveBottomNavSpace = !useNavigationRail,
                                                    isExiting = isExiting,
                                                    onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() },
                                                    floatingActionButton = {
                                                        ExtendedFloatingActionButton(
                                                            onClick = {
                                                                if (isRepoSelected) {
                                                                    navigateFromTab(Screen.Schedules) {
                                                                        vm.startAddSchedule()
                                                                        navController.navigate(SchedulesRoutes.AddEdit)
                                                                    }
                                                                }
                                                            },
                                                            icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                                                            text = { Text(stringResource(R.string.fab_add_schedule)) },
                                                            shape = RoundedCornerShape(20.dp),
                                                            containerColor = if (isRepoSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                            contentColor = if (isRepoSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                                        )
                                                    }
                                                ) { contentPadding ->
                                                    SchedulesScreen(
                                                        viewModel = vm,
                                                        onEditSchedule = { schedule ->
                                                            navigateFromTab(Screen.Schedules) {
                                                                vm.startEditSchedule(schedule)
                                                                navController.navigate(SchedulesRoutes.AddEdit)
                                                            }
                                                        },
                                                        contentPadding = contentPadding
                                                    )
                                                }
                                            }
                                            Screen.Settings -> {
                                                val vm: SettingsViewModel = viewModel(
                                                    viewModelStoreOwner = topLevelEntry,
                                                    factory = SettingsViewModelFactory(
                                                        applicationContext,
                                                        app.rootRepository,
                                                        app.shizukuRepository,
                                                        app.resticBinaryManager,
                                                        app.resticRepository,
                                                        app.repositoriesRepository,
                                                        app.scheduleRepository,
                                                        app.notificationRepository,
                                                        app.preferencesRepository,
                                                        app.storagePermissionRepository,
                                                        app.localNetworkPermissionRepository
                                                    )
                                                )
                                                DestinationScaffold(
                                                    titleRes = R.string.screen_settings,
                                                    isTopLevel = true,
                                                    reserveBottomNavSpace = !useNavigationRail,
                                                    isExiting = isExiting,
                                                    onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                                ) { contentPadding ->
                                                    SettingsScreen(
                                                        viewModel = vm,
                                                        updateManager = app.appUpdateManager,
                                                        onNavigateToLicenses = {
                                                            navigateFromTab(Screen.Settings) {
                                                                navController.navigate(Screen.Licenses.route)
                                                            }
                                                        },
                                                        contentPadding = contentPadding
                                                    )
                                                }
                                            }
                                    else -> Unit
                                }
                            }
                        }
                        navigation(
                            startDestination = PresetsRoutes.AddEdit,
                            route = Screen.Presets.route
                        ) {
                                composable(PresetsRoutes.AddEdit) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(TOP_LEVEL_ROUTE)
                                    }
                                    val vm: PresetsViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = PresetsViewModelFactory(
                                            app,
                                            app.taskPresetRepository,
                                            app.scheduleRepository,
                                            app.repositoriesRepository,
                                            app.appInfoRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.tagRepository
                                        )
                                    )
                                    val schedulesVm: SchedulesViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = SchedulesViewModelFactory(
                                            app,
                                            app.scheduleRepository,
                                            app.taskPresetRepository,
                                            app.repositoriesRepository,
                                            app.rootRepository
                                        )
                                    )
                                    val cameFromScheduleEditor = remember(backStackEntry) {
                                        navController.previousBackStackEntry?.destination?.route == SchedulesRoutes.AddEdit
                                    }
                                    val state by vm.addEditState.collectAsStateWithLifecycle()
                                    DestinationScaffold(
                                        titleRes = if (state.id == null) R.string.topbar_add_preset else R.string.topbar_edit_preset,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { vm.onBackPress() },
                                        floatingActionButton = {
                                            ExtendedFloatingActionButton(
                                                onClick = { vm.savePreset() },
                                                modifier = Modifier.animateFloatingActionButton(
                                                    visible = !state.isSaving && !state.editor.isLoadingApps,
                                                    alignment = Alignment.BottomEnd
                                                ),
                                                shape = RoundedCornerShape(20.dp),
                                                icon = { Icon(Icons.Outlined.Check, contentDescription = stringResource(R.string.action_save)) },
                                                text = { Text(stringResource(R.string.action_save)) }
                                            )
                                        }
                                    ) { contentPadding ->
                                        AddEditPresetScreen(
                                            viewModel = vm,
                                            onNavigateBack = { savedPresetId ->
                                                if (savedPresetId != null && selectCreatedPresetInSchedule) {
                                                    schedulesVm.refreshPresets(selectPresetId = savedPresetId)
                                                } else {
                                                    schedulesVm.refreshPresets()
                                                }
                                                selectCreatedPresetInSchedule = false
                                                navController.navigateUp()
                                            },
                                            onNavigateToOperationProgress = {
                                                navController.navigate(Screen.OperationProgress.route) { launchSingleTop = true }
                                            },
                                            onNavigateToBackupConfig = { navController.navigate(PresetsRoutes.BackupConfig) },
                                            onNavigateToCustomDirectoriesConfig = { navController.navigate(PresetsRoutes.CustomDirectoriesConfig) },
                                            onNavigateToDeviceDataConfig = { navController.navigate(PresetsRoutes.DeviceDataConfig) },
                                            onNavigateToForgetConfig = { navController.navigate(PresetsRoutes.ForgetConfig) },
                                            onNavigateToCheckConfig = { navController.navigate(PresetsRoutes.CheckConfig) },
                                            onAddScheduleForPreset = if (cameFromScheduleEditor) {
                                                null
                                            } else {
                                                { presetId ->
                                                    schedulesVm.startAddSchedule(preselectedPresetId = presetId)
                                                    navController.navigate(SchedulesRoutes.AddEdit)
                                                }
                                            },
                                            onEditSchedule = if (cameFromScheduleEditor) {
                                                null
                                            } else {
                                                { schedule ->
                                                    schedulesVm.startEditSchedule(schedule)
                                                    navController.navigate(SchedulesRoutes.AddEdit)
                                                }
                                            },
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                                composable(PresetsRoutes.BackupConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(TOP_LEVEL_ROUTE)
                                    }
                                    val vm: PresetsViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = PresetsViewModelFactory(
                                            app,
                                            app.taskPresetRepository,
                                            app.scheduleRepository,
                                            app.repositoriesRepository,
                                            app.appInfoRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.tagRepository
                                        )
                                    )
                                    val state by vm.addEditState.collectAsStateWithLifecycle()
                                    DestinationScaffold(
                                        titleRes = R.string.topbar_backup_config,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() },
                                        actions = {
                                            if (!state.editor.isLoadingApps && state.editor.apps.isNotEmpty()) {
                                                AppSortMenuButton(
                                                    sortOrder = state.editor.appSortOrder,
                                                    onSortOrderChange = vm::setAppSortOrder,
                                                    showSizeSort = false
                                                )
                                            }
                                        }
                                    ) { contentPadding ->
                                        PresetBackupConfigScreen(viewModel = vm, contentPadding = contentPadding)
                                    }
                                }
                                composable(PresetsRoutes.ForgetConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(TOP_LEVEL_ROUTE)
                                    }
                                    val vm: PresetsViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = PresetsViewModelFactory(
                                            app,
                                            app.taskPresetRepository,
                                            app.scheduleRepository,
                                            app.repositoriesRepository,
                                            app.appInfoRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.tagRepository
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.topbar_forget_config,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        PresetForgetConfigScreen(
                                            viewModel = vm,
                                            onOpenDryRun = {
                                                vm.runForgetDryRun()
                                                navController.navigate(PresetsRoutes.ForgetDryRun)
                                            },
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                                composable(PresetsRoutes.ForgetDryRun) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(TOP_LEVEL_ROUTE)
                                    }
                                    val vm: PresetsViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = PresetsViewModelFactory(
                                            app,
                                            app.taskPresetRepository,
                                            app.scheduleRepository,
                                            app.repositoriesRepository,
                                            app.appInfoRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.tagRepository
                                        )
                                    )
                                    val snapshotForgotten by backStackEntry.savedStateHandle
                                        .getStateFlow(SNAPSHOT_FORGOTTEN_RESULT_KEY, false)
                                        .collectAsStateWithLifecycle()
                                    LaunchedEffect(snapshotForgotten) {
                                        if (snapshotForgotten) {
                                            backStackEntry.savedStateHandle.remove<Boolean>(SNAPSHOT_FORGOTTEN_RESULT_KEY)
                                            vm.runForgetDryRun()
                                        }
                                    }
                                    DestinationScaffold(
                                        titleRes = R.string.forget_dry_run_sheet_title,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        PresetForgetDryRunScreen(
                                            viewModel = vm,
                                            snapshotsWithMetadata = homeUiState.snapshotsWithMetadata,
                                            appInfoMap = homeUiState.appInfoMap,
                                            repoTagsByName = homeUiState.repoTagsByName,
                                            onSnapshotClick = { snapshotId ->
                                                navController.navigate("${Screen.SnapshotDetails.route}/$snapshotId")
                                            },
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                                composable(PresetsRoutes.CheckConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(TOP_LEVEL_ROUTE)
                                    }
                                    val vm: PresetsViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = PresetsViewModelFactory(
                                            app,
                                            app.taskPresetRepository,
                                            app.scheduleRepository,
                                            app.repositoriesRepository,
                                            app.appInfoRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.tagRepository
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.topbar_check_config,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        PresetCheckConfigScreen(viewModel = vm, contentPadding = contentPadding)
                                    }
                                }
                                composable(PresetsRoutes.CustomDirectoriesConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(TOP_LEVEL_ROUTE)
                                    }
                                    val vm: PresetsViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = PresetsViewModelFactory(
                                            app,
                                            app.taskPresetRepository,
                                            app.scheduleRepository,
                                            app.repositoriesRepository,
                                            app.appInfoRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.tagRepository
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.title_custom_directories,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        PresetCustomDirectoriesConfigScreen(viewModel = vm, contentPadding = contentPadding)
                                    }
                                }
                                composable(PresetsRoutes.DeviceDataConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(TOP_LEVEL_ROUTE)
                                    }
                                    val vm: PresetsViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = PresetsViewModelFactory(
                                            app,
                                            app.taskPresetRepository,
                                            app.scheduleRepository,
                                            app.repositoriesRepository,
                                            app.appInfoRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.tagRepository
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.title_device_data,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        PresetDeviceDataConfigScreen(viewModel = vm, contentPadding = contentPadding)
                                    }
                                }
                            }
                        navigation(
                            startDestination = SchedulesRoutes.AddEdit,
                            route = Screen.Schedules.route
                        ) {
                                composable(SchedulesRoutes.AddEdit) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(TOP_LEVEL_ROUTE)
                                    }
                                    val vm: SchedulesViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = SchedulesViewModelFactory(
                                            app,
                                            app.scheduleRepository,
                                            app.taskPresetRepository,
                                            app.repositoriesRepository,
                                            app.rootRepository
                                        )
                                    )
                                    val presetsVm: PresetsViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = PresetsViewModelFactory(
                                            app,
                                            app.taskPresetRepository,
                                            app.scheduleRepository,
                                            app.repositoriesRepository,
                                            app.appInfoRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.tagRepository
                                        )
                                    )
                                    val cameFromPresetEditor = remember(backStackEntry) {
                                        navController.previousBackStackEntry?.destination?.route == PresetsRoutes.AddEdit
                                    }
                                    val state by vm.addEditState.collectAsStateWithLifecycle()
                                    DestinationScaffold(
                                        titleRes = if (state.id == null) R.string.topbar_add_schedule else R.string.topbar_edit_schedule,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { vm.onBackPress() },
                                        floatingActionButton = {
                                            ExtendedFloatingActionButton(
                                                onClick = { vm.saveSchedule() },
                                                modifier = Modifier.animateFloatingActionButton(
                                                    visible = !state.isSaving,
                                                    alignment = Alignment.BottomEnd
                                                ),
                                                shape = RoundedCornerShape(20.dp),
                                                icon = { Icon(Icons.Outlined.Check, contentDescription = stringResource(R.string.action_save)) },
                                                text = { Text(stringResource(R.string.action_save)) }
                                            )
                                        }
                                    ) { contentPadding ->
                                        AddEditScheduleScreen(
                                            viewModel = vm,
                                            onNavigateBack = {
                                                if (navController.currentDestination?.route == SchedulesRoutes.AddEdit) {
                                                    navController.navigateUp()
                                                }
                                            },
                                            onCreatePreset = if (cameFromPresetEditor) {
                                                null
                                            } else {
                                                {
                                                    selectCreatedPresetInSchedule = true
                                                    presetsVm.startAddPreset()
                                                    navController.navigate(PresetsRoutes.AddEdit)
                                                }
                                            },
                                            onEditPreset = if (cameFromPresetEditor) {
                                                null
                                            } else {
                                                { preset ->
                                                    selectCreatedPresetInSchedule = false
                                                    presetsVm.startEditPreset(preset)
                                                    navController.navigate(PresetsRoutes.AddEdit)
                                                }
                                            },
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                            }
                            navigation(
                                startDestination = RunTasksRoutes.Main,
                                route = Screen.RunTasks.route
                            ) {
                                composable(RunTasksRoutes.Main) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(Screen.RunTasks.route)
                                    }
                                    val vm: RunTasksViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RunTasksViewModelFactory(
                                            app,
                                            app.rootRepository,
                                            app.repositoriesRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.taskPresetRepository,
                                            app.tagRepository
                                        )
                                    )
                                    val uiState by vm.uiState.collectAsStateWithLifecycle()
                                    DestinationScaffold(
                                        titleRes = R.string.topbar_tasks,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() },
                                        floatingActionButton = {
                                            ExtendedFloatingActionButton(
                                                onClick = { vm.run() },
                                                modifier = Modifier.animateFloatingActionButton(
                                                    visible = !uiState.isRunning,
                                                    alignment = Alignment.BottomEnd
                                                ),
                                                shape = RoundedCornerShape(20.dp),
                                                icon = { Icon(Icons.Outlined.PlayArrow, contentDescription = stringResource(R.string.fab_run_tasks)) },
                                                text = { Text(stringResource(R.string.fab_run_tasks)) }
                                            )
                                        }
                                    ) { contentPadding ->
                                        RunTasksScreen(
                                            viewModel = vm,
                                            onNavigateToOperationProgress = {
                                                navController.navigate(Screen.OperationProgress.route) { launchSingleTop = true }
                                            },
                                            onNavigateToBackupConfig = { navController.navigate(RunTasksRoutes.BackupConfig) },
                                            onNavigateToCustomDirectoriesConfig = { navController.navigate(RunTasksRoutes.CustomDirectoriesConfig) },
                                            onNavigateToDeviceDataConfig = { navController.navigate(RunTasksRoutes.DeviceDataConfig) },
                                            onNavigateToForgetConfig = { navController.navigate(RunTasksRoutes.ForgetConfig) },
                                            onNavigateToCheckConfig = { navController.navigate(RunTasksRoutes.CheckConfig) },
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                                composable(RunTasksRoutes.BackupConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(Screen.RunTasks.route)
                                    }
                                    val vm: RunTasksViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RunTasksViewModelFactory(
                                            app,
                                            app.rootRepository,
                                            app.repositoriesRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.taskPresetRepository,
                                            app.tagRepository
                                        )
                                    )
                                    val uiState by vm.uiState.collectAsStateWithLifecycle()
                                    val hasRoot by vm.hasRoot.collectAsStateWithLifecycle()
                                    DestinationScaffold(
                                        titleRes = R.string.topbar_backup_config,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() },
                                        actions = {
                                            if (hasRoot && !uiState.editor.isLoadingApps && uiState.editor.apps.isNotEmpty()) {
                                                AppSortMenuButton(
                                                    sortOrder = uiState.editor.appSortOrder,
                                                    onSortOrderChange = vm::setAppSortOrder,
                                                    showSizeSort = false
                                                )
                                            }
                                        }
                                    ) { contentPadding ->
                                        BackupConfigScreen(viewModel = vm, contentPadding = contentPadding)
                                    }
                                }
                                composable(RunTasksRoutes.CustomDirectoriesConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(Screen.RunTasks.route)
                                    }
                                    val vm: RunTasksViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RunTasksViewModelFactory(
                                            app,
                                            app.rootRepository,
                                            app.repositoriesRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.taskPresetRepository,
                                            app.tagRepository
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.title_custom_directories,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        CustomDirectoriesConfigScreen(viewModel = vm, contentPadding = contentPadding)
                                    }
                                }
                                composable(RunTasksRoutes.DeviceDataConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(Screen.RunTasks.route)
                                    }
                                    val vm: RunTasksViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RunTasksViewModelFactory(
                                            app,
                                            app.rootRepository,
                                            app.repositoriesRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.taskPresetRepository,
                                            app.tagRepository
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.title_device_data,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        DeviceDataConfigScreen(viewModel = vm, contentPadding = contentPadding)
                                    }
                                }
                                composable(RunTasksRoutes.ForgetConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(Screen.RunTasks.route)
                                    }
                                    val vm: RunTasksViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RunTasksViewModelFactory(
                                            app,
                                            app.rootRepository,
                                            app.repositoriesRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.taskPresetRepository,
                                            app.tagRepository
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.topbar_forget_config,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        ForgetConfigScreen(
                                            viewModel = vm,
                                            onOpenDryRun = {
                                                vm.runForgetDryRun()
                                                navController.navigate(RunTasksRoutes.ForgetDryRun)
                                            },
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                                composable(RunTasksRoutes.ForgetDryRun) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(Screen.RunTasks.route)
                                    }
                                    val vm: RunTasksViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RunTasksViewModelFactory(
                                            app,
                                            app.rootRepository,
                                            app.repositoriesRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.taskPresetRepository,
                                            app.tagRepository
                                        )
                                    )
                                    val snapshotForgotten by backStackEntry.savedStateHandle
                                        .getStateFlow(SNAPSHOT_FORGOTTEN_RESULT_KEY, false)
                                        .collectAsStateWithLifecycle()
                                    LaunchedEffect(snapshotForgotten) {
                                        if (snapshotForgotten) {
                                            backStackEntry.savedStateHandle.remove<Boolean>(SNAPSHOT_FORGOTTEN_RESULT_KEY)
                                            vm.runForgetDryRun()
                                        }
                                    }
                                    DestinationScaffold(
                                        titleRes = R.string.forget_dry_run_sheet_title,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        ForgetDryRunScreen(
                                            viewModel = vm,
                                            snapshotsWithMetadata = homeUiState.snapshotsWithMetadata,
                                            appInfoMap = homeUiState.appInfoMap,
                                            repoTagsByName = homeUiState.repoTagsByName,
                                            onSnapshotClick = { snapshotId ->
                                                navController.navigate("${Screen.SnapshotDetails.route}/$snapshotId")
                                            },
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                                composable(RunTasksRoutes.CheckConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry(Screen.RunTasks.route)
                                    }
                                    val vm: RunTasksViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RunTasksViewModelFactory(
                                            app,
                                            app.rootRepository,
                                            app.repositoriesRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            app.taskPresetRepository,
                                            app.tagRepository
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.topbar_check_config,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        CheckConfigScreen(viewModel = vm, contentPadding = contentPadding)
                                    }
                                }
                            }
                            composable(
                                route = "${Screen.SnapshotDetails.route}/{snapshotId}",
                                arguments = listOf(navArgument("snapshotId") { type = NavType.StringType })
                            ) { backStackEntry ->
                                val snapshotId = backStackEntry.arguments?.getString("snapshotId")
                                DestinationScaffold(
                                    titleRes = R.string.topbar_snapshot_details,
                                    isTopLevel = false,
                                    isExiting = transition.targetState == EnterExitState.PostExit,
                                    onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() },
                                    floatingActionButton = {
                                        ExtendedFloatingActionButton(
                                            text = { Text(stringResource(R.string.fab_restore)) },
                                            icon = { Icon(Icons.Outlined.Restore, contentDescription = stringResource(R.string.topbar_restore_snapshot)) },
                                            shape = RoundedCornerShape(20.dp),
                                            onClick = { navController.navigate("${Screen.Restore.route}/$snapshotId") }
                                        )
                                    }
                                ) { contentPadding ->
                                    SnapshotDetailsScreen(
                                        navController = navController,
                                        snapshotId = snapshotId,
                                        contentPadding = contentPadding
                                    )
                                }
                            }
                            navigation(
                                startDestination = "${Screen.Restore.route}/{snapshotId}",
                                route = "restore_graph/{snapshotId}",
                                arguments = listOf(navArgument("snapshotId") { type = NavType.StringType })
                            ) {
                                composable(
                                    route = "${Screen.Restore.route}/{snapshotId}",
                                    arguments = listOf(navArgument("snapshotId") { type = NavType.StringType })
                                ) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry("restore_graph/{snapshotId}")
                                    }
                                    val snapshotId = parentEntry.arguments?.getString("snapshotId") ?: ""
                                    val viewModel: RestoreViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RestoreViewModelFactory(
                                            app,
                                            app.repositoriesRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.metadataRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            snapshotId
                                        )
                                    )
                                    val isRestoring by viewModel.isRestoring.collectAsStateWithLifecycle()
                                    DestinationScaffold(
                                        titleRes = R.string.topbar_restore_snapshot,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() },
                                        floatingActionButton = {
                                            ExtendedFloatingActionButton(
                                                onClick = { viewModel.startRestore() },
                                                modifier = Modifier.animateFloatingActionButton(
                                                    visible = !isRestoring,
                                                    alignment = Alignment.BottomEnd
                                                ),
                                                shape = RoundedCornerShape(20.dp),
                                                icon = { Icon(Icons.Outlined.Restore, contentDescription = stringResource(R.string.fab_start_restore)) },
                                                text = { Text(stringResource(R.string.fab_start_restore)) }
                                            )
                                        }
                                    ) { contentPadding ->
                                        RestoreScreen(
                                            viewModel = viewModel,
                                            onNavigateToOperationProgress = { navController.navigate(Screen.OperationProgress.route) { launchSingleTop = true } },
                                            onNavigateToAppsConfig = { navController.navigate(io.github.hddq.restoid.ui.restore.RestoreRoutes.AppsConfig) },
                                            onNavigateToCustomDirectoriesConfig = { navController.navigate(io.github.hddq.restoid.ui.restore.RestoreRoutes.CustomDirectoriesConfig) },
                                            onNavigateToDeviceDataConfig = { navController.navigate(io.github.hddq.restoid.ui.restore.RestoreRoutes.DeviceDataConfig) },
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                                composable(io.github.hddq.restoid.ui.restore.RestoreRoutes.AppsConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry("restore_graph/{snapshotId}")
                                    }
                                    val snapshotId = parentEntry.arguments?.getString("snapshotId") ?: ""
                                    val vm: RestoreViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RestoreViewModelFactory(
                                            app,
                                            app.repositoriesRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.metadataRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            snapshotId
                                        )
                                    )
                                    val hasRoot by vm.hasRoot.collectAsStateWithLifecycle()
                                    val isLoading by vm.isLoading.collectAsStateWithLifecycle()
                                    val backupDetails by vm.backupDetails.collectAsStateWithLifecycle()
                                    val sortOrder by vm.sortOrder.collectAsStateWithLifecycle()
                                    DestinationScaffold(
                                        titleRes = R.string.apps_to_restore_title,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() },
                                        actions = {
                                            if (hasRoot && !isLoading && backupDetails.isNotEmpty()) {
                                                AppSortMenuButton(
                                                    sortOrder = sortOrder,
                                                    onSortOrderChange = vm::setSortOrder
                                                )
                                            }
                                        }
                                    ) { contentPadding ->
                                        io.github.hddq.restoid.ui.screens.RestoreAppsConfigScreen(
                                            viewModel = vm,
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                                composable(io.github.hddq.restoid.ui.restore.RestoreRoutes.CustomDirectoriesConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry("restore_graph/{snapshotId}")
                                    }
                                    val snapshotId = parentEntry.arguments?.getString("snapshotId") ?: ""
                                    val vm: RestoreViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RestoreViewModelFactory(
                                            app,
                                            app.repositoriesRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.metadataRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            snapshotId
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.title_custom_directories,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        io.github.hddq.restoid.ui.screens.RestoreCustomDirectoriesConfigScreen(
                                            viewModel = vm,
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                                composable(io.github.hddq.restoid.ui.restore.RestoreRoutes.DeviceDataConfig) { backStackEntry ->
                                    val parentEntry = remember(backStackEntry) {
                                        navController.getBackStackEntry("restore_graph/{snapshotId}")
                                    }
                                    val snapshotId = parentEntry.arguments?.getString("snapshotId") ?: ""
                                    val vm: RestoreViewModel = viewModel(
                                        viewModelStoreOwner = parentEntry,
                                        factory = RestoreViewModelFactory(
                                            app,
                                            app.repositoriesRepository,
                                            app.rootRepository,
                                            app.resticBinaryManager,
                                            app.resticRepository,
                                            app.appInfoRepository,
                                            app.metadataRepository,
                                            app.preferencesRepository,
                                            app.operationWorkRepository,
                                            snapshotId
                                        )
                                    )
                                    DestinationScaffold(
                                        titleRes = R.string.title_device_data,
                                        isTopLevel = false,
                                        isExiting = transition.targetState == EnterExitState.PostExit,
                                        onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                    ) { contentPadding ->
                                        io.github.hddq.restoid.ui.screens.RestoreDeviceDataConfigScreen(
                                            viewModel = vm,
                                            contentPadding = contentPadding
                                        )
                                    }
                                }
                            }
                            composable(Screen.Licenses.route) {
                                DestinationScaffold(
                                    titleRes = R.string.topbar_open_source_licenses,
                                    isTopLevel = false,
                                    isExiting = transition.targetState == EnterExitState.PostExit,
                                    onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                ) { contentPadding ->
                                    LicensesScreen(
                                        onNavigateUp = { navController.navigateUp() },
                                        contentPadding = contentPadding
                                    )
                                }
                            }
                            composable(Screen.OperationProgress.route) {
                                DestinationScaffold(
                                    titleRes = R.string.topbar_operation_progress,
                                    isTopLevel = false,
                                    isExiting = transition.targetState == EnterExitState.PostExit,
                                    onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                ) { contentPadding ->
                                    OperationProgressScreen(
                                        onNavigateUp = { navController.navigateUp() },
                                        contentPadding = contentPadding
                                    )
                                }
                            }
                            composable(
                                route = "${Screen.OperationLogs.route}?logId={logId}",
                                arguments = listOf(
                                    navArgument("logId") {
                                        type = NavType.StringType
                                        nullable = true
                                        defaultValue = null
                                    }
                                )
                            ) { backStackEntry ->
                                val initialLogId = backStackEntry.arguments?.getString("logId")
                                val viewModel: OperationLogsViewModel = viewModel(
                                    factory = OperationLogsViewModelFactory(app.operationLogRepository)
                                )
                                DestinationScaffold(
                                    titleRes = R.string.screen_operation_logs,
                                    isTopLevel = false,
                                    isExiting = transition.targetState == EnterExitState.PostExit,
                                    onBack = { this@MainActivity.onBackPressedDispatcher.onBackPressed() }
                                ) { contentPadding ->
                                    OperationLogsScreen(
                                        viewModel = viewModel,
                                        initialSelectedLogId = initialLogId,
                                        onNavigateUp = { navController.navigateUp() },
                                        contentPadding = contentPadding
                                    )
                                }
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showBottomBar && !useNavigationRail,
                            modifier = Modifier.align(Alignment.BottomCenter),
                            enter = slideInVertically(
                                animationSpec = bottomBarEnterSpatialSpec,
                                initialOffsetY = { it }
                            ) + fadeIn(animationSpec = bottomBarEnterEffectsSpec),
                            exit = slideOutVertically(
                                animationSpec = bottomBarExitSpatialSpec,
                                targetOffsetY = { it }
                            ) + fadeOut(animationSpec = bottomBarExitEffectsSpec)
                        ) {
                            RestoidShortNavigationBar(
                                layout = navigationLayout,
                                selectedScreen = selectedTopLevelScreen,
                                interactionEnabled = showBottomBar && !useNavigationRail,
                                onSelectScreen = selectTopLevelTab
                            )
                        }
                        }
                    }
                }
            }
        }
    }
}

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
private fun rememberAdaptiveNavigationLayout(): AdaptiveNavigationLayout {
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
private fun RestoidNavigationRail(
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

@Composable
internal fun DestinationScaffold(
    titleRes: Int,
    isTopLevel: Boolean,
    reserveBottomNavSpace: Boolean = false,
    isHome: Boolean = false,
    isExiting: Boolean = false,
    titleOverride: String? = null,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    val appBarActions = remember { mutableStateOf<(@Composable RowScope.() -> Unit)?>(null) }
    CompositionLocalProvider(LocalAppBarActions provides appBarActions) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .blockPointerInput(isExiting),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    title = {
                        Text(
                            text = titleOverride ?: stringResource(titleRes),
                            style = if (isTopLevel) {
                                MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
                            } else {
                                MaterialTheme.typography.titleLarge
                            },
                            color = if (isHome) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    },
                    navigationIcon = {
                        if (!isTopLevel) {
                            FilledTonalIconButton(
                                onClick = onBack,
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
                    },
                    actions = {
                        actions()
                        if (!isTopLevel) {
                            appBarActions.value?.invoke(this)
                        }
                    }
                )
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

private fun Modifier.blockPointerInput(blocked: Boolean): Modifier =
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

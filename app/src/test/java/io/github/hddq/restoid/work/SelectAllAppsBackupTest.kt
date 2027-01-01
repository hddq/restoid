package io.github.hddq.restoid.work

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import io.github.hddq.restoid.data.CommandResult
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.ui.shared.BackupTypes
import io.github.hddq.restoid.ui.shared.TaskConfigEditorState
import io.github.hddq.restoid.ui.shared.hasTaskConfigChanges
import io.github.hddq.restoid.ui.shared.resolveEditorAppBackupTypes
import io.github.hddq.restoid.ui.shared.toRunTasksConfig
import io.github.hddq.restoid.ui.shared.toUiModel
import io.github.hddq.restoid.ui.shared.withAppliedRunTasksConfig
import io.github.hddq.restoid.util.shellQuote
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectAllAppsBackupTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun testApp(
        packageName: String,
        name: String = packageName,
        isSelected: Boolean = true
    ): AppInfo {
        val dummyDrawable = object : Drawable() {
            override fun draw(canvas: Canvas) {}
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.UNKNOWN
        }
        return AppInfo(
            name = name,
            packageName = packageName,
            versionName = "1.0",
            versionCode = 1L,
            icon = dummyDrawable,
            apkPaths = emptyList(),
            isSelected = isSelected,
            firstInstallTime = 0L
        )
    }

    @Test
    fun runTasksConfig_serializesSelectAllAndExcludedPackages() {
        val config = RunTasksConfig(
            backupEnabled = true,
            selectAllApps = true,
            excludedPackageNames = listOf("com.big.game", "com.temp.app")
        )

        val decoded = json.decodeFromString<RunTasksConfig>(json.encodeToString(config))

        assertTrue(decoded.selectAllApps)
        assertEquals(listOf("com.big.game", "com.temp.app"), decoded.excludedPackageNames)
        assertTrue(decoded.selectedPackageNames.isEmpty())
    }

    @Test
    fun legacyJson_defaultsSelectAllAppsToFalseAndExcludedToEmpty() {
        val legacyConfigJson = """
            {
                "backupEnabled": true,
                "backupTypes": {},
                "selectedPackageNames": ["com.example.a"]
            }
        """.trimIndent()
        val decodedConfig = json.decodeFromString<RunTasksConfig>(legacyConfigJson)
        assertFalse(decodedConfig.selectAllApps)
        assertTrue(decodedConfig.excludedPackageNames.isEmpty())
        assertEquals(listOf("com.example.a"), decodedConfig.selectedPackageNames)

        val legacyBackupRequestJson = """
            {
                "repositoryKey": "local:/repo",
                "backupTypes": {},
                "selectedPackageNames": ["com.example.a"]
            }
        """.trimIndent()
        val decodedBackupRequest = json.decodeFromString<BackupWorkRequest>(legacyBackupRequestJson)
        assertFalse(decodedBackupRequest.selectAllApps)
        assertTrue(decodedBackupRequest.excludedPackageNames.isEmpty())

        val legacyRunTasksRequestJson = """
            {
                "repositoryKey": "local:/repo",
                "backupEnabled": true,
                "backupTypes": {},
                "selectedPackageNames": ["com.example.a"],
                "unlockRepo": false,
                "forgetSnapshots": false,
                "pruneRepo": false,
                "checkRepo": false,
                "readData": false,
                "keepLast": 0,
                "keepDaily": 0,
                "keepWeekly": 0,
                "keepMonthly": 0
            }
        """.trimIndent()
        val decodedRunTasksRequest = json.decodeFromString<RunTasksWorkRequest>(legacyRunTasksRequestJson)
        assertFalse(decodedRunTasksRequest.selectAllApps)
        assertTrue(decodedRunTasksRequest.excludedPackageNames.isEmpty())
    }

    @Test
    fun toWorkRequest_propagatesSelectAllAndExclusionsWhenBackupEnabled() {
        val config = RunTasksConfig(
            backupEnabled = true,
            selectAllApps = true,
            selectedPackageNames = listOf("com.stale.pkg"),
            excludedPackageNames = listOf("com.big.game", "com.big.game")
        )

        val enabled = config.toWorkRequest(repositoryKey = "local:/repo")
        assertTrue(enabled.backupEnabled)
        assertTrue(enabled.selectAllApps)
        assertTrue(enabled.selectedPackageNames.isEmpty())
        assertEquals(listOf("com.big.game"), enabled.excludedPackageNames)

        val disabled = config.copy(backupEnabled = false).toWorkRequest(repositoryKey = "local:/repo")
        assertFalse(disabled.backupEnabled)
        assertFalse(disabled.selectAllApps)
        assertTrue(disabled.selectedPackageNames.isEmpty())
        assertTrue(disabled.excludedPackageNames.isEmpty())
    }

    @Test
    fun resolveBackupTargetApps_includesNewlyInstalledAndFiltersExcludedWhenSelectAll() = runBlocking {
        val installed = listOf(
            testApp("com.existing.a"),
            testApp("com.big.game"),
            testApp("com.newly.installed")
        )
        val request = BackupWorkRequest(
            repositoryKey = "local:/repo",
            backupTypes = BackupTypeSelection(),
            selectedPackageNames = emptyList(),
            selectAllApps = true,
            excludedPackageNames = listOf("com.big.game")
        )

        val resolved = resolveBackupTargetApps(
            request = request,
            getInstalledUserApps = { installed },
            getAppInfoForPackages = { error("Should not query explicit package list when selectAllApps is true") }
        )

        assertEquals(
            listOf("com.existing.a", "com.newly.installed"),
            resolved.map { it.packageName }
        )
    }

    @Test
    fun resolveBackupTargetApps_usesExplicitPackageListWhenSelectAllDisabled() = runBlocking {
        val existingA = testApp("com.existing.a")
        val request = BackupWorkRequest(
            repositoryKey = "local:/repo",
            backupTypes = BackupTypeSelection(),
            selectedPackageNames = listOf("com.existing.a"),
            selectAllApps = false,
            excludedPackageNames = listOf("com.existing.a")
        )

        val resolved = resolveBackupTargetApps(
            request = request,
            getInstalledUserApps = { error("Should not query all installed apps when selectAllApps is false") },
            getAppInfoForPackages = { pkgs -> if (pkgs == listOf("com.existing.a")) listOf(existingA) else emptyList() }
        )

        assertEquals(listOf("com.existing.a"), resolved.map { it.packageName })
    }

    @Test
    fun notInstalledTargetPackages_listsSelectedPackagesThatWereNotResolved() = runBlocking {
        val request = BackupWorkRequest(
            repositoryKey = "local:/repo",
            backupTypes = BackupTypeSelection(),
            selectedPackageNames = listOf("com.existing.a", "com.gone.user"),
            selectAllApps = false,
            excludedPackageNames = emptyList(),
            selectedSystemPackageNames = listOf("com.gone.system")
        )
        val resolved = resolveBackupTargetApps(
            request = request,
            getInstalledUserApps = { error("Should not query all installed apps when selectAllApps is false") },
            getAppInfoForPackages = { pkgs -> pkgs.filter { it == "com.existing.a" }.map { testApp(it) } }
        )

        assertEquals(listOf("com.gone.user", "com.gone.system"), notInstalledTargetPackages(request, resolved))
    }

    @Test
    fun editorStateToRunTasksConfig_savesExclusionsAndPerAppOverridesWhenSelectAllEnabled() {
        val defaultTypes = BackupTypes()
        val customTypes = BackupTypes(obb = true, externalData = true)
        val state = TaskConfigEditorState(
            backupEnabled = true,
            selectAllApps = true,
            excludedPackageNames = setOf("com.big.game", "com.uninstalled.excluded"),
            apps = listOf(
                testApp("com.normal.app", isSelected = true),
                testApp("com.custom.app", isSelected = true),
                testApp("com.big.game", isSelected = false)
            ),
            backupTypes = defaultTypes,
            appBackupTypes = mapOf(
                "com.normal.app" to defaultTypes,
                "com.custom.app" to customTypes,
                "com.big.game" to customTypes
            )
        )

        val config = state.toRunTasksConfig()

        assertTrue(config.selectAllApps)
        assertTrue(config.selectedPackageNames.isEmpty())
        assertEquals(listOf("com.big.game", "com.uninstalled.excluded"), config.excludedPackageNames)
        assertEquals(mapOf("com.custom.app" to customTypes.toSelection()), config.appBackupTypes)
    }

    @Test
    fun withAppliedRunTasksConfig_selectsNewAppsAndExcludesBlacklistedWhenSelectAllEnabled() {
        val customTypes = BackupTypeSelection(externalData = true)
        val config = RunTasksConfig(
            backupEnabled = true,
            selectAllApps = true,
            excludedPackageNames = listOf("com.big.game"),
            appBackupTypes = mapOf("com.custom.app" to customTypes)
        )
        val currentApps = listOf(
            testApp("com.custom.app", isSelected = false),
            testApp("com.big.game", isSelected = true),
            testApp("com.newly.installed", isSelected = false)
        )

        val updated = TaskConfigEditorState(selectAllApps = false)
            .withAppliedRunTasksConfig(config, existingApps = currentApps)

        assertTrue(updated.selectAllApps)
        assertEquals(setOf("com.big.game"), updated.excludedPackageNames)
        assertEquals(
            mapOf(
                "com.big.game" to false,
                "com.custom.app" to true,
                "com.newly.installed" to true
            ),
            updated.apps.associate { it.packageName to it.isSelected }
        )
        assertEquals(customTypes.toUiModel(), updated.appBackupTypes["com.custom.app"])
        assertEquals(config.backupTypes.toUiModel(), updated.appBackupTypes["com.newly.installed"])
    }

    @Test
    fun withAppliedRunTasksConfig_leavesNewAppsUnselectedWhenSelectAllDisabled() {
        val config = RunTasksConfig(
            backupEnabled = true,
            selectAllApps = false,
            selectedPackageNames = listOf("com.existing.a")
        )
        val currentApps = listOf(
            testApp("com.existing.a", isSelected = false),
            testApp("com.newly.installed", isSelected = true)
        )

        val updated = TaskConfigEditorState(selectAllApps = true)
            .withAppliedRunTasksConfig(config, existingApps = currentApps)

        assertFalse(updated.selectAllApps)
        assertTrue(updated.excludedPackageNames.isEmpty())
        assertEquals(
            mapOf(
                "com.existing.a" to true,
                "com.newly.installed" to false
            ),
            updated.apps.associate { it.packageName to it.isSelected }
        )
    }

    @Test
    fun hasTaskConfigChanges_detectsSelectAllAppsAndExclusions() {
        val initial = TaskConfigEditorState(
            selectAllApps = true,
            excludedPackageNames = setOf("com.big.game")
        )
        val unchanged = initial.copy(excludedPackageNames = setOf("com.big.game"))
        val changedMode = initial.copy(selectAllApps = false, excludedPackageNames = emptySet())
        val changedExcluded = initial.copy(excludedPackageNames = setOf("com.big.game", "com.other"))

        assertFalse(hasTaskConfigChanges(unchanged, initial))
        assertTrue(hasTaskConfigChanges(changedMode, initial))
        assertTrue(hasTaskConfigChanges(changedExcluded, initial))
    }

    @Test
    fun uninstalledNonExcludedOverride_survivesApplyReloadSaveAndReinstall() {
        val defaultTypes = BackupTypes()
        val apkOnlySelection = BackupTypeSelection(
            apk = true,
            data = false,
            deviceProtectedData = false,
            externalData = false,
            obb = false,
            media = false,
            permissions = false,
            specialAccess = false,
            accessibility = false
        )
        val apkOnlyUi = apkOnlySelection.toUiModel()

        // Saved preset with an override for com.temp.uninstalled and an exclusion for com.big.game
        val savedConfig = RunTasksConfig(
            backupEnabled = true,
            backupTypes = defaultTypes.toSelection(),
            selectAllApps = true,
            excludedPackageNames = listOf("com.big.game"),
            appBackupTypes = mapOf(
                "com.temp.uninstalled" to apkOnlySelection,
                "com.big.game" to apkOnlySelection
            )
        )

        // 1. Apply config while com.temp.uninstalled is not installed
        val installedWithoutTemp = listOf(testApp("com.other.app"))
        val applied = TaskConfigEditorState()
            .withAppliedRunTasksConfig(savedConfig, existingApps = installedWithoutTemp)

        assertEquals(apkOnlyUi, applied.appBackupTypes["com.temp.uninstalled"])
        assertFalse("com.big.game" in applied.appBackupTypes)

        // 2. Reload installed apps while com.temp.uninstalled is still uninstalled
        val afterReloadTypes = resolveEditorAppBackupTypes(
            apps = installedWithoutTemp,
            defaultBackupTypes = defaultTypes,
            existingBackupTypes = applied.appBackupTypes,
            excludedPackageNames = applied.excludedPackageNames
        )
        assertEquals(apkOnlyUi, afterReloadTypes["com.temp.uninstalled"])

        // 3. Save an unrelated edit while com.temp.uninstalled is still uninstalled
        val reSaved = applied.copy(
            appBackupTypes = afterReloadTypes,
            maintenance = applied.maintenance.copy(checkRepo = true)
        ).toRunTasksConfig()
        assertEquals(mapOf("com.temp.uninstalled" to apkOnlySelection), reSaved.appBackupTypes)

        // 4. Reinstall com.temp.uninstalled and apply/reload: override is restored
        val installedAfterReinstall = listOf(
            testApp("com.other.app"),
            testApp("com.temp.uninstalled")
        )
        val afterReinstall = TaskConfigEditorState()
            .withAppliedRunTasksConfig(reSaved, existingApps = installedAfterReinstall)
        assertEquals(apkOnlyUi, afterReinstall.appBackupTypes["com.temp.uninstalled"])
        assertEquals(defaultTypes, afterReinstall.appBackupTypes["com.other.app"])
    }

    @Test
    fun systemApps_toWorkRequestForcesApkSsaidAndSoftwareKeysFalse() {
        val config = RunTasksConfig(
            backupEnabled = false,
            systemAppsBackupEnabled = true,
            selectedSystemPackageNames = listOf("com.android.launcher3", "com.android.launcher3"),
            systemAppsBackupTypes = BackupTypeSelection(apk = true, data = true, ssaid = true, softwareKeys = true),
            systemAppBackupTypes = mapOf(
                "com.android.launcher3" to BackupTypeSelection(apk = true, data = true, ssaid = true, softwareKeys = true)
            )
        )

        val request = config.toWorkRequest(repositoryKey = "local:/repo")

        assertTrue(request.backupEnabled)
        assertEquals(listOf("com.android.launcher3"), request.selectedSystemPackageNames)
        assertFalse(request.systemAppsBackupTypes.apk)
        assertFalse(request.systemAppsBackupTypes.ssaid)
        assertFalse(request.systemAppsBackupTypes.softwareKeys)
        assertTrue(request.systemAppsBackupTypes.data)
        val launcherTypes = request.systemAppBackupTypes.getValue("com.android.launcher3")
        assertFalse(launcherTypes.apk)
        assertFalse(launcherTypes.ssaid)
        assertFalse(launcherTypes.softwareKeys)
        assertTrue(launcherTypes.data)
    }

    @Test
    fun resolveBackupTargetApps_combinesUserAppsAndSystemAppsAndEnforcesNoApk() = runBlocking {
        val userApp = testApp("com.example.user")
        val systemApp = testApp("com.android.launcher3")
        val request = BackupWorkRequest(
            repositoryKey = "local:/repo",
            backupTypes = BackupTypeSelection(apk = true, data = true),
            selectedPackageNames = listOf("com.example.user"),
            selectedSystemPackageNames = listOf("com.android.launcher3"),
            systemAppsBackupTypes = BackupTypeSelection(apk = true, data = true)
        )

        val resolved = resolveBackupTargetApps(
            request = request,
            getInstalledUserApps = { emptyList() },
            getAppInfoForPackages = { pkgs ->
                pkgs.mapNotNull { pkg ->
                    when (pkg) {
                        "com.example.user" -> userApp
                        "com.android.launcher3" -> systemApp
                        else -> null
                    }
                }
            }
        )

        assertEquals(listOf("com.example.user", "com.android.launcher3"), resolved.map { it.packageName })
        assertFalse(resolved[0].isSystemApp)
        assertTrue(resolved[1].isSystemApp)
        assertTrue(request.effectiveBackupTypesFor(resolved[0]).apk)
        assertFalse(request.effectiveBackupTypesFor(resolved[1]).apk)
        assertTrue(request.effectiveBackupTypesFor(resolved[1]).data)
    }

    @Test
    fun systemApps_pendingSelectionPreservedBeforeSystemAppsLoaded() {
        val config = RunTasksConfig(
            systemAppsBackupEnabled = true,
            selectedSystemPackageNames = listOf("com.android.deskclock"),
            systemAppsBackupTypes = BackupTypeSelection(apk = false, data = true)
        )

        val state = TaskConfigEditorState().withAppliedRunTasksConfig(config, existingApps = emptyList())
        assertFalse(state.hasLoadedSystemApps)
        assertTrue(state.systemAppsBackupEnabled)

        val roundTripped = state.toRunTasksConfig()
        assertTrue(roundTripped.systemAppsBackupEnabled)
        assertEquals(listOf("com.android.deskclock"), roundTripped.selectedSystemPackageNames)
        assertFalse(roundTripped.systemAppsBackupTypes.apk)
    }

    @Test
    fun systemApps_overridesPreservedWhenUnloadedFromDiscoveryList() {
        val nonLaunchableOverride = BackupTypeSelection(
            apk = false,
            data = false,
            deviceProtectedData = true,
            ssaid = false,
            softwareKeys = false
        )
        val config = RunTasksConfig(
            systemAppsBackupEnabled = true,
            selectedSystemPackageNames = listOf("com.android.hidden.service"),
            systemAppsBackupTypes = BackupTypeSelection(apk = false, data = true),
            systemAppBackupTypes = mapOf("com.android.hidden.service" to nonLaunchableOverride)
        )

        // Simulate launchable-only system apps already loaded without com.android.hidden.service
        val loadedState = TaskConfigEditorState(
            systemApps = listOf(testApp("com.android.launcher3", isSelected = false).copy(isSystemApp = true)),
            hasLoadedSystemApps = true
        )
        val applied = loadedState.withAppliedRunTasksConfig(config, existingApps = emptyList())
        val saved = applied.toRunTasksConfig()

        assertEquals(listOf("com.android.hidden.service"), saved.selectedSystemPackageNames)
        assertEquals(nonLaunchableOverride, saved.systemAppBackupTypes["com.android.hidden.service"])
    }

    @Test
    fun resolveBackupTargetApps_reusesPreloadedPackageNamesAndFiltersExcludedBeforeLoadingInfo() = runBlocking {
        val loadedPackages = mutableListOf<String>()
        val request = BackupWorkRequest(
            repositoryKey = "local:/repo",
            backupTypes = BackupTypeSelection(),
            selectedPackageNames = emptyList(),
            selectAllApps = true,
            excludedPackageNames = listOf("com.big.game")
        )

        val resolved = resolveBackupTargetApps(
            request = request,
            getInstalledUserApps = { error("Should not re-query installed user apps when package names are preloaded") },
            getAppInfoForPackages = { pkgs ->
                loadedPackages.addAll(pkgs)
                pkgs.map { pkg ->
                    testApp(
                        packageName = pkg,
                        name = if (pkg == "com.zebra") "Zebra" else "Alpha"
                    )
                }
            },
            installedUserPackageNames = listOf("com.zebra", "com.big.game", "com.alpha")
        )

        assertEquals(listOf("com.zebra", "com.alpha"), loadedPackages)
        assertEquals(listOf("com.alpha", "com.zebra"), resolved.map { it.packageName })
    }

    @Test
    fun probePathsBatch_batchesAndParsesDirectoriesFilesMissingAndSpecialChars() {
        val paths = listOf(
            "/data/user/0/com.a",
            "/storage/emulated/0/My Folder/it's a file.txt",
            "/data/user_de/0/com.missing",
            "/data/user/0/com.a" // duplicate should be probed once
        )
        val commandsRun = mutableListOf<String>()
        val results = probePathsBatch(
            paths = paths,
            runShell = { cmd ->
                commandsRun.add(cmd)
                CommandResult(
                    code = 0,
                    out = listOf("0 d", "1 e"),
                    err = emptyList()
                )
            }
        )

        assertEquals(1, commandsRun.size)
        assertTrue(commandsRun[0].contains("'/storage/emulated/0/My Folder/it'\"'\"'s a file.txt'"))
        assertEquals(ProbedPathState.DIRECTORY, results["/data/user/0/com.a"])
        assertEquals(ProbedPathState.EXISTS, results["/storage/emulated/0/My Folder/it's a file.txt"])
        assertEquals(ProbedPathState.MISSING, results["/data/user_de/0/com.missing"])
    }

    @Test
    fun probePathsBatch_fallsBackToPerPathChecksWhenBatchCommandFails() {
        val paths = listOf("/exists/dir", "/exists/file", "/missing")
        val commandsRun = mutableListOf<String>()
        val results = probePathsBatch(
            paths = paths,
            runShell = { cmd ->
                commandsRun.add(cmd)
                when {
                    cmd.startsWith("i=0;") -> CommandResult(code = 1, out = emptyList(), err = listOf("error"))
                    cmd == "[ -d '/exists/dir' ]" -> CommandResult(code = 0, out = emptyList(), err = emptyList())
                    cmd == "[ -e '/exists/file' ]" -> CommandResult(code = 0, out = emptyList(), err = emptyList())
                    else -> CommandResult(code = 1, out = emptyList(), err = emptyList())
                }
            }
        )

        assertEquals(ProbedPathState.DIRECTORY, results["/exists/dir"])
        assertEquals(ProbedPathState.EXISTS, results["/exists/file"])
        assertEquals(ProbedPathState.MISSING, results["/missing"])
        assertTrue(commandsRun.size > 1)
    }

    @Test
    fun chunkPathsForShellProbe_respectsCountAndActualGeneratedCommandCharLimits() {
        val paths = (1..5).map { "/some/long/path/number/$it" }
        val byCount = chunkPathsForShellProbe(paths, maxPathsPerChunk = 2, maxCommandChars = 10_000)
        assertEquals(listOf(2, 2, 1), byCount.map { it.size })

        // Limit tight enough to fit at most 2 paths including fixed loop wrapper and quotes
        val twoPathLen = buildBatchPathProbeCommand(paths.take(2)).length
        val byChars = chunkPathsForShellProbe(paths, maxPathsPerChunk = 100, maxCommandChars = twoPathLen)
        assertEquals(3, byChars.size)
        assertEquals(paths, byChars.flatten())
        assertTrue(byChars.all { buildBatchPathProbeCommand(it).length <= twoPathLen })

        // Apostrophe-heavy paths expand 5x via shellQuote; every chunk must still respect maxCommandChars
        val apostrophePaths = (1..6).map { "/dir/${"'".repeat(40)}/$it" }
        val limit = 500
        val apostropheChunks = chunkPathsForShellProbe(apostrophePaths, maxPathsPerChunk = 100, maxCommandChars = limit)
        assertTrue(apostropheChunks.size > 1)
        assertEquals(apostrophePaths, apostropheChunks.flatten())
        assertTrue(apostropheChunks.all { buildBatchPathProbeCommand(it).length <= limit })

        // Single path whose quoted command exceeds maxCommandChars is isolated and falls back to per-path probe
        val oversizedPath = "/oversized/${"'".repeat(40)}"
        val mixedPaths = listOf("/short/a", oversizedPath, "/short/b")
        val smallLimit = 200
        val commandsRun = mutableListOf<String>()
        val results = probePathsBatch(
            paths = mixedPaths,
            maxCommandChars = smallLimit,
            runShell = { cmd ->
                commandsRun.add(cmd)
                when {
                    cmd.startsWith("i=0;") -> {
                        assertTrue("Batch command exceeded limit: ${cmd.length}", cmd.length <= smallLimit)
                        CommandResult(code = 0, out = listOf("0 d"), err = emptyList())
                    }
                    cmd.startsWith("[ -d ") -> CommandResult(code = 0, out = emptyList(), err = emptyList())
                    else -> CommandResult(code = 1, out = emptyList(), err = emptyList())
                }
            }
        )
        assertEquals(ProbedPathState.DIRECTORY, results["/short/a"])
        assertEquals(ProbedPathState.DIRECTORY, results[oversizedPath])
        assertEquals(ProbedPathState.DIRECTORY, results["/short/b"])
        assertTrue(commandsRun.any { it.startsWith("[ -d ") && it.contains(shellQuote(oversizedPath)) })
    }
}

package io.github.hddq.restoid.e2e

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.AddRepositoryState
import io.github.hddq.restoid.data.HealthConnectBackupBridgeImpl
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.ShizukuAccessState
import io.github.hddq.restoid.data.SpecialPermissionsParser
import io.github.hddq.restoid.data.WallpaperBackupRepository
import io.github.hddq.restoid.util.DeviceUtils
import io.github.hddq.restoid.util.shellQuote
import io.github.hddq.restoid.work.BackupOperationRunner
import io.github.hddq.restoid.work.BackupTypeSelection
import io.github.hddq.restoid.work.BackupWorkRequest
import io.github.hddq.restoid.work.DeviceDataBackupSelection
import io.github.hddq.restoid.work.DeviceDataRestoreSelection
import io.github.hddq.restoid.work.DeviceDataType
import io.github.hddq.restoid.work.RestoreAppSelection
import io.github.hddq.restoid.work.RestoreOperationRunner
import io.github.hddq.restoid.work.RestoreTypeSelection
import io.github.hddq.restoid.work.RestoreWorkRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * End-to-end app backup & restore instrumentation tests driven by `scripts/run_e2e_apps.sh`.
 * Skipped during regular `androidTest` runs unless `-e e2e true` is passed.
 */
@RunWith(AndroidJUnit4::class)
class AppBackupRestoreE2eTest {

    @Test
    fun stage1_backupAndInPlaceRestore() = runBlocking {
        requireE2eEnabled()
        val args = InstrumentationRegistry.getArguments()
        val repoPath = args.getString(ARG_REPO_PATH) ?: DEFAULT_REPO_PATH
        val password = args.getString(ARG_REPO_PASSWORD) ?: DEFAULT_REPO_PASSWORD
        val deviceManifestPath = args.getString(ARG_DEVICE_MANIFEST_PATH) ?: DEFAULT_DEVICE_MANIFEST_PATH
        val auditPath = args.getString(ARG_AUDIT_PATH) ?: DEFAULT_STAGE1_AUDIT_PATH
        val isShizukuMode = (args.getString(ARG_E2E_MODE) ?: MODE_ROOT) == MODE_SHIZUKU
        val manifestB64 = requireNotNull(args.getString(ARG_MANIFEST_B64)) {
            "Missing instrumentation arg $ARG_MANIFEST_B64"
        }

        val audit = E2eAuditLog(if (isShizukuMode) "STAGE1_SHIZUKU" else "STAGE1")
        val app = targetApp()
        assertPrivilegeMode(app, isShizukuMode, audit)
        assertTrue("Fixture app must be installed before stage 1", isPackageInstalled(app, FIXTURE_PKG))

        val prevSelected = app.repositoriesRepository.selectedRepository.value
        app.repositoriesRepository.deleteRepository(repoPath)
        File(repoPath).apply {
            deleteRecursively()
            mkdirs()
        }
        val promptState = addLocalRepo(app, repoPath, password)
        assertTrue("Expected ConfirmInitialize for empty test repo dir: $promptState", promptState is AddRepositoryState.ConfirmInitialize)
        val addState = addLocalRepo(app, repoPath, password, confirmInitialize = true)
        assertTrue("Failed to initialize/add test repo: $addState", addState is AddRepositoryState.Success)

        try {
            val includeAdbCustomDir = !isShizukuMode
            val customDirs = if (includeAdbCustomDir) {
                listOf(DeviceDataE2eHelper.CUSTOM_STORAGE_DIR, DeviceDataE2eHelper.CUSTOM_ADB_DIR)
            } else {
                listOf(DeviceDataE2eHelper.CUSTOM_STORAGE_DIR)
            }

            val deviceManifest = DeviceDataE2eHelper.seedAll(app, audit, includeAdbCustomDir = includeAdbCustomDir)
            File(deviceManifestPath).apply {
                parentFile?.mkdirs()
                writeText(deviceManifest.toJson().toString(2))
            }

            val backupRunner = BackupOperationRunner(
                context = app,
                repositoriesRepository = app.repositoriesRepository,
                resticBinaryManager = app.resticBinaryManager,
                resticRepository = app.resticRepository,
                appInfoRepository = app.appInfoRepository,
                operationLockManager = app.operationLockManager,
                preferencesRepository = app.preferencesRepository
            )

            if (isShizukuMode) {
                // Verify non-root safety contract: requesting root-only app types must fail explicitly.
                val rejectedBackup = backupRunner.run(
                    BackupWorkRequest(
                        repositoryKey = repoPath,
                        backupTypes = ALL_APP_BACKUP_TYPES,
                        selectedPackageNames = listOf(FIXTURE_PKG)
                    ),
                    onProgress = {}
                )
                assertFalse(
                    "Requesting root-only backup types without root must fail instead of silently skipping",
                    rejectedBackup.success
                )
                val rejectedError = rejectedBackup.progress.error.orEmpty()
                val expectedMissingLabels = listOf(
                    app.getString(io.github.hddq.restoid.R.string.backup_type_data),
                    app.getString(io.github.hddq.restoid.R.string.backup_type_device_protected_data),
                    app.getString(io.github.hddq.restoid.R.string.backup_type_external_data),
                    app.getString(io.github.hddq.restoid.R.string.backup_type_media_data),
                    app.getString(io.github.hddq.restoid.R.string.backup_type_ssaid)
                )
                expectedMissingLabels.forEach { label ->
                    assertTrue(
                        "Expected rejection error to mention missing root-only item '$label', got: $rejectedError",
                        rejectedError.contains(label)
                    )
                }
                audit.log("NEGATIVE_CHECK", "Root-only backup rejected cleanly without root: $rejectedError")
            }

            val backupRequest = BackupWorkRequest(
                repositoryKey = repoPath,
                backupTypes = if (isShizukuMode) SHIZUKU_APP_BACKUP_TYPES else ALL_APP_BACKUP_TYPES,
                selectedPackageNames = listOf(FIXTURE_PKG),
                appExcludedPaths = if (isShizukuMode) {
                    emptyMap()
                } else {
                    mapOf(FIXTURE_PKG to listOf("/data/user/0/$FIXTURE_PKG/files/excluded"))
                },
                customDirectories = customDirs,
                excludedCustomDirectories = listOf(
                    DeviceDataE2eHelper.CUSTOM_STORAGE_EXCLUDED_DIR
                ),
                deviceData = ALL_DEVICE_DATA_BACKUP
            )

            val firstBackup = backupRunner.run(backupRequest, onProgress = {})
            audit.log("BACKUP_1", "success=${firstBackup.success} snapshot=${firstBackup.progress.snapshotId} summary=${firstBackup.progress.finalSummary}")
            assertTrue(
                "First backup failed: ${firstBackup.progress.error} / ${firstBackup.progress.finalSummary}",
                firstBackup.success
            )
            val firstSnapshotId = requireNotNull(firstBackup.progress.snapshotId) {
                "First backup did not return a snapshotId"
            }

            // Verify snapshot tree contract directly via restic ls -l
            val resticPath = requireNotNull(app.resticBinaryManager.getBinaryPath())
            val lsLines = runResticLs(app, resticPath, repoPath, password, firstSnapshotId)
            audit.log("RESTIC_LS", "Snapshot $firstSnapshotId contains ${lsLines.size} entries")
            lsLines.forEach { audit.log("RESTIC_LS_ENTRY", it) }

            val apksDirLine = lsLines.firstOrNull { it.trimEnd().endsWith(" /apks") }
            assertNotNull("Expected /apks directory in snapshot tree", apksDirLine)
            assertEquals(
                "/apks must be archived with 0755 so cross-UID restores can traverse it",
                "drwxr-xr-x",
                apksDirLine!!.substringBefore(' ')
            )
            assertTrue(
                "Expected staged APK in snapshot",
                lsLines.any { it.trimEnd().endsWith(" /apks/$FIXTURE_PKG/base.apk") }
            )
            assertTrue(
                "Expected restoid.json in snapshot",
                lsLines.any { it.trimEnd().endsWith("/restoid.json") }
            )
            assertTrue(
                "Expected OBB payload in snapshot",
                lsLines.any { it.trimEnd().endsWith(" /storage/emulated/0/Android/obb/$FIXTURE_PKG/main.1.obb") }
            )
            if (!isShizukuMode) {
                assertTrue(
                    "Expected CE payload in snapshot",
                    lsLines.any { it.trimEnd().endsWith(" /data/user/0/$FIXTURE_PKG/files/nested/payload.bin") }
                )
                assertFalse(
                    "Excluded path should not be archived in snapshot",
                    lsLines.any { it.contains("/files/excluded/skip_me.bin") }
                )
                assertTrue(
                    "Expected DE payload in snapshot",
                    lsLines.any { it.trimEnd().endsWith(" /data/user_de/0/$FIXTURE_PKG/files/de_nested/de_payload.bin") }
                )
                assertTrue(
                    "Expected external payload in snapshot",
                    lsLines.any { it.trimEnd().endsWith(" /storage/emulated/0/Android/data/$FIXTURE_PKG/files/ext_nested/ext_payload.bin") }
                )
                assertTrue(
                    "Expected media payload in snapshot",
                    lsLines.any { it.trimEnd().endsWith(" /storage/emulated/0/Android/media/$FIXTURE_PKG/media_nested/media_payload.bin") }
                )
                assertDefaultExclusions(lsLines, expectNoBackup = false)
            }

            // Verify all 8 Device Data staging files + Custom Directories in snapshot tree
            for (type in DeviceDataType.entries) {
                val expectedSuffix = "/${type.relativeStagingPath}/${type.fileName}"
                assertTrue(
                    "Expected device data file ending with $expectedSuffix in snapshot",
                    lsLines.any { it.trimEnd().endsWith(expectedSuffix) }
                )
            }
            val hcDbSuffix = "/${DeviceDataType.HEALTH_CONNECT.relativeStagingPath}/${HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME}"
            assertTrue(
                "Expected Health Connect SQLite DB ($hcDbSuffix) in snapshot",
                lsLines.any { it.trimEnd().endsWith(hcDbSuffix) }
            )
            val homeWallpaperSuffix = "/${DeviceDataType.WALLPAPER.relativeStagingPath}/${WallpaperBackupRepository.HOME_WALLPAPER_FILE_NAME}"
            assertTrue(
                "Expected home wallpaper image ($homeWallpaperSuffix) in snapshot",
                lsLines.any { it.trimEnd().endsWith(homeWallpaperSuffix) }
            )
            val lockWallpaperSuffix = "/${DeviceDataType.WALLPAPER.relativeStagingPath}/${WallpaperBackupRepository.LOCK_WALLPAPER_FILE_NAME}"
            assertTrue(
                "Expected lock wallpaper image ($lockWallpaperSuffix) in snapshot",
                lsLines.any { it.trimEnd().endsWith(lockWallpaperSuffix) }
            )
            assertTrue(
                "Expected custom storage payload in snapshot",
                lsLines.any { it.trimEnd().endsWith(" ${DeviceDataE2eHelper.CUSTOM_STORAGE_DIR}/nested/custom_payload.bin") }
            )
            assertFalse(
                "Excluded custom directory file must NOT be in snapshot",
                lsLines.any { it.contains("excluded_sub/skip_custom.bin") }
            )
            if (includeAdbCustomDir) {
                assertTrue(
                    "Expected /data/adb custom payload in snapshot",
                    lsLines.any { it.trimEnd().endsWith(" ${DeviceDataE2eHelper.CUSTOM_ADB_DIR}/secret_module.conf") }
                )
            }
            audit.log("SNAPSHOT_CONTRACT", "Verified all app, 8 device-data, and custom-dir entries in restic ls -l")

            // Verify saved metadata captured all expected app, device-data, and custom-dir properties
            val repoId = requireNotNull(app.repositoriesRepository.getRepositoryByKey(repoPath)?.id)
            val savedMeta = requireNotNull(app.metadataRepository.getMetadataForSnapshot(repoId, firstSnapshotId)) {
                "Expected metadata file saved for snapshot $firstSnapshotId"
            }
            val appMeta = requireNotNull(savedMeta.apps[FIXTURE_PKG]) {
                "Expected app metadata for $FIXTURE_PKG"
            }
            assertTrue("Expected non-zero APK size in metadata", (appMeta.detailedSizes["apk"] ?: 0L) > 0L)
            if (!isShizukuMode) {
                val fixtureSsaid = JSONObject(String(android.util.Base64.decode(manifestB64, android.util.Base64.DEFAULT))).getString("ssaid")
                assertEquals("Backed-up SSAID must match the fixture's real ANDROID_ID", fixtureSsaid, appMeta.ssaid)
            }
            assertTrue(
                "Expected READ_CONTACTS in backed-up permissions: ${appMeta.grantedRuntimePermissions}",
                android.Manifest.permission.READ_CONTACTS in appMeta.grantedRuntimePermissions
            )
            val backedUpOps = appMeta.specialAccess?.allowedAppOps?.map { it.op }.orEmpty().toSet()
            assertTrue("Expected MANAGE_EXTERNAL_STORAGE in specialAccess: $backedUpOps", "MANAGE_EXTERNAL_STORAGE" in backedUpOps)
            assertTrue("Expected GET_USAGE_STATS in specialAccess: $backedUpOps", "GET_USAGE_STATS" in backedUpOps)
            assertTrue(
                "Expected ignoringBatteryOptimizations in specialAccess",
                appMeta.specialAccess?.ignoringBatteryOptimizations == true
            )
            assertTrue(
                "Expected E2eAccessibilityService in metadata: ${appMeta.enabledAccessibilityServices}",
                appMeta.enabledAccessibilityServices.any { it.contains(ACCESSIBILITY_CLASS_SHORT) }
            )

            val ddMeta = requireNotNull(savedMeta.deviceData) { "Expected deviceData metadata in snapshot" }
            assertTrue("Expected contacts count >= 1, got ${ddMeta.contacts?.count}", (ddMeta.contacts?.count ?: 0) >= 1)
            assertTrue("Expected callLogs count >= 2, got ${ddMeta.callLogs?.count}", (ddMeta.callLogs?.count ?: 0) >= 2)
            assertTrue("Expected smsCount >= 2, got ${ddMeta.messages?.smsCount}", (ddMeta.messages?.smsCount ?: 0) >= 2)
            assertTrue("Expected calendar event count >= 1, got ${ddMeta.calendar?.count}", (ddMeta.calendar?.count ?: 0) >= 1)
            assertTrue("Expected healthConnect record count >= 1, got ${ddMeta.healthConnect?.count}", (ddMeta.healthConnect?.count ?: 0) >= 1)
            assertTrue("Expected androidSettings count >= 1, got ${ddMeta.androidSettings?.count}", (ddMeta.androidSettings?.count ?: 0) >= 1)
            assertTrue("Expected wifiNetworks count >= 1, got ${ddMeta.wifiNetworks?.count}", (ddMeta.wifiNetworks?.count ?: 0) >= 1)
            assertTrue("Expected wallpaper hasHome=true in metadata", ddMeta.wallpaper?.hasHome == true)
            assertTrue("Expected wallpaper hasLock=true in metadata", ddMeta.wallpaper?.hasLock == true)
            assertTrue(
                "Expected ${DeviceDataE2eHelper.CUSTOM_STORAGE_DIR} in metadata.customDirectories",
                DeviceDataE2eHelper.CUSTOM_STORAGE_DIR in savedMeta.customDirectories
            )
            if (includeAdbCustomDir) {
                assertTrue(
                    "Expected ${DeviceDataE2eHelper.CUSTOM_ADB_DIR} in metadata.customDirectories",
                    DeviceDataE2eHelper.CUSTOM_ADB_DIR in savedMeta.customDirectories
                )
            }
            audit.log(
                "METADATA",
                "contacts=${ddMeta.contacts?.count}, calls=${ddMeta.callLogs?.count}, sms=${ddMeta.messages?.smsCount}, " +
                    "cal=${ddMeta.calendar?.count}, hc=${ddMeta.healthConnect?.count}, settings=${ddMeta.androidSettings?.count}, " +
                    "wifi=${ddMeta.wifiNetworks?.count}, wallpaper=${ddMeta.wallpaper?.hasHome}/${ddMeta.wallpaper?.hasLock}, " +
                    "customDirs=${savedMeta.customDirectories.keys}"
            )

            // Run a second incremental backup to exercise parent-snapshot overlap selection.
            // In root mode it also opts into no_backup data so the restore below can verify the opt-in path.
            val secondBackup = backupRunner.run(
                if (isShizukuMode) {
                    backupRequest
                } else {
                    backupRequest.copy(backupTypes = ALL_APP_BACKUP_TYPES.copy(noBackupData = true))
                },
                onProgress = {}
            )
            audit.log("BACKUP_2", "success=${secondBackup.success} snapshot=${secondBackup.progress.snapshotId}")
            assertTrue(
                "Incremental backup failed: ${secondBackup.progress.error} / ${secondBackup.progress.finalSummary}",
                secondBackup.success
            )
            val latestSnapshotId = requireNotNull(secondBackup.progress.snapshotId)

            val liveNoBackupHashes = if (isShizukuMode) {
                null
            } else {
                assertDefaultExclusions(
                    runResticLs(app, resticPath, repoPath, password, latestSnapshotId),
                    expectNoBackup = true
                )
                noBackupHashes(app)
            }

            // Corrupt fixture data, device data, and custom dirs and verify in-place restore on VM #1
            assertBroadcastOk(
                sendFixtureBroadcast(
                    app,
                    ACTION_CORRUPT,
                    extras = if (isShizukuMode) listOf("--ez", EXTRA_OBB_ONLY, "true") else emptyList()
                )
            )
            if (!isShizukuMode) {
                val rmNoBackup = DeviceDataE2eHelper.execPrivileged(
                    app,
                    "rm -f ${shellQuote(CE_NO_BACKUP_FILE)} ${shellQuote(DE_NO_BACKUP_FILE)}"
                )
                assertTrue("Failed to delete no_backup payloads: ${rmNoBackup.err}", rmNoBackup.isSuccess)
            }
            DeviceDataE2eHelper.corruptOrClearAll(app, deviceManifest, audit, includeAdbCustomDir = includeAdbCustomDir)

            val restoreRunner = RestoreOperationRunner(
                context = app,
                repositoriesRepository = app.repositoriesRepository,
                resticBinaryManager = app.resticBinaryManager,
                resticRepository = app.resticRepository,
                metadataRepository = app.metadataRepository,
                operationLockManager = app.operationLockManager
            )
            val inPlaceRestore = restoreRunner.run(
                request = RestoreWorkRequest(
                    repositoryKey = repoPath,
                    snapshotId = latestSnapshotId,
                    restoreTypes = if (isShizukuMode) SHIZUKU_APP_RESTORE_TYPES else ALL_APP_RESTORE_TYPES.copy(ssaid = false, noBackupData = true),
                    allowDowngrade = true,
                    restoreInstallSource = true,
                    selectedApps = listOf(RestoreAppSelection(FIXTURE_PKG, FIXTURE_APP_NAME)),
                    selectedCustomDirectories = customDirs,
                    deviceData = ALL_DEVICE_DATA_RESTORE
                ),
                onProgress = {}
            )
            audit.log("RESTORE_IN_PLACE", "success=${inPlaceRestore.success} summary=${inPlaceRestore.progress.finalSummary}")
            assertTrue(
                "In-place restore failed: ${inPlaceRestore.progress.error} / ${inPlaceRestore.progress.finalSummary}",
                inPlaceRestore.success
            )
            assertNull(inPlaceRestore.progress.error)

            assertBroadcastOk(
                sendFixtureBroadcast(
                    app,
                    action = ACTION_VERIFY,
                    extras = buildList {
                        add("--es"); add(EXTRA_MANIFEST_B64); add(manifestB64)
                        add("--ez"); add(EXTRA_CHECK_SSAID); add("false")
                        if (isShizukuMode) {
                            add("--ez"); add(EXTRA_OBB_ONLY); add("true")
                        } else {
                            // Same-device restore must keep the app's Keystore keys (no `pm clear`).
                            add("--ez"); add(EXTRA_CHECK_KEYSTORE); add("true")
                        }
                    }
                )
            )
            DeviceDataE2eHelper.verifyAllRestored(
                context = app,
                manifest = deviceManifest,
                expectExcludedCustomFileAbsent = false, // Excluded file still exists on VM #1 from initial seed
                audit = audit,
                includeAdbCustomDir = includeAdbCustomDir
            )
            if (liveNoBackupHashes != null) {
                assertEquals("Opt-in no_backup restore mismatch", liveNoBackupHashes, noBackupHashes(app))
                // Cache dir inode preservation is checked across the partial restore below.
                val cacheDirsBeforePartial = cacheDirsState(app)
                audit.log("PRIVATE_STATE", "no_backup restored: $liveNoBackupHashes; cache dirs: $cacheDirsBeforePartial")

                // Partial Data-only restore (CE `data` only) must restore corrupted CE data and keep the
                // unselected DE/external/OBB/media data and no_backup files (noBackupData = false) at their
                // changed live values, which differ from the snapshot.
                assertBroadcastOk(
                    sendFixtureBroadcast(app, ACTION_CORRUPT, extras = listOf("--ez", EXTRA_UNSELECTED_MUTATED, "true"))
                )
                val partialRestore = restoreRunner.run(
                    request = RestoreWorkRequest(
                        repositoryKey = repoPath,
                        snapshotId = latestSnapshotId,
                        restoreTypes = DATA_ONLY_RESTORE_TYPES,
                        allowDowngrade = false,
                        selectedApps = listOf(RestoreAppSelection(FIXTURE_PKG, FIXTURE_APP_NAME))
                    ),
                    onProgress = {}
                )
                audit.log("RESTORE_PARTIAL", "success=${partialRestore.success} summary=${partialRestore.progress.finalSummary}")
                assertTrue(
                    "Partial restore failed: ${partialRestore.progress.error} / ${partialRestore.progress.finalSummary}",
                    partialRestore.success
                )
                assertBroadcastOk(
                    sendFixtureBroadcast(
                        app,
                        action = ACTION_VERIFY,
                        extras = listOf(
                            "--es", EXTRA_MANIFEST_B64, manifestB64,
                            "--ez", EXTRA_CHECK_SSAID, "false",
                            "--ez", EXTRA_CHECK_KEYSTORE, "true",
                            "--ez", EXTRA_UNSELECTED_MUTATED, "true"
                        )
                    )
                )
                assertEquals(
                    "Partial restore must keep cache/code_cache inodes+GIDs and the lib symlink",
                    cacheDirsBeforePartial,
                    cacheDirsState(app)
                )
            }
            if (args.getString(ARG_CLEAR_AFTER_STAGE1) == "true") {
                DeviceDataE2eHelper.clearForCleanStage2(app, deviceManifest, audit, includeAdbCustomDir = includeAdbCustomDir)
            }
        } finally {
            try {
                app.repositoriesRepository.deleteRepository(repoPath)
                if (prevSelected != null) {
                    app.repositoriesRepository.selectRepository(prevSelected)
                }
            } finally {
                runCatching { audit.writeTo(auditPath) }
                    .onFailure { System.err.println("Failed to write stage 1 E2E audit log to $auditPath: $it") }
            }
        }
    }

    @Test
    fun stage2_cleanFlashRestore() = runBlocking {
        requireE2eEnabled()
        val args = InstrumentationRegistry.getArguments()
        val repoPath = args.getString(ARG_REPO_PATH) ?: DEFAULT_REPO_PATH
        val password = args.getString(ARG_REPO_PASSWORD) ?: DEFAULT_REPO_PASSWORD
        val deviceManifestPath = args.getString(ARG_DEVICE_MANIFEST_PATH) ?: DEFAULT_DEVICE_MANIFEST_PATH
        val auditPath = args.getString(ARG_AUDIT_PATH) ?: DEFAULT_STAGE2_AUDIT_PATH
        val isShizukuMode = (args.getString(ARG_E2E_MODE) ?: MODE_ROOT) == MODE_SHIZUKU
        val manifestB64 = requireNotNull(args.getString(ARG_MANIFEST_B64)) {
            "Missing instrumentation arg $ARG_MANIFEST_B64"
        }
        val expectedInstaller = args.getString(ARG_EXPECTED_INSTALLER)

        val audit = E2eAuditLog(if (isShizukuMode) "STAGE2_SHIZUKU" else "STAGE2")
        val app = targetApp()
        assertPrivilegeMode(app, isShizukuMode, audit)
        assertFalse(
            "Fixture app must NOT be installed before clean-flash restore",
            isPackageInstalled(app, FIXTURE_PKG)
        )

        val includeAdbCustomDir = !isShizukuMode
        val customDirs = if (includeAdbCustomDir) {
            listOf(DeviceDataE2eHelper.CUSTOM_STORAGE_DIR, DeviceDataE2eHelper.CUSTOM_ADB_DIR)
        } else {
            listOf(DeviceDataE2eHelper.CUSTOM_STORAGE_DIR)
        }

        val deviceManifestFile = File(deviceManifestPath)
        assertTrue("Missing device data manifest at $deviceManifestPath", deviceManifestFile.isFile)
        val deviceManifest = DeviceDataSeedManifest.fromJson(JSONObject(deviceManifestFile.readText()))

        val prevSelected = app.repositoriesRepository.selectedRepository.value
        app.repositoriesRepository.deleteRepository(repoPath)
        // Adding existing repo on a clean device must recover metadata snapshot automatically
        val addState = addLocalRepo(app, repoPath, password)
        assertTrue("Failed to add existing repo on clean VM: $addState", addState is AddRepositoryState.Success)

        try {
            // Strict pre-restore check: prove none of the seeded data exists yet on wiped VM #2
            DeviceDataE2eHelper.assertAbsentBeforeCleanRestore(
                app,
                deviceManifest,
                audit,
                includeAdbCustomDir = includeAdbCustomDir
            )

            val snapshots = app.resticRepository.getSnapshots(repoPath, password).getOrThrow()
                .filter { "backup" in it.tags }
            assertTrue("Expected at least one backup snapshot in repo", snapshots.isNotEmpty())
            val latestSnapshot = snapshots.maxBy { it.time }

            val repoId = requireNotNull(app.repositoriesRepository.getRepositoryByKey(repoPath)?.id)
            val recoveredMeta = app.metadataRepository.getMetadataForSnapshot(repoId, latestSnapshot.id)
            assertNotNull(
                "Expected metadata for snapshot ${latestSnapshot.id} to be recovered on addRepository",
                recoveredMeta
            )
            assertNotNull(
                "Expected recovered app metadata for $FIXTURE_PKG",
                recoveredMeta!!.apps[FIXTURE_PKG]
            )
            assertNotNull(
                "Expected recovered deviceData metadata",
                recoveredMeta.deviceData
            )

            val restoreRunner = RestoreOperationRunner(
                context = app,
                repositoriesRepository = app.repositoriesRepository,
                resticBinaryManager = app.resticBinaryManager,
                resticRepository = app.resticRepository,
                metadataRepository = app.metadataRepository,
                operationLockManager = app.operationLockManager
            )
            val cleanRestore = restoreRunner.run(
                request = RestoreWorkRequest(
                    repositoryKey = repoPath,
                    snapshotId = latestSnapshot.id,
                    restoreTypes = if (isShizukuMode) SHIZUKU_APP_RESTORE_TYPES else ALL_APP_RESTORE_TYPES,
                    allowDowngrade = true,
                    restoreInstallSource = true,
                    selectedApps = listOf(RestoreAppSelection(FIXTURE_PKG, FIXTURE_APP_NAME)),
                    selectedCustomDirectories = customDirs,
                    deviceData = ALL_DEVICE_DATA_RESTORE
                ),
                onProgress = {}
            )
            audit.log("RESTORE_CLEAN", "success=${cleanRestore.success} summary=${cleanRestore.progress.finalSummary}")
            assertTrue(
                "Clean-flash restore failed: ${cleanRestore.progress.error} / ${cleanRestore.progress.finalSummary}",
                cleanRestore.success
            )
            assertNull(cleanRestore.progress.error)
            assertTrue(
                "Fixture app must be installed after clean-flash restore",
                isPackageInstalled(app, FIXTURE_PKG)
            )

            // Verify install source restoration
            if (!expectedInstaller.isNullOrBlank()) {
                val actualInstaller = app.appInfoRepository.getInstallSource(FIXTURE_PKG).installerPackageName
                assertEquals("Installer package name mismatch", expectedInstaller, actualInstaller)
            }

            // Verify special access restoration (AppOps + battery whitelist)
            val appOpsRes = DeviceDataE2eHelper.execPrivileged(app, "cmd appops get --user 0 ${shellQuote(FIXTURE_PKG)}")
            assertTrue("cmd appops get failed: ${appOpsRes.err}", appOpsRes.isSuccess)
            val restoredOps = SpecialPermissionsParser.parseAppOpsOutput(appOpsRes.out).map { it.op }.toSet()
            assertTrue("MANAGE_EXTERNAL_STORAGE not restored: $restoredOps", "MANAGE_EXTERNAL_STORAGE" in restoredOps)
            assertTrue("GET_USAGE_STATS not restored: $restoredOps", "GET_USAGE_STATS" in restoredOps)

            val idleRes = DeviceDataE2eHelper.execPrivileged(app, "dumpsys deviceidle whitelist")
            assertTrue("dumpsys deviceidle whitelist failed", idleRes.isSuccess)
            assertTrue(
                "Battery optimization whitelist not restored for $FIXTURE_PKG",
                idleRes.out.any { it.contains(",$FIXTURE_PKG,") }
            )

            // Verify accessibility service restoration
            val a11yRes = DeviceDataE2eHelper.execPrivileged(app, "settings get --user 0 secure enabled_accessibility_services")
            assertTrue("settings get enabled_accessibility_services failed", a11yRes.isSuccess)
            val a11ySetting = a11yRes.out.joinToString("\n")
            assertTrue(
                "Accessibility service not restored in '$a11ySetting'",
                a11ySetting.contains(FIXTURE_PKG) && a11ySetting.contains(ACCESSIBILITY_CLASS_SHORT)
            )

            // Verify app data / OBB and runtime permissions
            // In root mode, do NOT check SSAID yet — VM #2 must reboot first so SettingsProvider loads patched settings_ssaid.xml.
            assertBroadcastOk(
                sendFixtureBroadcast(
                    app,
                    action = ACTION_VERIFY,
                    extras = buildList {
                        add("--es"); add(EXTRA_MANIFEST_B64); add(manifestB64)
                        add("--ez"); add(EXTRA_CHECK_SSAID); add("false")
                        if (isShizukuMode) {
                            add("--ez"); add(EXTRA_OBB_ONLY); add("true")
                        }
                    }
                )
            )
            if (!isShizukuMode) {
                // The latest snapshot opted into no_backup, but this restore keeps the default noBackupData = false.
                val noBackupCheck = DeviceDataE2eHelper.execPrivileged(
                    app,
                    "ls ${shellQuote(CE_NO_BACKUP_FILE)} ${shellQuote(DE_NO_BACKUP_FILE)} 2>/dev/null"
                )
                assertTrue(
                    "no_backup files must not be restored when noBackupData is off: ${noBackupCheck.out}",
                    noBackupCheck.out.none { it.isNotBlank() }
                )
            }
            audit.log(
                "VERIFY",
                if (isShizukuMode) {
                    "App OK (Shizuku): APK, install source, OBB, permissions, AppOps, whitelist, a11y"
                } else {
                    "App OK: APK, install source, CE/DE/ext/OBB/media, permissions, AppOps, whitelist, a11y"
                }
            )

            // Verify all 8 Device Data types and Custom Directories (including excluded file absence)
            DeviceDataE2eHelper.verifyAllRestored(
                context = app,
                manifest = deviceManifest,
                expectExcludedCustomFileAbsent = true,
                audit = audit,
                includeAdbCustomDir = includeAdbCustomDir
            )
        } finally {
            try {
                app.repositoriesRepository.deleteRepository(repoPath)
                if (prevSelected != null) {
                    app.repositoriesRepository.selectRepository(prevSelected)
                }
            } finally {
                runCatching { audit.writeTo(auditPath) }
                    .onFailure { System.err.println("Failed to write stage 2 E2E audit log to $auditPath: $it") }
            }
        }
    }

    private fun requireE2eEnabled() {
        assumeTrue(
            "Skipping E2E test unless -e e2e true is supplied",
            InstrumentationRegistry.getArguments().getString("e2e") == "true"
        )
    }

    private fun targetApp(): RestoidApplication =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as RestoidApplication

    private suspend fun addLocalRepo(
        app: RestoidApplication,
        repoPath: String,
        password: String,
        confirmInitialize: Boolean = false
    ): AddRepositoryState = app.repositoriesRepository.addRepository(
        path = repoPath,
        backendType = RepositoryBackendType.LOCAL,
        password = password,
        environmentVariables = emptyMap(),
        resticOptions = emptyMap(),
        sftpPassword = "",
        sftpKey = "",
        sftpKeyAuthRequired = false,
        sftpKeyPassphrase = "",
        s3AccessKeyId = "",
        s3SecretAccessKey = "",
        restUsername = "",
        restPassword = "",
        resticRepository = app.resticRepository,
        savePassword = true,
        confirmInitialize = confirmInitialize
    )

    private fun isPackageInstalled(app: RestoidApplication, packageName: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            app.packageManager.getPackageInfo(packageName, 0)
        }
        true
    } catch (_: Exception) {
        false
    }

    private suspend fun assertPrivilegeMode(app: RestoidApplication, isShizukuMode: Boolean, audit: E2eAuditLog) {
        if (!isShizukuMode) {
            assertTrue("E2E test requires root shell", Shell.getShell().isRoot)
            audit.log("MODE", "root (Shell.isRoot=true)")
            return
        }
        assertFalse("Shizuku E2E test must NOT have root shell", Shell.getShell().isRoot)
        var state = app.shizukuRepository.refreshStatus()
        var attempts = 0
        while (state != ShizukuAccessState.Granted && attempts < 20) {
            delay(250L)
            state = app.shizukuRepository.refreshStatus()
            attempts++
        }
        assertEquals("Expected Shizuku permission to be Granted in shizuku E2E mode", ShizukuAccessState.Granted, state)
        assertTrue("Expected OBB access (ext_obb_rw via REQUEST_INSTALL_PACKAGES) in shizuku E2E mode", DeviceUtils.hasObbAccess())
        audit.log("MODE", "shizuku (Shell.isRoot=false, Shizuku=$state, hasObbAccess=true)")
    }

    private fun runResticLs(
        app: RestoidApplication,
        resticPath: String,
        repoPath: String,
        password: String,
        snapshotId: String
    ): List<String> {
        val cacheDir = "${app.cacheDir.absolutePath}/restic"
        if (Shell.getShell().isRoot) {
            val lsResult = Shell.cmd(
                "RESTIC_REPOSITORY=${shellQuote(repoPath)} " +
                    "RESTIC_PASSWORD=${shellQuote(password)} " +
                    "RESTIC_CACHE_DIR=${shellQuote(cacheDir)} " +
                    "${shellQuote(resticPath)} ls -l ${shellQuote(snapshotId)}"
            ).exec()
            assertTrue("restic ls -l failed: ${lsResult.err}", lsResult.isSuccess)
            return lsResult.out
        }
        val pb = ProcessBuilder(resticPath, "ls", "-l", snapshotId).apply {
            environment()["RESTIC_REPOSITORY"] = repoPath
            environment()["RESTIC_PASSWORD"] = password
            environment()["RESTIC_CACHE_DIR"] = cacheDir
        }
        val proc = pb.start()
        var stderr = ""
        val stderrThread = Thread {
            stderr = proc.errorStream.bufferedReader().readText()
        }.apply {
            isDaemon = true
            start()
        }
        val stdout = proc.inputStream.bufferedReader().readLines()
        val code = proc.waitFor()
        stderrThread.join()
        assertEquals("restic ls -l failed (code=$code): $stderr", 0, code)
        return stdout
    }

    private fun assertDefaultExclusions(lsLines: List<String>, expectNoBackup: Boolean) {
        val paths = lsLines.map { it.trimEnd().substringAfterLast(' ') }
        val alwaysExcluded = listOf("$CE_DATA_DIR/lib") + listOf(CE_DATA_DIR, DE_DATA_DIR).flatMap {
            listOf("$it/cache", "$it/code_cache")
        }
        alwaysExcluded.forEach { excluded ->
            assertFalse(
                "$excluded must not be archived in snapshot",
                paths.any { it == excluded || it.startsWith("$excluded/") }
            )
        }
        assertFalse(
            "GMS app-id prefs must not be archived in snapshot",
            paths.any { it.contains("/shared_prefs/com.google.android.gms.appid.xml") }
        )
        listOf(CE_NO_BACKUP_FILE, DE_NO_BACKUP_FILE).forEach { file ->
            assertEquals("Unexpected archive state for $file", expectNoBackup, file in paths)
        }
    }

    private fun noBackupHashes(app: RestoidApplication): List<String> = DeviceDataE2eHelper.execPrivileged(
        app,
        "sha256sum ${shellQuote(CE_NO_BACKUP_FILE)} ${shellQuote(DE_NO_BACKUP_FILE)}; true"
    ).out

    /** cache/code_cache inode+GID and the lib symlink target, for whichever of them exist. */
    private fun cacheDirsState(app: RestoidApplication): List<String> {
        val cacheDirs = listOf(CE_DATA_DIR, DE_DATA_DIR).flatMap { listOf("$it/cache", "$it/code_cache") }
        return DeviceDataE2eHelper.execPrivileged(
            app,
            "stat -c '%n %F %i %g' ${cacheDirs.joinToString(" ") { shellQuote(it) }}; " +
                "readlink ${shellQuote("$CE_DATA_DIR/lib")}; true"
        ).out
    }

    private fun sendFixtureBroadcast(
        app: RestoidApplication,
        action: String,
        extras: List<String> = emptyList()
    ): PrivilegedCmdResult {
        val parts = mutableListOf(
            "am", "broadcast",
            "-a", shellQuote(action),
            "-n", shellQuote("$FIXTURE_PKG/.E2eCommandReceiver"),
            "-f", "0x01000020" // FLAG_INCLUDE_STOPPED_PACKAGES | FLAG_RECEIVER_FOREGROUND
        )
        var i = 0
        while (i < extras.size) {
            parts.add(extras[i])
            if (i + 1 < extras.size) parts.add(shellQuote(extras[i + 1]))
            if (i + 2 < extras.size) parts.add(shellQuote(extras[i + 2]))
            i += 3
        }
        return DeviceDataE2eHelper.execPrivileged(app, parts.joinToString(" "))
    }

    private fun assertBroadcastOk(result: PrivilegedCmdResult) {
        val output = (result.out + result.err).joinToString("\n")
        assertTrue("Broadcast command failed (code=${result.code}): $output", result.isSuccess)
        assertTrue(
            "Fixture receiver did not return RESULT_OK (${Activity.RESULT_OK}): $output",
            output.contains("result=${Activity.RESULT_OK}")
        )
    }

    companion object {
        private const val ARG_REPO_PATH = "repo_path"
        private const val ARG_REPO_PASSWORD = "repo_password"
        private const val ARG_MANIFEST_B64 = "manifest_b64"
        private const val ARG_EXPECTED_INSTALLER = "expected_installer"
        private const val ARG_DEVICE_MANIFEST_PATH = "device_manifest_path"
        private const val ARG_AUDIT_PATH = "audit_path"
        private const val ARG_CLEAR_AFTER_STAGE1 = "clear_after_stage1"
        private const val ARG_E2E_MODE = "e2e_mode"

        private const val MODE_ROOT = "root"
        private const val MODE_SHIZUKU = "shizuku"

        private const val DEFAULT_REPO_PATH = "/storage/emulated/0/restoid-e2e-repo"
        private const val DEFAULT_REPO_PASSWORD = "restoid-e2e-pass"
        private const val DEFAULT_DEVICE_MANIFEST_PATH = "/storage/emulated/0/restoid-e2e-device-manifest.json"
        private const val DEFAULT_STAGE1_AUDIT_PATH = "/storage/emulated/0/restoid-e2e-audit-stage1.txt"
        private const val DEFAULT_STAGE2_AUDIT_PATH = "/storage/emulated/0/restoid-e2e-audit-stage2.txt"

        private const val FIXTURE_PKG = "io.github.hddq.restoid.e2efixture"
        private const val FIXTURE_APP_NAME = "Restoid E2E Fixture"
        private const val ACCESSIBILITY_CLASS_SHORT = "E2eAccessibilityService"
        private const val CE_DATA_DIR = "/data/user/0/$FIXTURE_PKG"
        private const val DE_DATA_DIR = "/data/user_de/0/$FIXTURE_PKG"
        private const val CE_NO_BACKUP_FILE = "$CE_DATA_DIR/no_backup/nb_payload.bin"
        private const val DE_NO_BACKUP_FILE = "$DE_DATA_DIR/no_backup/nb_payload.bin"

        private const val ACTION_CORRUPT = "$FIXTURE_PKG.ACTION_CORRUPT"
        private const val ACTION_VERIFY = "$FIXTURE_PKG.ACTION_VERIFY"
        private const val EXTRA_MANIFEST_B64 = "manifest_b64"
        private const val EXTRA_CHECK_SSAID = "check_ssaid"
        private const val EXTRA_OBB_ONLY = "obb_only"
        private const val EXTRA_CHECK_KEYSTORE = "check_keystore"
        private const val EXTRA_UNSELECTED_MUTATED = "unselected_mutated"

        private val ALL_APP_BACKUP_TYPES = BackupTypeSelection(
            apk = true,
            data = true,
            deviceProtectedData = true,
            externalData = true,
            obb = true,
            media = true,
            permissions = true,
            specialAccess = true,
            accessibility = true,
            ssaid = true
        )

        private val ALL_APP_RESTORE_TYPES = RestoreTypeSelection(
            apk = true,
            data = true,
            deviceProtectedData = true,
            externalData = true,
            obb = true,
            media = true,
            permissions = true,
            specialAccess = true,
            accessibility = true,
            ssaid = true
        )

        private val DATA_ONLY_RESTORE_TYPES = RestoreTypeSelection(
            apk = false,
            data = true,
            deviceProtectedData = false,
            permissions = false,
            specialAccess = false,
            accessibility = false,
            networkPolicy = false
        )

        private val SHIZUKU_APP_BACKUP_TYPES = BackupTypeSelection(
            apk = true,
            data = false,
            deviceProtectedData = false,
            externalData = false,
            obb = true,
            media = false,
            permissions = true,
            specialAccess = true,
            accessibility = true,
            ssaid = false
        )

        private val SHIZUKU_APP_RESTORE_TYPES = RestoreTypeSelection(
            apk = true,
            data = false,
            deviceProtectedData = false,
            externalData = false,
            obb = true,
            media = false,
            permissions = true,
            specialAccess = true,
            accessibility = true,
            ssaid = false
        )

        private val ALL_DEVICE_DATA_BACKUP = DeviceDataBackupSelection(
            contacts = true,
            callLogs = true,
            messages = true,
            includeMms = true,
            calendar = true,
            healthConnect = true,
            androidSettings = true,
            wifiNetworks = true,
            wallpaper = true
        )

        private val ALL_DEVICE_DATA_RESTORE = DeviceDataRestoreSelection(
            contacts = true,
            callLogs = true,
            messages = true,
            includeMms = true,
            calendar = true,
            healthConnect = true,
            androidSettings = true,
            wifiNetworks = true,
            wallpaper = true
        )
    }
}

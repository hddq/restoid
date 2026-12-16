package io.github.hddq.restoid.e2e

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.AddRepositoryState
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.SpecialPermissionsParser
import io.github.hddq.restoid.util.shellQuote
import io.github.hddq.restoid.work.BackupOperationRunner
import io.github.hddq.restoid.work.BackupTypeSelection
import io.github.hddq.restoid.work.BackupWorkRequest
import io.github.hddq.restoid.work.RestoreAppSelection
import io.github.hddq.restoid.work.RestoreOperationRunner
import io.github.hddq.restoid.work.RestoreTypeSelection
import io.github.hddq.restoid.work.RestoreWorkRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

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
        val manifestB64 = requireNotNull(args.getString(ARG_MANIFEST_B64)) {
            "Missing instrumentation arg $ARG_MANIFEST_B64"
        }

        val app = targetApp()
        assertTrue("E2E test requires root shell", Shell.getShell().isRoot)
        assertTrue("Fixture app must be installed before stage 1", isPackageInstalled(app, FIXTURE_PKG))

        val prevSelected = app.repositoriesRepository.selectedRepository.value
        app.repositoriesRepository.deleteRepository(repoPath)
        Shell.cmd("rm -rf ${shellQuote(repoPath)} && mkdir -p ${shellQuote(repoPath)}").exec()
        val promptState = addLocalRepo(app, repoPath, password)
        assertTrue("Expected ConfirmInitialize for empty test repo dir: $promptState", promptState is AddRepositoryState.ConfirmInitialize)
        val addState = addLocalRepo(app, repoPath, password, confirmInitialize = true)
        assertTrue("Failed to initialize/add test repo: $addState", addState is AddRepositoryState.Success)

        try {
            val backupRunner = BackupOperationRunner(
            context = app,
            repositoriesRepository = app.repositoriesRepository,
            resticBinaryManager = app.resticBinaryManager,
            resticRepository = app.resticRepository,
            appInfoRepository = app.appInfoRepository,
            operationLockManager = app.operationLockManager,
            preferencesRepository = app.preferencesRepository
        )

        val backupRequest = BackupWorkRequest(
            repositoryKey = repoPath,
            backupTypes = ALL_APP_BACKUP_TYPES,
            selectedPackageNames = listOf(FIXTURE_PKG),
            appExcludedPaths = mapOf(
                FIXTURE_PKG to listOf("/data/user/0/$FIXTURE_PKG/files/excluded")
            )
        )

        val firstBackup = backupRunner.run(backupRequest, onProgress = {})
        assertTrue(
            "First backup failed: ${firstBackup.progress.error} / ${firstBackup.progress.finalSummary}",
            firstBackup.success
        )
        val firstSnapshotId = requireNotNull(firstBackup.progress.snapshotId) {
            "First backup did not return a snapshotId"
        }

        // Verify snapshot tree contract directly via restic ls -l
        val resticPath = requireNotNull(app.resticBinaryManager.getBinaryPath())
        val lsResult = Shell.cmd(
            "RESTIC_REPOSITORY=${shellQuote(repoPath)} " +
                "RESTIC_PASSWORD=${shellQuote(password)} " +
                "RESTIC_CACHE_DIR=${shellQuote("${app.cacheDir.absolutePath}/restic")} " +
                "${shellQuote(resticPath)} ls -l ${shellQuote(firstSnapshotId)}"
        ).exec()
        assertTrue("restic ls -l failed: ${lsResult.err}", lsResult.isSuccess)
        val lsLines = lsResult.out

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
            "Expected OBB payload in snapshot",
            lsLines.any { it.trimEnd().endsWith(" /storage/emulated/0/Android/obb/$FIXTURE_PKG/main.1.obb") }
        )
        assertTrue(
            "Expected media payload in snapshot",
            lsLines.any { it.trimEnd().endsWith(" /storage/emulated/0/Android/media/$FIXTURE_PKG/media_nested/media_payload.bin") }
        )

        // Verify saved metadata captured all expected app properties
        val repoId = requireNotNull(app.repositoriesRepository.getRepositoryByKey(repoPath)?.id)
        val savedMeta = requireNotNull(app.metadataRepository.getMetadataForSnapshot(repoId, firstSnapshotId)) {
            "Expected metadata file saved for snapshot $firstSnapshotId"
        }
        val appMeta = requireNotNull(savedMeta.apps[FIXTURE_PKG]) {
            "Expected app metadata for $FIXTURE_PKG"
        }
        assertTrue("Expected non-zero APK size in metadata", (appMeta.detailedSizes["apk"] ?: 0L) > 0L)
        assertFalse("Expected SSAID in metadata", appMeta.ssaid.isNullOrBlank())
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

        // Run a second incremental backup to exercise parent-snapshot overlap selection
        val secondBackup = backupRunner.run(backupRequest, onProgress = {})
        assertTrue(
            "Incremental backup failed: ${secondBackup.progress.error} / ${secondBackup.progress.finalSummary}",
            secondBackup.success
        )
        val latestSnapshotId = requireNotNull(secondBackup.progress.snapshotId)

        // Corrupt fixture data and verify in-place restore on VM #1
        assertBroadcastOk(sendFixtureBroadcast(ACTION_CORRUPT))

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
                restoreTypes = ALL_APP_RESTORE_TYPES.copy(ssaid = false),
                allowDowngrade = true,
                restoreInstallSource = true,
                selectedApps = listOf(RestoreAppSelection(FIXTURE_PKG, FIXTURE_APP_NAME))
            ),
            onProgress = {}
        )
        assertTrue(
            "In-place restore failed: ${inPlaceRestore.progress.error} / ${inPlaceRestore.progress.finalSummary}",
            inPlaceRestore.success
        )
            assertNull(inPlaceRestore.progress.error)

            assertBroadcastOk(
                sendFixtureBroadcast(
                    action = ACTION_VERIFY,
                    extras = listOf(
                        "--es", EXTRA_MANIFEST_B64, manifestB64,
                        "--ez", EXTRA_CHECK_SSAID, "false"
                    )
                )
            )
        } finally {
            app.repositoriesRepository.deleteRepository(repoPath)
            if (prevSelected != null) {
                app.repositoriesRepository.selectRepository(prevSelected)
            }
        }
    }

    @Test
    fun stage2_cleanFlashRestore() = runBlocking {
        requireE2eEnabled()
        val args = InstrumentationRegistry.getArguments()
        val repoPath = args.getString(ARG_REPO_PATH) ?: DEFAULT_REPO_PATH
        val password = args.getString(ARG_REPO_PASSWORD) ?: DEFAULT_REPO_PASSWORD
        val manifestB64 = requireNotNull(args.getString(ARG_MANIFEST_B64)) {
            "Missing instrumentation arg $ARG_MANIFEST_B64"
        }
        val expectedInstaller = args.getString(ARG_EXPECTED_INSTALLER)

        val app = targetApp()
        assertTrue("E2E test requires root shell", Shell.getShell().isRoot)
        assertFalse(
            "Fixture app must NOT be installed before clean-flash restore",
            isPackageInstalled(app, FIXTURE_PKG)
        )

        val prevSelected = app.repositoriesRepository.selectedRepository.value
        app.repositoriesRepository.deleteRepository(repoPath)
        // Adding existing repo on a clean device must recover metadata snapshot automatically
        val addState = addLocalRepo(app, repoPath, password)
        assertTrue("Failed to add existing repo on clean VM: $addState", addState is AddRepositoryState.Success)

        try {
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

        // Restore all 10 app types (including APK, install source, special access, accessibility, SSAID)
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
                restoreTypes = ALL_APP_RESTORE_TYPES,
                allowDowngrade = true,
                restoreInstallSource = true,
                selectedApps = listOf(RestoreAppSelection(FIXTURE_PKG, FIXTURE_APP_NAME))
            ),
            onProgress = {}
        )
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
        val appOpsRes = Shell.cmd("cmd appops get --user 0 ${shellQuote(FIXTURE_PKG)}").exec()
        assertTrue("cmd appops get failed: ${appOpsRes.err}", appOpsRes.isSuccess)
        val restoredOps = SpecialPermissionsParser.parseAppOpsOutput(appOpsRes.out).map { it.op }.toSet()
        assertTrue("MANAGE_EXTERNAL_STORAGE not restored: $restoredOps", "MANAGE_EXTERNAL_STORAGE" in restoredOps)
        assertTrue("GET_USAGE_STATS not restored: $restoredOps", "GET_USAGE_STATS" in restoredOps)

        val idleRes = Shell.cmd("dumpsys deviceidle whitelist").exec()
        assertTrue("dumpsys deviceidle whitelist failed", idleRes.isSuccess)
        assertTrue(
            "Battery optimization whitelist not restored for $FIXTURE_PKG",
            idleRes.out.any { it.contains(",$FIXTURE_PKG,") }
        )

        // Verify accessibility service restoration
        val a11yRes = Shell.cmd("settings get --user 0 secure enabled_accessibility_services").exec()
        assertTrue("settings get enabled_accessibility_services failed", a11yRes.isSuccess)
        val a11ySetting = a11yRes.out.joinToString("\n")
        assertTrue(
            "Accessibility service not restored in '$a11ySetting'",
            a11ySetting.contains(FIXTURE_PKG) && a11ySetting.contains(ACCESSIBILITY_CLASS_SHORT)
        )

            // Verify CE/DE/external/OBB/media data, 0600 mode, symlink, exclusions, and runtime permissions
            // Do NOT check SSAID yet — VM #2 must reboot first so SettingsProvider loads patched settings_ssaid.xml.
            assertBroadcastOk(
                sendFixtureBroadcast(
                    action = ACTION_VERIFY,
                    extras = listOf(
                        "--es", EXTRA_MANIFEST_B64, manifestB64,
                        "--ez", EXTRA_CHECK_SSAID, "false"
                    )
                )
            )
        } finally {
            app.repositoriesRepository.deleteRepository(repoPath)
            if (prevSelected != null) {
                app.repositoriesRepository.selectRepository(prevSelected)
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

    private fun sendFixtureBroadcast(action: String, extras: List<String> = emptyList()): Shell.Result {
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
        return Shell.cmd(parts.joinToString(" ")).exec()
    }

    private fun assertBroadcastOk(result: Shell.Result) {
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

        private const val DEFAULT_REPO_PATH = "/storage/emulated/0/restoid-e2e-repo"
        private const val DEFAULT_REPO_PASSWORD = "restoid-e2e-pass"

        private const val FIXTURE_PKG = "io.github.hddq.restoid.e2efixture"
        private const val FIXTURE_APP_NAME = "Restoid E2E Fixture"
        private const val ACCESSIBILITY_CLASS_SHORT = "E2eAccessibilityService"

        private const val ACTION_CORRUPT = "$FIXTURE_PKG.ACTION_CORRUPT"
        private const val ACTION_VERIFY = "$FIXTURE_PKG.ACTION_VERIFY"
        private const val EXTRA_MANIFEST_B64 = "manifest_b64"
        private const val EXTRA_CHECK_SSAID = "check_ssaid"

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
    }
}

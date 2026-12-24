package io.github.hddq.restoid.work

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.R
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.AddRepositoryState
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.util.shellQuote
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class FailedBackupRetentionInstrumentationTest {

    @Test
    fun partialBackupExitCode3DiscardsIncompleteSnapshotAndSkipsForget() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as RestoidApplication
        val testRoot = File(app.cacheDir, "failed-backup-retention-test")
        val repoDir = File(testRoot, "repo")
        val goodDir = File(testRoot, "good-data")
        val vanishingFile = File(testRoot, "vanishing.txt")
        val repoPath = repoDir.absolutePath
        val password = "test-retention-password"

        val previousSelected = app.repositoriesRepository.selectedRepository.value
        app.repositoriesRepository.deleteRepository(repoPath)
        Shell.cmd("rm -rf ${shellQuote(testRoot.absolutePath)}").exec()
        repoDir.mkdirs()
        goodDir.mkdirs()
        File(goodDir, "hello.txt").writeText("restoid-retention-test")

        try {
            val initState = addLocalRepo(app, repoPath, password, confirmInitialize = true)
            assertTrue("Failed to initialize test repo: $initState", initState is AddRepositoryState.Success)

            val backupRunner = BackupOperationRunner(
                context = app,
                repositoriesRepository = app.repositoriesRepository,
                resticBinaryManager = app.resticBinaryManager,
                resticRepository = app.resticRepository,
                appInfoRepository = app.appInfoRepository,
                operationLockManager = app.operationLockManager,
                preferencesRepository = app.preferencesRepository
            )

            // Create two good snapshots so keepLast = 1 would evict one if forget ran.
            repeat(2) { idx ->
                File(goodDir, "snap-$idx.txt").writeText("snapshot-$idx")
                val goodResult = backupRunner.run(
                    BackupWorkRequest(
                        repositoryKey = repoPath,
                        backupTypes = BackupTypeSelection(apk = false, data = false),
                        selectedPackageNames = emptyList(),
                        customDirectories = listOf(goodDir.absolutePath)
                    ),
                    onProgress = {}
                )
                assertTrue("Good backup $idx failed: ${goodResult.progress.error}", goodResult.success)
            }

            val baselineBackupSnapshots = listBackupSnapshots(app, repoPath, password)
            assertEquals("Expected 2 baseline backup snapshots", 2, baselineBackupSnapshots.size)

            // Trigger real restic exit code 3: vanishingFile exists during Stage 1 prep,
            // then disappears as soon as Stage 2 begins, so restic saves an incomplete snapshot and exits 3.
            vanishingFile.writeText("will-disappear-before-restic-reads")
            val runTasksRunner = RunTasksOperationRunner(
                context = app,
                repositoriesRepository = app.repositoriesRepository,
                resticBinaryManager = app.resticBinaryManager,
                resticRepository = app.resticRepository,
                appInfoRepository = app.appInfoRepository,
                metadataRepository = app.metadataRepository,
                operationLockManager = app.operationLockManager
            )

            val runResult = runTasksRunner.run(
                RunTasksWorkRequest(
                    repositoryKey = repoPath,
                    backupEnabled = true,
                    backupTypes = BackupTypeSelection(apk = false, data = false),
                    selectedPackageNames = emptyList(),
                    customDirectories = listOf(goodDir.absolutePath, vanishingFile.absolutePath),
                    unlockRepo = false,
                    forgetSnapshots = true,
                    pruneRepo = false,
                    checkRepo = false,
                    readData = false,
                    keepLast = 1,
                    keepDaily = 0,
                    keepWeekly = 0,
                    keepMonthly = 0
                ),
                onProgress = { progress ->
                    if (progress.stageTitle.contains("[2/") && vanishingFile.exists()) {
                        vanishingFile.delete()
                    }
                }
            )

            assertFalse("Run tasks should fail when backup exits with code 3", runResult.success)
            val summary = runResult.progress.finalSummary
            assertTrue(
                "Expected summary to confirm incomplete snapshot was discarded, got:\n$summary",
                summary.contains("Incomplete snapshot") && summary.contains("was discarded")
            )
            assertTrue(
                "Expected summary to explain forget was skipped, got:\n$summary",
                summary.contains(app.getString(R.string.run_tasks_forget_skipped_backup_failed))
            )

            val afterBackupSnapshots = listBackupSnapshots(app, repoPath, password)
            assertEquals(
                "Incomplete snapshot must be discarded and baseline snapshots must be preserved",
                baselineBackupSnapshots.map { it.id }.toSet(),
                afterBackupSnapshots.map { it.id }.toSet()
            )
        } finally {
            app.repositoriesRepository.deleteRepository(repoPath)
            if (previousSelected != null) {
                app.repositoriesRepository.selectRepository(previousSelected)
            }
            Shell.cmd("rm -rf ${shellQuote(testRoot.absolutePath)}").exec()
        }
    }

    private suspend fun listBackupSnapshots(
        app: RestoidApplication,
        repoPath: String,
        password: String
    ) = app.resticRepository.getSnapshots(repoPath, password)
        .getOrThrow()
        .filter { "backup" in it.tags }

    private suspend fun addLocalRepo(
        app: RestoidApplication,
        repoPath: String,
        password: String,
        confirmInitialize: Boolean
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
}

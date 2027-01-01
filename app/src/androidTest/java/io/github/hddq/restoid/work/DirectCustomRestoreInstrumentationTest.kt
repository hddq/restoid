package io.github.hddq.restoid.work

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.RestoidApplication
import io.github.hddq.restoid.data.AddRepositoryState
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.util.shellQuote
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DirectCustomRestoreInstrumentationTest {

    @Test
    fun verifyDirectCustomRestoreEdgeCasesEndToEnd(): Unit = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as RestoidApplication
        val previousSelected = app.repositoriesRepository.selectedRepository.value
        assumeTrue("Requires a root shell on the test device", Shell.getShell().isRoot)

        val e2eBase = "/data/local/tmp/restoid_direct_e2e"
        val e2eRepo = "$e2eBase/repo"
        val e2eExt = "/storage/emulated/0/restoid_direct_e2e_ext"
        val e2ePassword = "e2e-direct-password"

        Shell.cmd("rm -rf $e2eBase $e2eExt").exec()
        Shell.cmd("mkdir -p $e2eRepo $e2eExt/src_dir/nested $e2eExt/'Photos [2026]' $e2eBase/int_src/sub").exec()

        Shell.cmd(
            """
            (
            set -e
            printf 'v1-normal' > "$e2eExt/src_dir/normal.txt"
            printf 'v1-nested' > "$e2eExt/src_dir/nested/deep.txt"
            printf 'v1-file-over-dir' > "$e2eExt/src_dir/file_over_dir"
            mkdir -p "$e2eExt/src_dir/dir_over_file"
            printf 'v1-child' > "$e2eExt/src_dir/dir_over_file/child.txt"
            printf 'v1-single' > "$e2eExt/single.txt"
            printf 'v1-glob' > "$e2eExt/Photos [2026]/pic [1].txt"

            printf 'int-secret' > "$e2eBase/int_src/secret.conf"
            chmod 0640 "$e2eBase/int_src/secret.conf"
            chcon u:object_r:shell_data_file:s0 "$e2eBase/int_src/secret.conf"
            printf 'int-readonly' > "$e2eBase/int_src/readonly.txt"
            printf 'int-hardlink' > "$e2eBase/int_src/hardlinked.txt"
            ln -s "$e2eBase/int_src/secret.conf" "$e2eBase/int_src/link_over_dir"
            printf 'int-sub' > "$e2eBase/int_src/sub/item.txt"
            )
            """.trimIndent()
        ).exec().also { assertTrue("Fixture setup failed: ${it.err}", it.isSuccess) }

        app.repositoriesRepository.deleteRepository(e2eRepo)
        val addState = app.repositoriesRepository.addRepository(
            path = e2eRepo,
            backendType = RepositoryBackendType.LOCAL,
            password = e2ePassword,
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
            confirmInitialize = true
        )
        assertTrue("addRepository failed: $addState", addState is AddRepositoryState.Success)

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
            val backupResult = backupRunner.run(
                BackupWorkRequest(
                    repositoryKey = e2eRepo,
                    backupTypes = BackupTypeSelection(apk = false, data = false),
                    selectedPackageNames = emptyList(),
                    customDirectories = listOf(
                        "$e2eExt/src_dir",
                        "$e2eExt/single.txt",
                        "$e2eExt/Photos [2026]",
                        "$e2eBase/int_src"
                    )
                ),
                onProgress = {}
            )
            assertTrue("E2E backup failed: ${backupResult.progress.error}", backupResult.success)

            val snapshot = app.resticRepository.getSnapshots(e2eRepo, e2ePassword)
                .getOrThrow()
                .first { "backup" in it.tags }

            val restoreRunner = RestoreOperationRunner(
                context = app,
                repositoriesRepository = app.repositoriesRepository,
                resticBinaryManager = app.resticBinaryManager,
                resticRepository = app.resticRepository,
                metadataRepository = app.metadataRepository,
                operationLockManager = app.operationLockManager
            )

            val noAppTypes = RestoreTypeSelection(
                apk = false,
                data = false,
                deviceProtectedData = false,
                permissions = false,
                specialAccess = false,
                accessibility = false,
                networkPolicy = false
            )

            // 1. In-place merge + conflicts (file over non-empty dir, dir over file, glob chars, single file over non-empty dir)
            Shell.cmd(
                """
                (
                set -e
                rm -rf "$e2eExt/src_dir" "$e2eExt/single.txt" "$e2eExt/Photos [2026]"
                mkdir -p "$e2eExt/src_dir/nested" "$e2eExt/src_dir/file_over_dir/stale_sub" "$e2eExt/single.txt/stale_dir"
                printf 'corrupted' > "$e2eExt/src_dir/normal.txt"
                printf 'keep-extra' > "$e2eExt/src_dir/extra.txt"
                printf 'stale-inner' > "$e2eExt/src_dir/file_over_dir/stale_sub/old.txt"
                printf 'old-file-not-dir' > "$e2eExt/src_dir/dir_over_file"
                printf 'stale-single-inner' > "$e2eExt/single.txt/stale_dir/old.txt"
                )
                """.trimIndent()
            ).exec().also { assertTrue("Conflict setup failed: ${it.err}", it.isSuccess) }

            val stagingDir = File(app.noBackupFilesDir, "staging")
            Shell.cmd("rm -rf ${shellQuote(stagingDir.absolutePath)}").exec()
            var usedStaging = false
            val res1 = restoreRunner.run(
                RestoreWorkRequest(
                    repositoryKey = e2eRepo,
                    snapshotId = snapshot.id,
                    restoreTypes = noAppTypes,
                    allowDowngrade = false,
                    selectedApps = emptyList(),
                    selectedCustomDirectories = listOf(
                        "$e2eExt/src_dir",
                        "$e2eExt/single.txt",
                        "$e2eExt/Photos [2026]"
                    )
                ),
                onProgress = {
                    if (stagingDir.exists() && (stagingDir.list()?.isNotEmpty() == true)) {
                        usedStaging = true
                    }
                }
            )
            assertTrue("Test 1 restore failed: ${res1.progress.error}\n${res1.progress.finalSummary}", res1.success)
            assertFalse("Direct custom restore must not use staging dir", usedStaging)
            assertEquals("v1-normal", File("$e2eExt/src_dir/normal.txt").readText())
            assertEquals("keep-extra", File("$e2eExt/src_dir/extra.txt").readText())
            assertEquals("v1-nested", File("$e2eExt/src_dir/nested/deep.txt").readText())
            assertTrue(File("$e2eExt/src_dir/file_over_dir").isFile)
            assertEquals("v1-file-over-dir", File("$e2eExt/src_dir/file_over_dir").readText())
            assertTrue(File("$e2eExt/src_dir/dir_over_file").isDirectory)
            assertEquals("v1-child", File("$e2eExt/src_dir/dir_over_file/child.txt").readText())
            assertTrue(File("$e2eExt/single.txt").isFile)
            assertEquals("v1-single", File("$e2eExt/single.txt").readText())
            assertEquals("v1-glob", File("$e2eExt/Photos [2026]/pic [1].txt").readText())

            // 2. Internal root path: SELinux context + mode preservation, symlink over non-empty dir,
            //    readonly overwrite, hardlink peer protection, root symlink replacement
            Shell.cmd(
                """
                (
                set -e
                rm -rf "$e2eBase/int_src" "$e2eBase/external_untouched" "$e2eBase/hardlink_peer.txt"
                mkdir -p "$e2eBase/external_untouched"
                printf 'untouched' > "$e2eBase/external_untouched/keep.txt"
                ln -s "$e2eBase/external_untouched" "$e2eBase/int_src"
                )
                """.trimIndent()
            ).exec().also { assertTrue("Root symlink setup failed", it.isSuccess) }

            val res2a = restoreRunner.run(
                RestoreWorkRequest(
                    repositoryKey = e2eRepo,
                    snapshotId = snapshot.id,
                    restoreTypes = noAppTypes,
                    allowDowngrade = false,
                    selectedApps = emptyList(),
                    selectedCustomDirectories = listOf("$e2eBase/int_src")
                ),
                onProgress = {}
            )
            assertTrue("Test 2a (root symlink replacement) failed: ${res2a.progress.error}", res2a.success)
            assertTrue(Shell.cmd("[ -d $e2eBase/int_src ] && [ ! -L $e2eBase/int_src ]").exec().isSuccess)
            assertEquals("untouched", Shell.cmd("cat $e2eBase/external_untouched/keep.txt").exec().out.joinToString(""))
            val restoredCtx = Shell.cmd("stat -c '%C' $e2eBase/int_src/secret.conf").exec().out.firstOrNull()?.trim()
            val restoredMode = Shell.cmd("stat -c '%a' $e2eBase/int_src/secret.conf").exec().out.firstOrNull()?.trim()
            assertEquals("u:object_r:shell_data_file:s0", restoredCtx)
            assertEquals("640", restoredMode)

            Shell.cmd(
                """
                (
                set -e
                rm -rf "$e2eBase/int_src/link_over_dir" "$e2eBase/int_src/hardlinked.txt" "$e2eBase/hardlink_peer.txt"
                mkdir -p "$e2eBase/int_src/link_over_dir/nested"
                printf 'stale' > "$e2eBase/int_src/link_over_dir/nested/old.txt"
                printf 'old-ro' > "$e2eBase/int_src/readonly.txt"
                chmod 0444 "$e2eBase/int_src/readonly.txt"
                printf 'peer-original' > "$e2eBase/hardlink_peer.txt"
                ln "$e2eBase/hardlink_peer.txt" "$e2eBase/int_src/hardlinked.txt"
                )
                """.trimIndent()
            ).exec().also { assertTrue("Internal conflict setup failed: ${it.err}", it.isSuccess) }

            val res2b = restoreRunner.run(
                RestoreWorkRequest(
                    repositoryKey = e2eRepo,
                    snapshotId = snapshot.id,
                    restoreTypes = noAppTypes,
                    allowDowngrade = false,
                    selectedApps = emptyList(),
                    selectedCustomDirectories = listOf("$e2eBase/int_src")
                ),
                onProgress = {}
            )
            assertTrue("Test 2b (internal conflicts) failed: ${res2b.progress.error}", res2b.success)
            assertTrue(Shell.cmd("[ -L $e2eBase/int_src/link_over_dir ]").exec().isSuccess)
            assertEquals("int-readonly", Shell.cmd("cat $e2eBase/int_src/readonly.txt").exec().out.joinToString(""))
            assertEquals("int-hardlink", Shell.cmd("cat $e2eBase/int_src/hardlinked.txt").exec().out.joinToString(""))
            assertEquals("peer-original", Shell.cmd("cat $e2eBase/hardlink_peer.txt").exec().out.joinToString(""))

            // 3. Custom destination + preserveFullPath=true + FUSE-backed item restored to internal path (SELinux fallback)
            val customExtDest = "$e2eExt/custom_dest"
            val customIntDest = "$e2eBase/fuse_to_internal_dest"
            val res3 = restoreRunner.run(
                RestoreWorkRequest(
                    repositoryKey = e2eRepo,
                    snapshotId = snapshot.id,
                    restoreTypes = noAppTypes,
                    allowDowngrade = false,
                    selectedApps = emptyList(),
                    selectedCustomDirectories = listOf("$e2eExt/single.txt", "$e2eExt/src_dir"),
                    customDirectoryDestinations = mapOf(
                        "$e2eExt/single.txt" to customExtDest,
                        "$e2eExt/src_dir" to customIntDest
                    ),
                    preserveCustomDirectoryPaths = true
                ),
                onProgress = {}
            )
            assertTrue("Test 3 (custom dest + preserveFullPath + SELinux fallback) failed: ${res3.progress.error}", res3.success)
            assertEquals("v1-single", File("$customExtDest$e2eExt/single.txt").readText())
            assertEquals("v1-normal", Shell.cmd("cat $customIntDest$e2eExt/src_dir/normal.txt").exec().out.joinToString(""))

            // 4. Missing path in snapshot must fail cleanly (even when target exists on disk)
            Shell.cmd("printf 'preexisting' > $e2eExt/not_in_snap.txt").exec()
            val res4 = restoreRunner.run(
                RestoreWorkRequest(
                    repositoryKey = e2eRepo,
                    snapshotId = snapshot.id,
                    restoreTypes = noAppTypes,
                    allowDowngrade = false,
                    selectedApps = emptyList(),
                    selectedCustomDirectories = listOf("$e2eExt/not_in_snap.txt")
                ),
                onProgress = {}
            )
            assertFalse("Missing snapshot item must fail restore", res4.success)

            // 5. Multi-item group with 1 present + 1 missing item that already exists on disk must fail
            val res5 = restoreRunner.run(
                RestoreWorkRequest(
                    repositoryKey = e2eRepo,
                    snapshotId = snapshot.id,
                    restoreTypes = noAppTypes,
                    allowDowngrade = false,
                    selectedApps = emptyList(),
                    selectedCustomDirectories = listOf("$e2eExt/single.txt", "$e2eExt/not_in_snap.txt")
                ),
                onProgress = {}
            )
            assertFalse("Multi-item group containing missing pre-existing item must report failure", res5.success)

            // 6. Symlinked parent target directory must NOT be unlinked/replaced by restic
            Shell.cmd(
                """
                (
                set -e
                rm -rf "$e2eBase/real_parent" "$e2eBase/link_parent"
                mkdir -p "$e2eBase/real_parent"
                ln -s "$e2eBase/real_parent" "$e2eBase/link_parent"
                )
                """.trimIndent()
            ).exec().also { assertTrue("Symlink parent setup failed", it.isSuccess) }

            val res6 = restoreRunner.run(
                RestoreWorkRequest(
                    repositoryKey = e2eRepo,
                    snapshotId = snapshot.id,
                    restoreTypes = noAppTypes,
                    allowDowngrade = false,
                    selectedApps = emptyList(),
                    selectedCustomDirectories = listOf("$e2eBase/int_src"),
                    customDirectoryDestinations = mapOf("$e2eBase/int_src" to "$e2eBase/link_parent"),
                    preserveCustomDirectoryPaths = false
                ),
                onProgress = {}
            )
            assertTrue("Test 6 (symlinked parent target) failed: ${res6.progress.error}", res6.success)
            assertTrue(
                "Symlinked parent directory must remain a symlink!",
                Shell.cmd("[ -L $e2eBase/link_parent ]").exec().isSuccess
            )
            assertEquals(
                "int-secret",
                Shell.cmd("cat $e2eBase/real_parent/int_src/secret.conf").exec().out.joinToString("")
            )
        } finally {
            app.repositoriesRepository.deleteRepository(e2eRepo)
            if (previousSelected != null) {
                app.repositoriesRepository.selectRepository(previousSelected)
            }
            Shell.cmd("rm -rf $e2eBase $e2eExt").exec()
        }
    }
}

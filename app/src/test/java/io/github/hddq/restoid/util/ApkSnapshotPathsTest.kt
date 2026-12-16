package io.github.hddq.restoid.util

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.ui.shared.SnapshotPathItemType
import io.github.hddq.restoid.ui.shared.indexSnapshotPathsByPackage
import io.github.hddq.restoid.work.BackupTypeSelection
import io.github.hddq.restoid.work.RestoredApkFile
import io.github.hddq.restoid.work.generateFilePathsForApp
import io.github.hddq.restoid.work.parseRestoredApkStatOutput
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkSnapshotPathsTest {

    @Test
    fun `staging single directory maps base and split apks to stable paths across updates`() {
        val beforeUpdate = mapOf(
            "com.example.app" to listOf(
                "/data/app/~~aaa==/com.example.app-111==/base.apk",
                "/data/app/~~aaa==/com.example.app-111==/split_config.arm64_v8a.apk"
            )
        )
        val afterUpdate = mapOf(
            "com.example.app" to listOf(
                "/data/app/~~bbb==/com.example.app-222==/base.apk",
                "/data/app/~~bbb==/com.example.app-222==/split_config.arm64_v8a.apk"
            )
        )

        val (symlinksBefore, pathsBefore) = ApkSnapshotPaths.buildStagedApkRelativePaths(beforeUpdate)
        val (symlinksAfter, pathsAfter) = ApkSnapshotPaths.buildStagedApkRelativePaths(afterUpdate)

        assertEquals(
            mapOf("apks/com.example.app" to "/data/app/~~aaa==/com.example.app-111=="),
            symlinksBefore
        )
        assertEquals(
            mapOf("apks/com.example.app" to "/data/app/~~bbb==/com.example.app-222=="),
            symlinksAfter
        )
        assertEquals(
            listOf(
                "apks/com.example.app/base.apk",
                "apks/com.example.app/split_config.arm64_v8a.apk"
            ),
            pathsBefore.values.toList()
        )
        assertEquals(pathsBefore.values.toList(), pathsAfter.values.toList())
    }

    @Test
    fun `staging multiple parent directories uses indexed sub-symlinks`() {
        val input = mapOf(
            "com.example.multi" to listOf(
                "/system/app/Multi/Multi.apk",
                "/data/app/~~xyz==/com.example.multi-123==/split_feature.apk"
            )
        )

        val (symlinks, paths) = ApkSnapshotPaths.buildStagedApkRelativePaths(input)

        assertEquals(
            mapOf(
                "apks/com.example.multi/d0" to "/system/app/Multi",
                "apks/com.example.multi/d1" to "/data/app/~~xyz==/com.example.multi-123=="
            ),
            symlinks
        )
        assertEquals(
            mapOf(
                "/system/app/Multi/Multi.apk" to "apks/com.example.multi/d0/Multi.apk",
                "/data/app/~~xyz==/com.example.multi-123==/split_feature.apk" to "apks/com.example.multi/d1/split_feature.apk"
            ),
            paths
        )
    }

    @Test
    fun `matches both staged and legacy snapshot paths without prefix collisions`() {
        val stagedAbsPath = "/data/user/0/io.github.hddq.restoid/cache/restic-staging/apks/com.example.app/base.apk"
        val canonicalTreePath = "/apks/com.example.app/base.apk"
        val canonicalDirPath = "/apks/com.example.app"
        val legacyPath = "/data/app/~~aaa==/com.example.app-111=="

        assertTrue(ApkSnapshotPaths.isApkSnapshotPath(stagedAbsPath, "com.example.app"))
        assertTrue(ApkSnapshotPaths.isApkSnapshotPath(canonicalTreePath, "com.example.app"))
        assertTrue(ApkSnapshotPaths.isApkSnapshotPath(canonicalDirPath, "com.example.app"))
        assertTrue(ApkSnapshotPaths.isApkSnapshotPath(legacyPath, "com.example.app"))

        assertFalse(ApkSnapshotPaths.isApkSnapshotPath(stagedAbsPath, "com.example"))
        assertFalse(ApkSnapshotPaths.isApkSnapshotPath(canonicalTreePath, "com.example"))
        assertFalse(ApkSnapshotPaths.isApkSnapshotPath(legacyPath, "com.example"))
    }

    @Test
    fun `resolveRestoreIncludePath prefers canonical tree dir and falls back to legacy path`() {
        val newSnapshotPaths = listOf(
            "/data/user/0/io.github.hddq.restoid/cache/restic-staging/apks/com.example.app/base.apk",
            "/data/user/0/io.github.hddq.restoid/cache/restic-staging/apks/com.example.app/split_en.apk",
            "/data/user/0/com.example.app"
        )
        assertEquals(
            "/apks/com.example.app",
            ApkSnapshotPaths.resolveRestoreIncludePath(newSnapshotPaths, "com.example.app")
        )

        val legacySnapshotPaths = listOf(
            "/data/app/~~aaa==/com.example.app-111==",
            "/data/user/0/com.example.app"
        )
        assertEquals(
            "/data/app/~~aaa==/com.example.app-111==",
            ApkSnapshotPaths.resolveRestoreIncludePath(legacySnapshotPaths, "com.example.app")
        )

        assertNull(
            ApkSnapshotPaths.resolveRestoreIncludePath(listOf("/data/user/0/com.example.app"), "com.example.app")
        )
    }

    @Test
    fun `extractPackageFromSnapshotTreePath extracts package from staged tree paths`() {
        assertEquals(
            "com.example.app",
            ApkSnapshotPaths.extractPackageFromSnapshotTreePath("/apks/com.example.app/base.apk")
        )
        assertEquals(
            "com.example.app",
            ApkSnapshotPaths.extractPackageFromSnapshotTreePath("/apks/com.example.app/d0/split.apk")
        )
        assertNull(ApkSnapshotPaths.extractPackageFromSnapshotTreePath("/data/app/~~a==/com.example.app-1==/base.apk"))
        assertNull(ApkSnapshotPaths.extractPackageFromSnapshotTreePath("/apks/"))
    }

    @Test
    fun `indexSnapshotPathsByPackage classifies staged and legacy apk paths`() {
        val indexed = indexSnapshotPathsByPackage(
            listOf(
                "/data/user/0/io.github.hddq.restoid/cache/restic-staging/apks/com.example.staged/base.apk",
                "/data/user/0/io.github.hddq.restoid/cache/restic-staging/apks/com.example.staged/split_en.apk",
                "/data/user/0/com.example.staged",
                "/data/app/~~aaa==/com.example.legacy-111=="
            )
        )

        assertEquals(
            setOf(SnapshotPathItemType.APK, SnapshotPathItemType.DATA),
            indexed["com.example.staged"]
        )
        assertEquals(
            setOf(SnapshotPathItemType.APK),
            indexed["com.example.legacy"]
        )
        assertNull(indexed["io.github.hddq.restoid"])
    }

    @Test
    fun `generateFilePathsForApp returns individual apk files instead of parent directory`() {
        val dummyDrawable = object : Drawable() {
            override fun draw(canvas: Canvas) {}
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.UNKNOWN
        }
        val app = AppInfo(
            name = "Example",
            packageName = "com.example.app",
            versionName = "1.0",
            versionCode = 1L,
            icon = dummyDrawable,
            apkPaths = listOf(
                "/data/app/~~aaa==/com.example.app-111==/base.apk",
                "/data/app/~~aaa==/com.example.app-111==/split_config.arm64_v8a.apk"
            ),
            firstInstallTime = 0L
        )

        val paths = generateFilePathsForApp(
            app = app,
            backupTypes = BackupTypeSelection(
                apk = true,
                data = true,
                deviceProtectedData = false,
                externalData = false,
                obb = false,
                media = false,
                permissions = false,
                specialAccess = false,
                accessibility = false,
                ssaid = false
            ),
            currentUserId = 0
        )

        assertEquals(
            listOf(
                "/data/app/~~aaa==/com.example.app-111==/base.apk",
                "/data/app/~~aaa==/com.example.app-111==/split_config.arm64_v8a.apk",
                "/data/user/0/com.example.app"
            ),
            paths
        )
    }

    @Test
    fun `parseRestoredApkStatOutput parses sizes and paths including spaces deterministically`() {
        val parsed = parseRestoredApkStatOutput(
            listOf(
                "2048 /tmp/restore/apks/com.example.app/split config.apk",
                "1048576 /tmp/restore/apks/com.example.app/base.apk",
                "",
                "invalid line",
                "-5 /tmp/restore/apks/com.example.app/bad.apk",
                "1024 "
            )
        )

        assertEquals(
            listOf(
                RestoredApkFile(File("/tmp/restore/apks/com.example.app/base.apk"), 1048576L),
                RestoredApkFile(File("/tmp/restore/apks/com.example.app/split config.apk"), 2048L)
            ),
            parsed
        )
    }

    @Test
    fun `canonicalStagedPath maps staged external data back to its real path`() {
        assertEquals(
            "/storage/emulated/0/Android/data/com.example",
            ApkSnapshotPaths.canonicalStagedPath(
                "/data/data/io.github.hddq.restoid/no_backup/staging/restic-staging/storage/emulated/0/Android/data/com.example"
            )
        )
        assertEquals("/data/user/0/com.example", ApkSnapshotPaths.canonicalStagedPath("/data/user/0/com.example"))
    }
}

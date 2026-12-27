package io.github.hddq.restoid.data

import android.app.WallpaperManager
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

class WallpaperBackupRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeWallpaperPlatform(
        var liveWallpaper: Boolean = false,
        var storageAccess: Boolean = true,
        var rootAccess: Boolean = false,
        var setWallpaperAllowed: Boolean = true,
        var homeBytes: ByteArray? = null,
        var lockBytes: ByteArray? = null,
        var throwSecurityOnStream: Boolean = false,
        var rootHomeBytes: ByteArray? = null,
        var rootLockBytes: ByteArray? = null,
        var builtInBytes: ByteArray? = null,
        var applyReturnId: Int = 1
    ) : WallpaperPlatform {
        val applied = mutableListOf<Pair<Int, ByteArray>>()

        override fun hasLiveWallpaper(): Boolean = liveWallpaper
        override fun hasStorageAccess(): Boolean = storageAccess
        override fun hasRootAccess(): Boolean = rootAccess
        override fun isSetWallpaperAllowed(): Boolean = setWallpaperAllowed

        override fun openWallpaperStream(which: Int): InputStream? {
            if (throwSecurityOnStream) throw SecurityException("denied")
            val bytes = if (which == WallpaperManager.FLAG_LOCK) lockBytes else homeBytes
            return bytes?.let { ByteArrayInputStream(it) }
        }

        override fun copySystemWallpaperViaRoot(which: Int, destination: File): Boolean {
            val bytes = if (which == WallpaperManager.FLAG_LOCK) rootLockBytes else rootHomeBytes
            if (bytes == null) return false
            destination.writeBytes(bytes)
            return true
        }

        override fun exportBuiltInWallpaper(destination: File): Boolean {
            val bytes = builtInBytes ?: return false
            destination.writeBytes(bytes)
            return true
        }

        override fun applyWallpaperStream(input: InputStream, which: Int): Int {
            applied.add(which to input.readBytes())
            return applyReturnId
        }
    }

    @Test
    fun `export and import separate home and lock wallpapers`() = runTest {
        val homeData = byteArrayOf(1, 2, 3, 4)
        val lockData = byteArrayOf(5, 6, 7, 8, 9)
        val platform = FakeWallpaperPlatform(homeBytes = homeData, lockBytes = lockData)
        val repo = WallpaperBackupRepository(platform)
        val dir = File(tempFolder.root, "wallpaper")

        val exported = repo.exportWallpaper(dir)
        assertTrue(exported.hasHome)
        assertTrue(exported.hasLock)
        assertTrue(exported.totalSizeBytes > homeData.size + lockData.size)

        val payload = Json.decodeFromString(
            WallpaperBackupPayload.serializer(),
            File(dir, WallpaperBackupRepository.WALLPAPER_MANIFEST_FILE_NAME).readText()
        )
        assertFalse(payload.lockSharesHome)

        val imported = repo.importWallpaper(dir)
        assertTrue(imported.restoredHome)
        assertTrue(imported.restoredLock)
        assertEquals(2, platform.applied.size)
        assertEquals(WallpaperManager.FLAG_SYSTEM, platform.applied[0].first)
        assertArrayEquals(homeData, platform.applied[0].second)
        assertEquals(WallpaperManager.FLAG_LOCK, platform.applied[1].first)
        assertArrayEquals(lockData, platform.applied[1].second)
    }

    @Test
    fun `export and import shared home and lock wallpaper applies both flags`() = runTest {
        val homeData = byteArrayOf(10, 20, 30)
        val platform = FakeWallpaperPlatform(homeBytes = homeData, lockBytes = null)
        val repo = WallpaperBackupRepository(platform)
        val dir = File(tempFolder.root, "wallpaper_shared")

        val exported = repo.exportWallpaper(dir)
        assertTrue(exported.hasHome)
        assertFalse(exported.hasLock)
        assertTrue(exported.lockSharesHome)

        val imported = repo.importWallpaper(dir)
        assertTrue(imported.restoredHome)
        assertTrue(imported.restoredLock)
        assertEquals(1, platform.applied.size)
        assertEquals(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK, platform.applied[0].first)
        assertArrayEquals(homeData, platform.applied[0].second)
    }

    @Test
    fun `export fails when live wallpaper is active instead of partial backup`() = runTest {
        val platform = FakeWallpaperPlatform(liveWallpaper = true, homeBytes = byteArrayOf(1, 2))
        val repo = WallpaperBackupRepository(platform)
        val dir = File(tempFolder.root, "wallpaper_live")

        try {
            repo.exportWallpaper(dir)
            fail("Expected exportWallpaper to fail when live wallpaper is active")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Live wallpapers"))
            assertFalse(dir.exists())
        }
    }

    @Test
    fun `export falls back to built-in wallpaper when no custom wallpaper file exists`() = runTest {
        val builtInData = byteArrayOf(7, 8, 9, 10)
        val platform = FakeWallpaperPlatform(homeBytes = null, lockBytes = null, builtInBytes = builtInData)
        val repo = WallpaperBackupRepository(platform)
        val dir = File(tempFolder.root, "wallpaper_builtin")

        val exported = repo.exportWallpaper(dir)
        assertTrue(exported.hasHome)
        assertFalse(exported.hasLock)
        assertTrue(exported.lockSharesHome)
        assertArrayEquals(builtInData, File(dir, WallpaperBackupRepository.HOME_WALLPAPER_FILE_NAME).readBytes())
    }

    @Test
    fun `export fails when no static wallpaper exists`() = runTest {
        val platform = FakeWallpaperPlatform(homeBytes = null, lockBytes = null)
        val repo = WallpaperBackupRepository(platform)
        val dir = File(tempFolder.root, "wallpaper_empty")

        try {
            repo.exportWallpaper(dir)
            fail("Expected exportWallpaper to fail when no static wallpaper exists")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("No static wallpaper"))
            assertFalse(dir.exists())
        }
    }

    @Test
    fun `export falls back to root when storage access is denied`() = runTest {
        val rootHome = byteArrayOf(42, 43, 44)
        val platform = FakeWallpaperPlatform(
            storageAccess = true,
            rootAccess = true,
            throwSecurityOnStream = true,
            rootHomeBytes = rootHome
        )
        val repo = WallpaperBackupRepository(platform)
        val dir = File(tempFolder.root, "wallpaper_root")

        val exported = repo.exportWallpaper(dir)
        assertTrue(exported.hasHome)
        assertFalse(exported.hasLock)
        assertTrue(exported.lockSharesHome)
        assertArrayEquals(rootHome, File(dir, WallpaperBackupRepository.HOME_WALLPAPER_FILE_NAME).readBytes())
    }

    @Test
    fun `import fails when setting wallpaper is disallowed`() = runTest {
        val platform = FakeWallpaperPlatform(setWallpaperAllowed = false, homeBytes = byteArrayOf(1, 2))
        val repo = WallpaperBackupRepository(platform)
        val dir = File(tempFolder.root, "wallpaper_disallowed")
        repo.exportWallpaper(dir)

        try {
            repo.importWallpaper(dir)
            fail("Expected importWallpaper to fail when setting wallpaper is disallowed")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("not allowed"))
        }
    }

    @Test
    fun `import fails when setStream returns zero`() = runTest {
        val platform = FakeWallpaperPlatform(homeBytes = byteArrayOf(1, 2), applyReturnId = 0)
        val repo = WallpaperBackupRepository(platform)
        val dir = File(tempFolder.root, "wallpaper_zero_id")
        repo.exportWallpaper(dir)

        try {
            repo.importWallpaper(dir)
            fail("Expected importWallpaper to fail when setStream returns 0")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("returned 0"))
        }
    }

    @Test
    fun `import rejects manifest image name with path traversal`() = runTest {
        val platform = FakeWallpaperPlatform()
        val repo = WallpaperBackupRepository(platform)
        val outsideFile = File(tempFolder.root, "secret.png").apply { writeBytes(byteArrayOf(9, 9, 9)) }
        val dir = File(tempFolder.root, "wallpaper_traversal").apply { mkdirs() }
        File(dir, WallpaperBackupRepository.WALLPAPER_MANIFEST_FILE_NAME).writeText(
            Json.encodeToString(
                WallpaperBackupPayload.serializer(),
                WallpaperBackupPayload(
                    hasHome = true,
                    homeFileName = "../${outsideFile.name}"
                )
            )
        )

        try {
            repo.importWallpaper(dir)
            fail("Expected importWallpaper to reject path traversal")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Invalid Home wallpaper file name"))
            assertTrue(platform.applied.isEmpty())
        }
    }

    @Test
    fun `import fails with lock label when lock wallpaper setStream returns zero`() = runTest {
        val homeData = byteArrayOf(1, 2)
        val lockData = byteArrayOf(3, 4)
        var calls = 0
        val platform = object : WallpaperPlatform by FakeWallpaperPlatform(homeBytes = homeData, lockBytes = lockData) {
            override fun applyWallpaperStream(input: InputStream, which: Int): Int {
                calls++
                return if (which == WallpaperManager.FLAG_LOCK) 0 else 1
            }
        }
        val repo = WallpaperBackupRepository(platform)
        val dir = File(tempFolder.root, "wallpaper_lock_zero")
        repo.exportWallpaper(dir)

        try {
            repo.importWallpaper(dir)
            fail("Expected importWallpaper to fail when lock apply returns 0")
        } catch (e: IllegalStateException) {
            assertEquals("Failed to apply lock wallpaper (WallpaperManager returned 0)", e.message)
            assertEquals(2, calls)
        }
    }

    @Test
    fun `buildRootWallpaperCopyCommand combines both candidates into one shell command`() {
        val dst = File("/tmp/stage/wallpaper_home")
        val homeCmd = WallpaperBackupRepository.buildRootWallpaperCopyCommand(
            which = WallpaperManager.FLAG_SYSTEM,
            userId = 10,
            uid = 10234,
            destination = dst
        )
        assertTrue(homeCmd.contains("if [ -s '/data/system/users/10/wallpaper_orig' ]; then"))
        assertTrue(homeCmd.contains("elif [ -s '/data/system/users/10/wallpaper' ]; then"))
        assertTrue(homeCmd.contains("chown 10234:10234 '/tmp/stage/wallpaper_home' && chmod 600 '/tmp/stage/wallpaper_home'"))
        assertTrue(homeCmd.contains("else printf '__MISSING__\\n'; fi"))
        assertFalse(homeCmd.contains("exit "))

        val lockCmd = WallpaperBackupRepository.buildRootWallpaperCopyCommand(
            which = WallpaperManager.FLAG_LOCK,
            userId = 0,
            uid = 10001,
            destination = File("/tmp/stage/wallpaper_lock")
        )
        assertTrue(lockCmd.contains("if [ -s '/data/system/users/0/wallpaper_lock_orig' ]; then"))
        assertTrue(lockCmd.contains("elif [ -s '/data/system/users/0/wallpaper_lock' ]; then"))
    }
}

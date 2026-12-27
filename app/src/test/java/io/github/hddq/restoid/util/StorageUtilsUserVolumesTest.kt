package io.github.hddq.restoid.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageUtilsUserVolumesTest {

    @Test
    fun `discovers other mounted user storage roots from proc mounts sorted numerically`() {
        val mountLines = listOf(
            "/dev/fuse /mnt/user/10/emulated fuse rw,nosuid 0 0",
            "/dev/fuse /mnt/user/2/emulated fuse rw,nosuid 0 0",
            "/dev/fuse /mnt/user/0/emulated fuse rw,nosuid 0 0",
            "/dev/block/dm-50 /mnt/user/0/emulated/0/Android/data f2fs rw 0 0",
            "/dev/fuse /storage/emulated fuse rw,nosuid 0 0",
            "/dev/fuse /mnt/installer/0/emulated fuse rw,nosuid 0 0"
        )

        val result = StorageUtils.discoverOtherUserStorageVolumes(
            primaryPath = "/storage/emulated/10",
            currentUserId = 10,
            mountLines = mountLines
        )

        assertEquals(
            listOf(
                StorageVolumeItem(path = "/mnt/user/0/emulated/0", name = "0", isPrimary = false, userId = 0),
                StorageVolumeItem(path = "/mnt/user/2/emulated/2", name = "2", isPrimary = false, userId = 2)
            ),
            result
        )
    }

    @Test
    fun `returns empty list when only current user is mounted`() {
        val mountLines = listOf(
            "/dev/fuse /mnt/user/0/emulated fuse rw,nosuid 0 0",
            "/dev/block/dm-50 /mnt/user/0/emulated/0/Android/data f2fs rw 0 0"
        )

        val result = StorageUtils.discoverOtherUserStorageVolumes(
            primaryPath = "/storage/emulated/0/",
            currentUserId = 0,
            mountLines = mountLines
        )

        assertEquals(emptyList<StorageVolumeItem>(), result)
    }

    @Test
    fun `treats per-user emulated mount paths as external storage`() {
        assertTrue(isExternalStoragePath("/mnt/user/10/emulated"))
        assertTrue(isExternalStoragePath("/mnt/user/10/emulated/10"))
        assertTrue(isExternalStoragePath("/mnt/user/0/emulated/0/Backups"))
        assertFalse(isExternalStoragePath("/mnt/user/10/other"))
        assertFalse(isExternalStoragePath("/data/user/0"))
    }

    @Test
    fun `ShellPathResolver caches proc mounts and mount directory probes across multiple paths`() {
        var mountReads = 0
        val dirChecks = mutableMapOf<String, Int>()
        val resolver = StorageUtils.ShellPathResolver(
            isRootProvider = { true },
            currentUserIdProvider = { 0 },
            readMounts = {
                mountReads++
                listOf(
                    "/dev/block/vold/public:179_1 /mnt/media_rw/1234-ABCD exfat rw 0 0",
                    "/dev/fuse /storage/1234-ABCD fuse rw 0 0"
                )
            },
            checkDirExists = { dir ->
                dirChecks[dir] = (dirChecks[dir] ?: 0) + 1
                dir == "/mnt/media_rw/1234-ABCD" || dir == "/mnt/user/10/emulated/10"
            },
            checkPathExists = { false }
        )

        assertEquals("/mnt/media_rw/1234-ABCD/DCIM", resolver.resolve("/storage/1234-ABCD/DCIM"))
        assertEquals("/mnt/media_rw/1234-ABCD/Music", resolver.resolve("/storage/1234-ABCD/Music"))
        assertEquals("/mnt/media_rw/1234-ABCD/Docs", resolver.resolve("/storage/1234-ABCD/Docs"))
        assertEquals("/mnt/user/10/emulated/10/Download", resolver.resolve("/storage/emulated/10/Download"))
        assertEquals("/mnt/user/10/emulated/10/Pictures", resolver.resolve("/storage/emulated/10/Pictures"))

        assertEquals(1, mountReads)
        assertEquals(1, dirChecks["/mnt/media_rw/1234-ABCD"])
        assertEquals(1, dirChecks["/mnt/user/10/emulated/10"])
    }

    @Test
    fun `buildMountProbeScript batches directory and child probes into one shell conditional`() {
        val script = StorageUtils.buildMountProbeScript(
            candidates = listOf("/mnt/media_rw/1234-ABCD", "/storage/1234-ABCD"),
            relativePath = "/DCIM",
            includePathFallback = true
        )
        assertEquals(
            "if [ -d '/mnt/media_rw/1234-ABCD' ]; then echo D:0\n" +
                "elif [ -e '/mnt/media_rw/1234-ABCD/DCIM' ]; then echo E:0\n" +
                "elif [ -d '/storage/1234-ABCD' ]; then echo D:1\n" +
                "elif [ -e '/storage/1234-ABCD/DCIM' ]; then echo E:1\n" +
                "fi",
            script
        )

        val dirOnlyScript = StorageUtils.buildMountProbeScript(
            candidates = listOf("/mnt/media_rw/1234-ABCD", "/storage/1234-ABCD"),
            relativePath = "",
            includePathFallback = false,
            skipDirCheck = setOf("/mnt/media_rw/1234-ABCD")
        )
        assertEquals("if [ -d '/storage/1234-ABCD' ]; then echo D:1\nfi", dirOnlyScript)
    }

    @Test
    fun `parseMountProbeOutput parses directory and entry sentinel lines`() {
        assertEquals(MountProbeHit(0, isDirectory = true), StorageUtils.parseMountProbeOutput(listOf("D:0")))
        assertEquals(MountProbeHit(2, isDirectory = false), StorageUtils.parseMountProbeOutput(listOf("E:2")))
        assertNull(StorageUtils.parseMountProbeOutput(emptyList()))
        assertNull(StorageUtils.parseMountProbeOutput(listOf("unexpected")))
    }

    @Test
    fun `StorageUtils delegates pure path normalization to StoragePathUtils`() {
        assertEquals("/storage/emulated/0/DCIM", StoragePathUtils.normalizeDirectoryPath(" /storage/emulated/0/foo/../DCIM/ "))
        assertEquals("/storage/emulated/0/DCIM", StorageUtils.normalizeDirectoryPath(" /storage/emulated/0/foo/../DCIM/ "))
        assertNull(StorageUtils.normalizeDirectoryPath("relative/path"))
        assertNull(StorageUtils.normalizeDirectoryPath("content://com.android.externalstorage.documents/tree/primary"))
        assertEquals(
            "/storage/emulated/10/Download",
            StorageUtils.canonicalizeAndroidPath("/sdcard/Download", userId = 10, primaryStoragePath = "/storage/emulated/10")
        )
        assertEquals("/data/user/0/com.example", StoragePathUtils.canonicalizeAndroidPath("/data/data/com.example"))
    }

    @Test
    fun `resolveRootDirectoryProbe rejects missing paths and failed probes`() {
        assertTrue(StorageUtils.resolveRootDirectoryProbe(isSuccess = true, output = listOf("D"), fileName = "folder.v1"))
        assertFalse(StorageUtils.resolveRootDirectoryProbe(isSuccess = true, output = listOf("F"), fileName = "README"))
        assertFalse(StorageUtils.resolveRootDirectoryProbe(isSuccess = true, output = listOf("M"), fileName = "missing_dir"))
        assertFalse(StorageUtils.resolveRootDirectoryProbe(isSuccess = false, output = listOf("D"), fileName = "dotless"))
        assertFalse(StorageUtils.resolveRootDirectoryProbe(isSuccess = true, output = emptyList(), fileName = "dotless"))
        assertFalse(StorageUtils.resolveRootDirectoryProbe(isSuccess = true, output = listOf("unexpected"), fileName = "dotless"))
        assertTrue(StorageUtils.resolveRootDirectoryProbe(isSuccess = true, output = listOf("O"), fileName = "dotless_node"))
        assertFalse(StorageUtils.resolveRootDirectoryProbe(isSuccess = true, output = listOf("O"), fileName = "node.sock"))
    }
}

package io.github.hddq.restoid.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}

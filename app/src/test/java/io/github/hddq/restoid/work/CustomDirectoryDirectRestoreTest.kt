package io.github.hddq.restoid.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomDirectoryDirectRestoreTest {

    @Test
    fun `planDirectCustomRestores groups siblings with same parent, destination, and selinux mode`() {
        val selected = listOf(
            "/storage/emulated/0/DCIM",
            "/storage/emulated/0/Documents",
            "/storage/emulated/0/notes.txt",
            "/data/adb/modules",
            "/data/adb/service.d"
        )
        val targets = selected.associateWith { it }

        val groups = planDirectCustomRestores(selected, targets, isRoot = true)

        assertEquals(2, groups.size)

        val extGroup = groups[0]
        assertEquals("/storage/emulated/0", extGroup.sourceSubfolder)
        assertEquals("/storage/emulated/0", extGroup.targetDir)
        assertFalse(extGroup.preserveSelinuxXattr)
        assertEquals(listOf("/DCIM", "/Documents", "/notes.txt"), extGroup.items.map { it.includePattern })

        val intGroup = groups[1]
        assertEquals("/data/adb", intGroup.sourceSubfolder)
        assertEquals("/data/adb", intGroup.targetDir)
        assertTrue(intGroup.preserveSelinuxXattr)
        assertEquals(listOf("/modules", "/service.d"), intGroup.items.map { it.includePattern })
    }

    @Test
    fun `planDirectCustomRestores handles custom destinations, preserveFullPath, and rootless mode`() {
        val selected = listOf(
            "/storage/emulated/0/A/dir1",
            "/storage/emulated/0/A/file1.txt",
            "/data/local/tmp/tool"
        )
        val targets = mapOf(
            "/storage/emulated/0/A/dir1" to "/storage/emulated/0/Restored/dir1",
            "/storage/emulated/0/A/file1.txt" to "/storage/emulated/0/Restored/file1.txt",
            "/data/local/tmp/tool" to "/storage/emulated/0/Restored/data/local/tmp/tool"
        )

        val groups = planDirectCustomRestores(selected, targets, isRoot = true)

        assertEquals(2, groups.size)
        assertEquals("/storage/emulated/0/A", groups[0].sourceSubfolder)
        assertEquals("/storage/emulated/0/Restored", groups[0].targetDir)
        assertFalse(groups[0].preserveSelinuxXattr)
        assertEquals(listOf("/dir1", "/file1.txt"), groups[0].items.map { it.includePattern })

        // Internal source restored to external storage does not preserve SELinux xattrs
        assertEquals("/data/local/tmp", groups[1].sourceSubfolder)
        assertEquals("/storage/emulated/0/Restored/data/local/tmp", groups[1].targetDir)
        assertFalse(groups[1].preserveSelinuxXattr)
        assertEquals(listOf("/tool"), groups[1].items.map { it.includePattern })

        // Rootless mode never preserves SELinux xattrs even on internal targets
        val rootless = planDirectCustomRestores(
            listOf("/data/local/tmp/tool"),
            mapOf("/data/local/tmp/tool" to "/data/local/tmp/tool"),
            isRoot = false
        )
        assertFalse(rootless.single().preserveSelinuxXattr)
    }

    @Test
    fun `planDirectCustomRestores escapes glob metacharacters and handles trailing slashes`() {
        val selected = listOf("/storage/emulated/0/Photos [2026] *?/", "/topfile")
        val targets = mapOf(
            "/storage/emulated/0/Photos [2026] *?/" to "/storage/emulated/0/Out/Photos [2026] *?/",
            "/topfile" to "/Out/topfile"
        )

        val groups = planDirectCustomRestores(selected, targets, isRoot = true)

        assertEquals(2, groups.size)
        assertEquals("/storage/emulated/0", groups[0].sourceSubfolder)
        assertEquals("/storage/emulated/0/Out", groups[0].targetDir)
        assertEquals("/Photos \\[2026\\] \\*\\?", groups[0].items.single().includePattern)
        assertEquals("Photos [2026] *?", groups[0].items.single().itemName)

        assertEquals("/", groups[1].sourceSubfolder)
        assertEquals("/Out", groups[1].targetDir)
        assertEquals("/topfile", groups[1].items.single().includePattern)
    }

    @Test
    fun `planDirectCustomRestores handles root path and basename mismatch as whole-subtree restore`() {
        val selected = listOf("/", "/sdcard")
        val targets = mapOf(
            "/" to "/storage/emulated/0/FullRoot",
            "/sdcard" to "/storage/emulated/0"
        )

        val groups = planDirectCustomRestores(selected, targets, isRoot = true)

        assertEquals(2, groups.size)
        assertEquals("/", groups[0].sourceSubfolder)
        assertEquals("/storage/emulated/0/FullRoot", groups[0].targetDir)
        assertNull(groups[0].items.single().includePattern)

        assertEquals("/sdcard", groups[1].sourceSubfolder)
        assertEquals("/storage/emulated/0", groups[1].targetDir)
        assertNull(groups[1].items.single().includePattern)
    }

    @Test
    fun `parseResticRestoreErrors prefers detailed JSON error lines over generic exit_error`() {
        val lines = listOf(
            """{"message_type":"error","error":{"message":"remove /storage/emulated/0/dest/single.txt: directory not empty"},"during":"restore","item":"/single.txt"}""",
            """{"message_type":"exit_error","code":1,"message":"Fatal: There were 1 errors"}"""
        )

        val errors = parseResticRestoreErrors(lines)

        assertEquals(1, errors.size)
        assertEquals("/single.txt", errors[0].item)
        assertEquals("remove /storage/emulated/0/dest/single.txt: directory not empty", errors[0].message)
    }

    @Test
    fun `parseResticRestoreErrors falls back to exit_error when no detailed errors exist`() {
        val lines = listOf(
            """{"message_type":"exit_error","code":1,"message":"Fatal: path /missing: not found"}"""
        )

        val errors = parseResticRestoreErrors(lines)

        assertEquals(1, errors.size)
        assertNull(errors[0].item)
        assertEquals("Fatal: path /missing: not found", errors[0].message)
    }

    @Test
    fun `extractConflictingDirectoryTargets resolves safe in-scope paths and rejects unsafe or unrelated errors`() {
        val errors = listOf(
            ResticRestoreError("/single.txt", "remove /storage/emulated/0/dst/single.txt: directory not empty"),
            ResticRestoreError("/myDir/sub/link", "RemoveNode: remove /storage/emulated/0/dst/myDir/sub/link: directory not empty"),
            ResticRestoreError("/../escape", "remove /storage/emulated/0/escape: directory not empty"),
            ResticRestoreError("/otherDir/file", "remove /storage/emulated/0/dst/otherDir/file: directory not empty"),
            ResticRestoreError("/myDir/perm", "open /storage/emulated/0/dst/myDir/perm: permission denied")
        )

        val conflicts = extractConflictingDirectoryTargets(
            errors = errors,
            targetDir = "/storage/emulated/0/dst",
            allowedTargets = listOf("/storage/emulated/0/dst/single.txt", "/storage/emulated/0/dst/myDir")
        )

        assertEquals(
            listOf("/storage/emulated/0/dst/single.txt", "/storage/emulated/0/dst/myDir/sub/link"),
            conflicts
        )
    }

    @Test
    fun `attributeGroupFailureItems scopes errors to matching items or falls back to entire group`() {
        val group = CustomRestoreGroup(
            sourceSubfolder = "/storage/emulated/0",
            targetDir = "/storage/emulated/0",
            preserveSelinuxXattr = false,
            items = listOf(
                CustomRestoreItem("/storage/emulated/0/A", "/storage/emulated/0/A", "/A", "A"),
                CustomRestoreItem("/storage/emulated/0/B", "/storage/emulated/0/B", "/B", "B")
            )
        )

        assertEquals(
            setOf("/storage/emulated/0/B"),
            attributeGroupFailureItems(group, listOf(ResticRestoreError("/B/sub/file.txt", "permission denied")))
        )

        assertEquals(
            setOf("/storage/emulated/0/A", "/storage/emulated/0/B"),
            attributeGroupFailureItems(group, listOf(ResticRestoreError(null, "wrong password")))
        )

        // Plain warning lines without an item do not poison item-scoped attribution
        assertEquals(
            setOf("/storage/emulated/0/B"),
            attributeGroupFailureItems(
                group,
                listOf(
                    ResticRestoreError(null, "Warning: transient retry"),
                    ResticRestoreError("/B/sub/file.txt", "permission denied")
                )
            )
        )
    }

    @Test
    fun `parseResticRestoreErrors prefers structured JSON errors over plain warning lines`() {
        val lines = listOf(
            "Warning: rclone notice",
            """{"message_type":"error","error":{"message":"permission denied"},"during":"restore","item":"/B/file.txt"}""",
            """{"message_type":"exit_error","code":1,"message":"Fatal: There were 1 errors"}"""
        )

        val errors = parseResticRestoreErrors(lines)

        assertEquals(1, errors.size)
        assertEquals("/B/file.txt", errors[0].item)
        assertEquals("permission denied", errors[0].message)
    }

    @Test
    fun `extractCanonicalTargetDir preserves trailing spaces and rejects ambiguous output`() {
        assertEquals(
            "/storage/emulated/0/Backup ",
            extractCanonicalTargetDir(true, listOf("/storage/emulated/0/Backup "))
        )
        assertEquals(
            "/",
            extractCanonicalTargetDir(true, listOf("/"))
        )
        assertNull(extractCanonicalTargetDir(false, listOf("/storage/emulated/0/Backup")))
        assertNull(extractCanonicalTargetDir(true, emptyList()))
        assertNull(extractCanonicalTargetDir(true, listOf("/storage/emulated/0/line1", "line2")))
        assertNull(extractCanonicalTargetDir(true, listOf("relative/path")))
    }

    @Test
    fun `isFatExternalMetadataOnlyErrors matches only lchown and chmod EPERM under media_rw`() {
        val metaErrors = listOf(
            ResticRestoreError("/dir/a.txt", "lchown /mnt/media_rw/ABCD-1234/dir/a.txt: operation not permitted"),
            ResticRestoreError("/dir/a\u2028b.txt", "lchown /mnt/media_rw/ABCD-1234/dir/a\u2028b.txt: operation not permitted"),
            ResticRestoreError("/dir", "chmod /mnt/media_rw/ABCD-1234/dir: operation not permitted")
        )
        assertTrue(isFatExternalMetadataOnlyErrors("/mnt/media_rw/ABCD-1234", metaErrors))
        assertFalse(isFatExternalMetadataOnlyErrors("/data/local/tmp", metaErrors))
        assertFalse(isFatExternalMetadataOnlyErrors("/storage/emulated/0", metaErrors))
        assertFalse(isFatExternalMetadataOnlyErrors("/mnt/media_rw/ABCD-1234", emptyList()))
        assertFalse(
            isFatExternalMetadataOnlyErrors(
                "/mnt/media_rw/ABCD-1234",
                listOf(
                    ResticRestoreError(
                        "/chmod notes.txt",
                        "open /mnt/media_rw/ABCD-1234/chmod notes.txt: operation not permitted"
                    )
                )
            )
        )
        assertFalse(
            isFatExternalMetadataOnlyErrors(
                "/mnt/media_rw/ABCD-1234",
                metaErrors + ResticRestoreError("/dir/b.txt", "open /mnt/media_rw/ABCD-1234/dir/b.txt: no space left on device")
            )
        )
    }

    @Test
    fun `isAndroidAppExternalRootChild identifies Android data and obb package paths`() {
        assertTrue(isAndroidAppExternalRootChild("/storage/emulated/0/Android/data/com.example.app"))
        assertTrue(isAndroidAppExternalRootChild("/storage/emulated/0/Android/obb/com.example.app/main.obb"))
        assertTrue(isAndroidAppExternalRootChild("/sdcard/Android/data/com.example.app"))
        assertTrue(isAndroidAppExternalRootChild("/mnt/user/10/emulated/10/Android/data/com.example.app"))

        assertFalse(isAndroidAppExternalRootChild("/storage/emulated/0/Documents"))
        assertFalse(isAndroidAppExternalRootChild("/storage/emulated/0/Android/media/com.example.app"))
        assertFalse(isAndroidAppExternalRootChild("/storage/emulated/0/Android/data"))
    }
}

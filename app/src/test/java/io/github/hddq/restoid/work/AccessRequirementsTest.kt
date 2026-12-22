package io.github.hddq.restoid.work

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessRequirementsTest {

    private val allPermissions = setOf(
        Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG,
        Manifest.permission.READ_SMS, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR
    )

    private val everything = DeviceDataBackupSelection(
        contacts = true, callLogs = true, messages = true, calendar = true,
        healthConnect = true, androidSettings = true, wifiNetworks = true, wallpaper = true
    )

    private val allBackupTypes = BackupTypeSelection(externalData = true, obb = true, media = true, networkPolicy = true, softwareKeys = true)
    private val allRestoreTypes = RestoreTypeSelection(externalData = true, obb = true, media = true, ssaid = true, softwareKeys = true)

    private val backupConfig = RunTasksConfig(
        backupEnabled = true,
        selectAllApps = true,
        backupTypes = allBackupTypes,
        customDirectories = listOf("/storage/emulated/0/DCIM"),
        deviceData = everything,
        softkeystoreIdentity = true,
        checkRepo = true
    )

    private val restoreRequest = RestoreWorkRequest(
        repositoryKey = "repo",
        snapshotId = "snapshot",
        restoreTypes = allRestoreTypes,
        allowDowngrade = false,
        selectedApps = listOf(RestoreAppSelection("a", "A")),
        selectedCustomDirectories = listOf("/storage/emulated/0/DCIM"),
        softkeystoreIdentity = true,
        deviceData = DeviceDataRestoreSelection(
            contacts = true, callLogs = true, messages = true, calendar = true,
            healthConnect = true, androidSettings = true, wifiNetworks = true, wallpaper = true
        )
    )

    /** Every combination of the boolean access fields, with and without runtime permissions. */
    private val snapshots = (0 until 128).flatMap { bits ->
        fun on(bit: Int) = bits and (1 shl bit) != 0
        listOf(emptySet(), allPermissions).map { granted ->
            AccessSnapshot(
                root = on(0), shizuku = on(1), obbAccess = on(2), allFilesAccess = on(3),
                defaultSmsApp = on(4), primaryUser = on(5), softkeystore = on(6), sdk = 36, grantedPermissions = granted
            )
        }
    }

    @Test
    fun `full access misses nothing`() {
        val access = AccessSnapshot(
            root = true, shizuku = false, primaryUser = true, softkeystore = true, sdk = 36, grantedPermissions = allPermissions
        )
        assertEquals(emptyList<MissingAccess>(), backupConfig.missingAccess(access, listOf("a")))
        assertEquals(emptyList<MissingAccess>(), restoreRequest.missingAccess(access))
    }

    @Test
    fun `confirmed skips leave nothing missing for any access`() {
        snapshots.forEach { access ->
            val backupMissing = backupConfig.missingAccess(access, listOf("a"))
            val backupFiltered = backupConfig.without(backupMissing, listOf("a"))
            assertEquals(access.toString(), emptyList<MissingAccess>(), backupFiltered.missingAccess(access, listOf("a")))
            val restoreMissing = restoreRequest.missingAccess(access)
            assertEquals(access.toString(), emptyList<MissingAccess>(), restoreRequest.without(restoreMissing).missingAccess(access))
        }
    }

    @Test
    fun `missing items are exactly the unavailable ones the toggles disable`() {
        snapshots.forEach { access ->
            val backupUnavailable = AccessItem.entries.filterNot { it.isAvailable(AccessOp.Backup, access) }
            assertEquals(access.toString(), backupUnavailable, backupConfig.missingAccess(access, listOf("a")).map { it.item })
            val restoreUnavailable = AccessItem.entries.filterNot { it.isAvailable(AccessOp.Restore, access) }
            assertEquals(access.toString(), restoreUnavailable, restoreRequest.missingAccess(access).map { it.item })
        }
    }

    @Test
    fun `apps whose types all need missing access are dropped`() {
        val access = AccessSnapshot(root = false, shizuku = false)
        val dataOnly = RestoreTypeSelection(apk = false, permissions = false, specialAccess = false, accessibility = false)
        val request = RestoreWorkRequest(
            repositoryKey = "repo", snapshotId = "snapshot", restoreTypes = dataOnly, allowDowngrade = false,
            selectedApps = listOf(RestoreAppSelection("a", "A"))
        )
        val filtered = request.without(request.missingAccess(access))
        assertTrue(filtered.selectedApps.isEmpty())
        assertTrue(filtered.appRestoreTypes.isEmpty())
    }
}

package io.github.hddq.restoid.work

import android.graphics.drawable.ColorDrawable
import io.github.hddq.restoid.model.AppArchiveMetadata
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.AppMetadata
import io.github.hddq.restoid.model.ArchivedActivityMetadata
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.InstallArchivedPackagePayload
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.ui.restore.effectiveForBackupDetail
import io.github.hddq.restoid.util.LenientJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreArchivedAppTest {

    private fun detail(
        packageName: String,
        isInstalled: Boolean,
        isArchived: Boolean = false,
        hasApkBackup: Boolean = true,
        canInstallArchived: Boolean = true
    ) = BackupDetail(
        appInfo = AppInfo(
            name = packageName,
            packageName = packageName,
            versionName = "1.0",
            versionCode = 1L,
            icon = ColorDrawable(),
            apkPaths = if (isInstalled) listOf("/data/app/base.apk") else emptyList(),
            firstInstallTime = 100L,
            isArchived = isArchived
        ),
        backedUpItems = if (hasApkBackup) listOf("APK", "Data") else listOf("Data"),
        versionName = "1.0",
        versionCode = 1L,
        backupSize = 100L,
        isDowngrade = false,
        isInstalled = isInstalled,
        hasApkBackup = hasApkBackup,
        canInstallArchived = canInstallArchived
    )

    @Test
    fun effectiveForBackupDetail_keepsApkOnlyMetadataWhenAppAlreadyInstalled() {
        val types = RestoreTypes(
            apk = false,
            data = true,
            permissions = true,
            specialAccess = true,
            accessibility = true,
            networkPolicy = true,
            ssaid = true
        )

        val effective = types.effectiveForBackupDetail(detail("com.example.installed", isInstalled = true))

        assertFalse(effective.apk)
        assertTrue(effective.data)
        assertTrue(effective.permissions)
        assertTrue(effective.specialAccess)
        assertTrue(effective.accessibility)
        assertTrue(effective.networkPolicy)
        assertTrue(effective.ssaid)
    }

    @Test
    fun effectiveForBackupDetail_stripsApkOnlyMetadataWhenUninstalledAndApkUnchecked() {
        val types = RestoreTypes(
            apk = false,
            data = true,
            deviceProtectedData = true,
            permissions = true,
            specialAccess = true,
            accessibility = true,
            networkPolicy = true,
            ssaid = true,
            softwareKeys = true
        )

        val uninstalled = types.effectiveForBackupDetail(detail("com.example.missing", isInstalled = false))
        val archived = types.effectiveForBackupDetail(
            detail("com.example.archived", isInstalled = false, isArchived = true, hasApkBackup = false)
        )

        for (effective in listOf(uninstalled, archived)) {
            assertFalse(effective.apk)
            assertFalse(effective.permissions)
            assertFalse(effective.specialAccess)
            assertFalse(effective.accessibility)
            assertTrue(effective.data)
            assertTrue(effective.deviceProtectedData)
            assertTrue(effective.networkPolicy)
            assertTrue(effective.ssaid)
            assertTrue(effective.softwareKeys)
        }
    }

    @Test
    fun effectiveForBackupDetail_keepsApkOnlyMetadataWhenUninstalledAndApkChecked() {
        val types = RestoreTypes(
            apk = true,
            data = true,
            permissions = true,
            specialAccess = true,
            accessibility = true
        )

        val effective = types.effectiveForBackupDetail(
            detail("com.example.missing", isInstalled = false, hasApkBackup = true)
        )

        assertTrue(effective.apk)
        assertTrue(effective.permissions)
        assertTrue(effective.specialAccess)
        assertTrue(effective.accessibility)
    }

    @Test
    fun effectiveForBackupDetail_keepsArchivedAppOnlyForMissingAppWithoutApkOnAndroid15() {
        val archivedOnly = RestoreTypes(
            apk = false,
            data = false,
            deviceProtectedData = false,
            permissions = false,
            specialAccess = false,
            accessibility = false,
            networkPolicy = false
        )
        val missing = detail("com.example.missing", isInstalled = false)

        val effective = archivedOnly.effectiveForBackupDetail(missing, sdk = 35)
        assertTrue(effective.archivedApp)
        assertTrue(effective.anyEnabled())

        assertFalse(archivedOnly.effectiveForBackupDetail(missing, sdk = 34).archivedApp)
        assertFalse(archivedOnly.effectiveForBackupDetail(detail("com.example.installed", isInstalled = true), sdk = 35).archivedApp)
        assertFalse(archivedOnly.copy(apk = true).effectiveForBackupDetail(missing, sdk = 35).archivedApp)
        assertFalse(
            archivedOnly.effectiveForBackupDetail(detail("com.example.old", isInstalled = false, canInstallArchived = false), sdk = 35).archivedApp
        )
        assertTrue(
            archivedOnly.copy(apk = true)
                .effectiveForBackupDetail(detail("com.example.noapk", isInstalled = false, hasApkBackup = false), sdk = 35)
                .archivedApp
        )
    }

    @Test
    fun buildInstallArchivedPayloadJson_roundTripsArchiveMetadata() {
        val archiveInfo = AppArchiveMetadata(
            signingSchemeVersion = 2,
            apkContentsSigners = listOf("AQID"),
            signingCertificateHistory = listOf("BAUG"),
            targetSdkVersion = 35,
            launcherActivities = listOf(
                ArchivedActivityMetadata(
                    componentName = "com.example.app/.MainActivity",
                    label = "Example"
                )
            ),
            defaultToDeviceProtectedStorage = "false"
        )

        val raw = buildInstallArchivedPayloadJson(
            userId = 0,
            packageName = "com.example.app",
            installerPackageName = "org.fdroid.basic",
            packageSource = 2,
            versionCode = 42L,
            archiveInfo = archiveInfo
        )

        val decoded = LenientJson.decodeFromString(InstallArchivedPackagePayload.serializer(), raw)
        assertEquals(0, decoded.userId)
        assertEquals("com.example.app", decoded.packageName)
        assertEquals("org.fdroid.basic", decoded.installerPackageName)
        assertEquals(2, decoded.packageSource)
        assertEquals(42L, decoded.versionCode)
        assertEquals(archiveInfo, decoded.archiveInfo)
    }

    @Test
    fun appMetadata_withoutArchiveInfoRemainsReadable() {
        val legacyJson = """{"size":10,"types":["data"],"versionCode":1,"versionName":"1.0"}"""
        val decoded = LenientJson.decodeFromString(AppMetadata.serializer(), legacyJson)
        assertNull(decoded.archiveInfo)
    }
}

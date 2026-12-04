package io.github.hddq.restoid.work

import io.github.hddq.restoid.model.AppMetadata
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallSourceRestoreTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun buildInstallCreateCommands_disabledOption_usesBaseCommandOnly() {
        val commands = buildInstallCreateCommands(
            targetUserId = 0,
            allowDowngrade = true,
            restoreInstallSource = false,
            installerPackageName = "com.android.vending",
            packageSource = 2,
            sdkInt = 34
        )

        assertEquals(
            listOf("pm install-create --user 0 -r -d"),
            commands
        )
    }

    @Test
    fun buildInstallCreateCommands_api33Plus_includesPackageSourceAndFallbacks() {
        val commands = buildInstallCreateCommands(
            targetUserId = 10,
            allowDowngrade = false,
            restoreInstallSource = true,
            installerPackageName = "com.android.vending",
            packageSource = 2,
            sdkInt = 33
        )

        assertEquals(
            listOf(
                "pm install-create --user 10 -r -i 'com.android.vending' --package-source 2",
                "pm install-create --user 10 -r -i 'com.android.vending'",
                "pm install-create --user 10 -r"
            ),
            commands
        )
    }

    @Test
    fun buildInstallCreateCommands_belowApi33_omitsPackageSource() {
        val commands = buildInstallCreateCommands(
            targetUserId = 0,
            allowDowngrade = false,
            restoreInstallSource = true,
            installerPackageName = "org.fdroid.fdroid",
            packageSource = 2,
            sdkInt = 32
        )

        assertEquals(
            listOf(
                "pm install-create --user 0 -r -i 'org.fdroid.fdroid'",
                "pm install-create --user 0 -r"
            ),
            commands
        )
    }

    @Test
    fun buildInstallCreateCommands_blankInstallerAndUnspecifiedSource_usesBaseCommandOnly() {
        val commands = buildInstallCreateCommands(
            targetUserId = 0,
            allowDowngrade = false,
            restoreInstallSource = true,
            installerPackageName = "   ",
            packageSource = 0,
            sdkInt = 35
        )

        assertEquals(
            listOf("pm install-create --user 0 -r"),
            commands
        )
    }

    @Test
    fun appMetadata_serializesInstallSourceAndHandlesLegacyJson() {
        val modern = AppMetadata(
            size = 1024L,
            types = listOf("apk"),
            versionCode = 42L,
            versionName = "1.2.3",
            appName = "Example",
            installerPackageName = "com.android.vending",
            packageSource = 2
        )

        val decoded = json.decodeFromString<AppMetadata>(json.encodeToString(modern))
        assertEquals("com.android.vending", decoded.installerPackageName)
        assertEquals(2, decoded.packageSource)

        val legacyJson = """
            {
                "size": 1024,
                "types": ["apk"],
                "versionCode": 42,
                "versionName": "1.2.3"
            }
        """.trimIndent()
        val legacyDecoded = json.decodeFromString<AppMetadata>(legacyJson)
        assertNull(legacyDecoded.installerPackageName)
        assertNull(legacyDecoded.packageSource)
    }

    @Test
    fun restoreWorkRequest_backwardCompatibility_defaultsRestoreInstallSourceTrue() {
        val legacyJson = """
            {
                "repositoryKey": "local:/repo",
                "snapshotId": "abcdef12",
                "restoreTypes": {},
                "allowDowngrade": false,
                "selectedApps": []
            }
        """.trimIndent()

        val decoded = json.decodeFromString<RestoreWorkRequest>(legacyJson)
        assertTrue(decoded.restoreInstallSource)
    }
}

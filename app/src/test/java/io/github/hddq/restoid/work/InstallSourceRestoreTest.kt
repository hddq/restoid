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
    fun buildInstallCreateCommands_disabledOption_api33_usesBaseCommandOnly() {
        val commands = buildInstallCreateCommands(
            targetUserId = 0,
            allowDowngrade = true,
            restoreInstallSource = false,
            installerPackageName = "com.android.vending",
            packageSource = 2,
            sdkInt = 33
        )

        assertEquals(
            listOf("pm install-create --user 0 -r -d"),
            commands
        )
    }

    @Test
    fun buildInstallCreateCommands_disabledOption_api34Plus_includesBypassFlagWithFallback() {
        val commands = buildInstallCreateCommands(
            targetUserId = 0,
            allowDowngrade = true,
            restoreInstallSource = false,
            installerPackageName = "com.android.vending",
            packageSource = 2,
            sdkInt = 34
        )

        assertEquals(
            listOf(
                "pm install-create --user 0 -r -d --bypass-low-target-sdk-block",
                "pm install-create --user 0 -r -d"
            ),
            commands
        )
    }

    @Test
    fun buildInstallCreateCommands_api33_includesPackageSourceAndFallbacksWithoutBypassFlag() {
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
    fun buildInstallCreateCommands_api34Plus_includesBypassFlagBeforeNonBypassFallbacks() {
        val commands = buildInstallCreateCommands(
            targetUserId = 10,
            allowDowngrade = false,
            restoreInstallSource = true,
            installerPackageName = "com.android.vending",
            packageSource = 2,
            sdkInt = 34
        )

        assertEquals(
            listOf(
                "pm install-create --user 10 -r --bypass-low-target-sdk-block -i 'com.android.vending' --package-source 2",
                "pm install-create --user 10 -r --bypass-low-target-sdk-block -i 'com.android.vending'",
                "pm install-create --user 10 -r --bypass-low-target-sdk-block",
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
    fun buildInstallCreateCommands_blankInstallerAndUnspecifiedSource_api35_usesBypassAndBaseFallback() {
        val commands = buildInstallCreateCommands(
            targetUserId = 0,
            allowDowngrade = false,
            restoreInstallSource = true,
            installerPackageName = "   ",
            packageSource = 0,
            sdkInt = 35
        )

        assertEquals(
            listOf(
                "pm install-create --user 0 -r --bypass-low-target-sdk-block",
                "pm install-create --user 0 -r"
            ),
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

    @Test
    fun createInstallSession_immediateSuccess_stopsAfterFirstCommand() {
        val commands = listOf(
            "pm install-create --user 0 -r -i 'com.android.vending' --package-source 2",
            "pm install-create --user 0 -r -i 'com.android.vending'",
            "pm install-create --user 0 -r"
        )
        val executed = mutableListOf<String>()

        val sessionId = createInstallSession(commands, "com.example.app") { cmd ->
            executed.add(cmd)
            true to listOf("Success: created install session [12345]")
        }

        assertEquals("12345", sessionId)
        assertEquals(listOf(commands[0]), executed)
    }

    @Test
    fun createInstallSession_failureThenSuccess_fallsBackAndStopsOnSuccess() {
        val commands = listOf(
            "pm install-create --user 0 -r -i 'com.android.vending' --package-source 2",
            "pm install-create --user 0 -r -i 'com.android.vending'",
            "pm install-create --user 0 -r"
        )
        val executed = mutableListOf<String>()

        val sessionId = createInstallSession(commands, "com.example.app") { cmd ->
            executed.add(cmd)
            when (executed.size) {
                1 -> false to listOf("Error: unknown option --package-source")
                else -> true to listOf("Success: created install session [67890]")
            }
        }

        assertEquals("67890", sessionId)
        assertEquals(commands.take(2), executed)
    }

    @Test
    fun createInstallSession_allAttemptsFail_returnsNullAfterTryingAll() {
        val commands = listOf(
            "pm install-create --user 0 -r -i 'com.android.vending'",
            "pm install-create --user 0 -r"
        )
        val executed = mutableListOf<String>()

        val sessionId = createInstallSession(commands, "com.example.app") { cmd ->
            executed.add(cmd)
            false to emptyList()
        }

        assertNull(sessionId)
        assertEquals(commands, executed)
    }

    @Test
    fun createInstallSession_bypassFlagRejected_fallsBackToNonBypassCommandWithInstallSource() {
        val commands = buildInstallCreateCommands(
            targetUserId = 0,
            allowDowngrade = false,
            restoreInstallSource = true,
            installerPackageName = "com.android.vending",
            packageSource = 2,
            sdkInt = 34
        )
        val executed = mutableListOf<String>()

        val sessionId = createInstallSession(commands, "com.example.app") { cmd ->
            executed.add(cmd)
            if (cmd.contains("--bypass-low-target-sdk-block")) {
                false to listOf("Error: unknown option --bypass-low-target-sdk-block")
            } else {
                true to listOf("Success: created install session [54321]")
            }
        }

        assertEquals("54321", sessionId)
        assertEquals(commands.take(4), executed)
        assertEquals(
            "pm install-create --user 0 -r -i 'com.android.vending' --package-source 2",
            executed.last()
        )
    }
}

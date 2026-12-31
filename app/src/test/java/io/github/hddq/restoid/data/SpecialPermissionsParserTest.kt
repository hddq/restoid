package io.github.hddq.restoid.data

import io.github.hddq.restoid.model.AppMetadata
import io.github.hddq.restoid.model.AppOpPermission
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.SpecialAccessMetadata
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.ui.restore.toUiModel
import io.github.hddq.restoid.ui.shared.BackupTypes
import io.github.hddq.restoid.ui.shared.toUiModel
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpecialPermissionsParserTest {

    @Test
    fun parseAppOpsOutput_handlesSingleLineAndSectionUidModesAndFiltersNonSpecialOps() {
        val output = listOf(
            "Uid mode: MANAGE_EXTERNAL_STORAGE: allow; time=+5m12s ago",
            "Uid mode:",
            "  SCHEDULE_EXACT_ALARM: allow",
            "  CAMERA: allow; time=+1m ago",
            "SYSTEM_ALERT_WINDOW: allow; time=+2s100ms ago",
            "WRITE_SETTINGS: ignore; rejectTime=+30s ago",
            "REQUEST_INSTALL_PACKAGES: default",
            "ACCESS_RESTRICTED_SETTINGS: allow",
            "TOAST_WINDOW: allow; duration=+2s"
        )

        val parsed = SpecialPermissionsParser.parseAppOpsOutput(output)

        assertEquals(
            listOf(
                AppOpPermission(op = "ACCESS_RESTRICTED_SETTINGS", isUidMode = false),
                AppOpPermission(op = "MANAGE_EXTERNAL_STORAGE", isUidMode = true),
                AppOpPermission(op = "SCHEDULE_EXACT_ALARM", isUidMode = true),
                AppOpPermission(op = "SYSTEM_ALERT_WINDOW", isUidMode = false)
            ),
            parsed
        )
    }

    @Test
    fun parseAppOpsOutput_handlesNoOperationsOrEmpty() {
        val output = listOf(
            "No operations.",
            "Default mode: allow"
        )

        assertEquals(emptyList<AppOpPermission>(), SpecialPermissionsParser.parseAppOpsOutput(output))
    }

    @Test
    fun parseColonSeparatedSetting_andGroupComponents() {
        assertEquals(emptyList<String>(), SpecialPermissionsParser.parseColonSeparatedSetting("null"))
        assertEquals(emptyList<String>(), SpecialPermissionsParser.parseColonSeparatedSetting("  "))

        val parsed = SpecialPermissionsParser.parseColonSeparatedSetting(
            "com.a/.ServiceOne:com.b/com.b.ServiceTwo::null"
        )
        assertEquals(listOf("com.a/.ServiceOne", "com.b/com.b.ServiceTwo"), parsed)

        val grouped = SpecialPermissionsParser.groupComponentsByPackage(
            parsed + listOf("com.a/.ServiceOne", "invalidEntry", "com.a/com.a.Other")
        )
        assertEquals(
            mapOf(
                "com.a" to listOf("com.a/.ServiceOne", "com.a/com.a.Other"),
                "com.b" to listOf("com.b/com.b.ServiceTwo")
            ),
            grouped
        )
    }

    @Test
    fun parseDeviceIdleWhitelist_extractsOnlyUserWhitelistedPackages() {
        val csvLines = listOf(
            "system-excidle,com.android.shell,2000",
            "system,com.google.android.gms,10012",
            "user,com.example.sync,10234",
            "user,org.example.backup,10250"
        )
        assertEquals(
            setOf("com.example.sync", "org.example.backup"),
            SpecialPermissionsParser.parseDeviceIdleWhitelist(csvLines)
        )

        val sectionLines = listOf(
            "Whitelist system apps:",
            "  com.android.providers.downloads",
            "Whitelist user apps:",
            "  com.example.alpha",
            "  com.example.beta"
        )
        assertEquals(
            setOf("com.example.alpha", "com.example.beta"),
            SpecialPermissionsParser.parseDeviceIdleWhitelist(sectionLines)
        )
    }

    @Test
    fun mergeColonSeparatedComponents_appendsWithoutDuplicatingShortOrFullNames() {
        val merged = SpecialPermissionsParser.mergeColonSeparatedComponents(
            existingRaw = "com.keepass/.AutofillService:com.other/com.other.AccService",
            componentsToAdd = listOf(
                "com.keepass/com.keepass.AutofillService",
                "com.newapp/.MyAccessibilityService"
            )
        )

        assertEquals(
            "com.keepass/.AutofillService:com.other/com.other.AccService:com.newapp/.MyAccessibilityService",
            merged
        )

        assertEquals(
            "com.newapp/.MyAccessibilityService",
            SpecialPermissionsParser.mergeColonSeparatedComponents(
                existingRaw = "null",
                componentsToAdd = listOf("com.newapp/.MyAccessibilityService")
            )
        )
    }

    @Test
    fun metadataSerialization_isBackwardCompatibleAndTracksFlags() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyJson = """
            {
              "apps": {
                "com.legacy": {
                  "size": 1024,
                  "types": ["apk", "permissions"],
                  "versionCode": 10,
                  "versionName": "1.0",
                  "grantedRuntimePermissions": ["android.permission.CAMERA"]
                }
              }
            }
        """.trimIndent()

        val legacyDecoded = json.decodeFromString<RestoidMetadata>(legacyJson)
        val legacyApp = legacyDecoded.apps.getValue("com.legacy")
        assertNull(legacyApp.specialAccess)
        assertFalse(legacyApp.hasSpecialAccessBackup())
        assertFalse(legacyApp.hasAccessibilityBackup())

        val modern = RestoidMetadata(
            apps = mapOf(
                "com.modern" to AppMetadata(
                    size = 0L,
                    types = listOf("permissions", "special_access", "accessibility"),
                    versionCode = 20L,
                    versionName = "2.0",
                    specialAccess = SpecialAccessMetadata(
                        allowedAppOps = listOf(AppOpPermission("MANAGE_EXTERNAL_STORAGE", isUidMode = true)),
                        activeDeviceAdmins = listOf("com.modern/.AdminReceiver"),
                        enabledNotificationListeners = listOf("com.modern/.Listener"),
                        notificationPolicyAccess = true,
                        ignoringBatteryOptimizations = true
                    ),
                    enabledAccessibilityServices = listOf("com.modern/.AccService")
                )
            )
        )
        val roundTripped = json.decodeFromString<RestoidMetadata>(json.encodeToString(modern))
        val modernApp = roundTripped.apps.getValue("com.modern")
        assertTrue(modernApp.hasSpecialAccessBackup())
        assertTrue(modernApp.hasAccessibilityBackup())

        val legacyBackupTypes = json.decodeFromString<BackupTypes>("""{"apk":true,"permissions":false}""")
        assertFalse(legacyBackupTypes.permissions)
        assertTrue(legacyBackupTypes.specialAccess)
        assertTrue(legacyBackupTypes.accessibility)
    }

    @Test
    fun partitionComponentsByPackage_rejectsMismatchedAndMalformedComponents() {
        val (matching, mismatched) = SpecialPermissionsParser.partitionComponentsByPackage(
            components = listOf(
                "com.example/.ServiceOne",
                "com.example/com.example.ServiceTwo",
                "com.other/.ForeignService",
                "com.example.suffix/.Trick",
                "com.example/",
                "com.example/.Bad/Extra",
                "com.example/.Bad Service"
            ),
            packageName = "com.example"
        )

        assertEquals(
            listOf("com.example/.ServiceOne", "com.example/com.example.ServiceTwo"),
            matching
        )
        assertEquals(
            listOf(
                "com.other/.ForeignService",
                "com.example.suffix/.Trick",
                "com.example/",
                "com.example/.Bad/Extra",
                "com.example/.Bad Service"
            ),
            mismatched
        )
    }

    @Test
    fun backupAndRestoreTypeConversions_preserveDisabledFlagsInRoundTrip() {
        val disabledRestore = RestoreTypes(
            apk = false,
            archivedApp = false,
            data = false,
            deviceProtectedData = false,
            externalData = false,
            obb = false,
            media = false,
            permissions = false,
            specialAccess = false,
            accessibility = false,
            networkPolicy = false,
            ssaid = false
        )
        assertEquals(disabledRestore, disabledRestore.toSelection().toUiModel())
        assertFalse(disabledRestore.anyEnabled())

        val partialRestore = RestoreTypes(permissions = false, specialAccess = false, accessibility = true, networkPolicy = false, ssaid = true)
        assertEquals(partialRestore, partialRestore.toSelection().toUiModel())

        val disabledBackup = BackupTypes(
            apk = false,
            data = false,
            deviceProtectedData = false,
            externalData = false,
            obb = false,
            media = false,
            permissions = false,
            specialAccess = false,
            accessibility = false,
            networkPolicy = false,
            ssaid = false
        )
        assertEquals(disabledBackup, disabledBackup.toSelection().toUiModel())
        assertFalse(disabledBackup.anyEnabled())
    }

    @Test
    fun parseDumpsysUid_handlesSystemAppSandboxAndIsolatedFormats() {
        assertEquals(0, SpecialPermissionsParser.parseDumpsysUid("0"))
        assertEquals(1000, SpecialPermissionsParser.parseDumpsysUid("1000"))
        assertEquals(10523, SpecialPermissionsParser.parseDumpsysUid("u0a523"))
        assertEquals(1001001, SpecialPermissionsParser.parseDumpsysUid("u10s1001"))
        assertEquals(1010523, SpecialPermissionsParser.parseDumpsysUid("u10a523"))
        assertEquals(1120534, SpecialPermissionsParser.parseDumpsysUid("u11a10534"))
        assertEquals(99005, SpecialPermissionsParser.parseDumpsysUid("u0i5"))
        assertEquals(90002, SpecialPermissionsParser.parseDumpsysUid("u0ai2"))
        assertNull(SpecialPermissionsParser.parseDumpsysUid("invalid"))
        assertNull(SpecialPermissionsParser.parseDumpsysUid(""))
    }

    @Test
    fun parseDumpsysAppOps_filtersByUserDistinguishesUidVsPackageModeAndStopsAtHistory() {
        val lines = listOf(
            "AppOps Service state:",
            "AppOps Uid Op State",
            "  Uid 1000:",
            "    Package com.android.settings:",
            "      WRITE_SETTINGS (allow): ",
            "  Uid u0a523:",
            "      COARSE_LOCATION: mode=ignore",
            "      MANAGE_EXTERNAL_STORAGE: mode=allow",
            "      CAMERA: mode=allow",
            "    Package org.swiftapps.swiftbackup:",
            "      WAKE_LOCK (allow): ",
            "      MANAGE_EXTERNAL_STORAGE (allow): ",
            "      SCHEDULE_EXACT_ALARM (allow): ",
            "      ACCESS_RESTRICTED_SETTINGS (default): ",
            "  Uid u0a600:",
            "      GET_USAGE_STATS: mode=allow",
            "  Uid u10a523:",
            "      SYSTEM_ALERT_WINDOW: mode=allow",
            "    Package org.swiftapps.swiftbackup:",
            "      REQUEST_INSTALL_PACKAGES (allow): ",
            "History:  mode=HISTORICAL_MODE_ENABLED_ACTIVE",
            "  Uid u0a999:",
            "    Package com.should.ignore:",
            "      MANAGE_EXTERNAL_STORAGE (allow): "
        )

        val user0 = SpecialPermissionsParser.parseDumpsysAppOps(lines, userId = 0)
        assertNotNull(user0)
        user0!!

        // UID mode takes precedence when op is allowed in both UID and package mode
        assertEquals(
            listOf(
                AppOpPermission("MANAGE_EXTERNAL_STORAGE", isUidMode = true),
                AppOpPermission("SCHEDULE_EXACT_ALARM", isUidMode = false)
            ),
            SpecialPermissionsParser.resolveAllowedAppOps(
                packageName = "org.swiftapps.swiftbackup",
                packageUid = user0.uidByPackage["org.swiftapps.swiftbackup"],
                preloaded = user0
            )
        )

        // Package with ONLY a UID-mode allow (no Package line under Uid u0a600) resolves via UID
        assertEquals(
            listOf(AppOpPermission("GET_USAGE_STATS", isUidMode = true)),
            SpecialPermissionsParser.resolveAllowedAppOps(
                packageName = "com.uidonly.app",
                packageUid = 10600,
                preloaded = user0
            )
        )

        // System UID 1000 belongs to user 0
        assertEquals(
            listOf(AppOpPermission("WRITE_SETTINGS", isUidMode = false)),
            SpecialPermissionsParser.resolveAllowedAppOps(
                packageName = "com.android.settings",
                packageUid = user0.uidByPackage["com.android.settings"],
                preloaded = user0
            )
        )

        // History section must not be parsed
        assertEquals(
            emptyList<AppOpPermission>(),
            SpecialPermissionsParser.resolveAllowedAppOps(
                packageName = "com.should.ignore",
                packageUid = user0.uidByPackage["com.should.ignore"],
                preloaded = user0
            )
        )

        // User 10 sees only user 10's ops
        val user10 = SpecialPermissionsParser.parseDumpsysAppOps(lines, userId = 10)
        assertNotNull(user10)
        assertEquals(
            listOf(
                AppOpPermission("REQUEST_INSTALL_PACKAGES", isUidMode = false),
                AppOpPermission("SYSTEM_ALERT_WINDOW", isUidMode = true)
            ),
            SpecialPermissionsParser.resolveAllowedAppOps(
                packageName = "org.swiftapps.swiftbackup",
                packageUid = user10!!.uidByPackage["org.swiftapps.swiftbackup"],
                preloaded = user10
            )
        )
    }

    @Test
    fun parseDumpsysAppOps_returnsNullForInvalidOrErrorOutput() {
        assertNull(SpecialPermissionsParser.parseDumpsysAppOps(emptyList(), userId = 0))
        assertNull(
            SpecialPermissionsParser.parseDumpsysAppOps(
                listOf("Unknown option: --mode"),
                userId = 0
            )
        )
        assertNull(
            SpecialPermissionsParser.parseDumpsysAppOps(
                listOf("Permission Denial: can't dump appops from from pid=123"),
                userId = 0
            )
        )
    }

    @Test
    fun preloadAppOps_fallsBackFromModeAllowToUnfilteredDumpsysAndReturnsNullOnFailure() {
        val validDump = listOf(
            "AppOps Service state:",
            "  Uid u0a10:",
            "    Package com.example.app:",
            "      SYSTEM_ALERT_WINDOW (allow): "
        )

        // 1. Succeeds on first command (--mode allow) without running fallback
        val firstCalls = mutableListOf<String>()
        val first = preloadAppOps(userId = 0) { cmd ->
            firstCalls.add(cmd)
            CommandResult(code = 0, out = validDump, err = emptyList())
        }
        assertNotNull(first)
        assertEquals(1, firstCalls.size)
        assertTrue(firstCalls[0].contains("--mode allow"))

        // 2. Falls back to unfiltered dumpsys when --mode allow fails
        val fallbackCalls = mutableListOf<String>()
        val fallback = preloadAppOps(userId = 0) { cmd ->
            fallbackCalls.add(cmd)
            if (cmd.contains("--mode allow")) {
                CommandResult(code = 1, out = emptyList(), err = listOf("Unknown option: --mode"))
            } else {
                CommandResult(code = 0, out = validDump, err = emptyList())
            }
        }
        assertNotNull(fallback)
        assertEquals(2, fallbackCalls.size)
        assertTrue(fallbackCalls[0].contains("--mode allow"))
        assertFalse(fallbackCalls[1].contains("--mode allow"))

        // 3. Returns null when both dumpsys commands fail (so collectSpecialAccess falls back to cmd appops get)
        val failed = preloadAppOps(userId = 0) {
            CommandResult(code = 1, out = emptyList(), err = listOf("Permission Denial"))
        }
        assertNull(failed)
    }

    @Test
    fun parseDumpsysAppOps_andPreloadAppOps_rejectTimedOutDumps() {
        val timedOutOut = listOf(
            "AppOps Service state:",
            "  Uid u0a10:",
            "    Package com.example.app:",
            "      SYSTEM_ALERT_WINDOW (allow): ",
            "*** SERVICE 'appops' DUMP TIMEOUT (10000ms) EXPIRED ***"
        )
        assertNull(SpecialPermissionsParser.parseDumpsysAppOps(timedOutOut, userId = 0))

        // Timed out on stdout: preloadAppOps must retain DUMP TIMEOUT in its grep filter and reject it
        val stdoutTimeoutCmds = mutableListOf<String>()
        val stdoutTimeout = preloadAppOps(userId = 0) { cmd ->
            stdoutTimeoutCmds.add(cmd)
            CommandResult(code = 0, out = timedOutOut, err = emptyList())
        }
        assertNull(stdoutTimeout)
        assertTrue(stdoutTimeoutCmds.all { it.contains("DUMP TIMEOUT") })

        // Timed out on stderr: preloadAppOps must also reject even if stdout looked valid
        val validDump = listOf(
            "AppOps Service state:",
            "  Uid u0a10:",
            "    Package com.example.app:",
            "      SYSTEM_ALERT_WINDOW (allow): "
        )
        val stderrTimeout = preloadAppOps(userId = 0) {
            CommandResult(
                code = 0,
                out = validDump,
                err = listOf("*** SERVICE 'appops' DUMP TIMEOUT (10000ms) EXPIRED ***")
            )
        }
        assertNull(stderrTimeout)
    }

    @Test
    fun restoreSpecialAccess_batchesAllCommandsInOneShellCallAndPreservesPerItemFailures() {
        val executedCommands = mutableListOf<String>()
        val cmdInvocations = mutableListOf<String>()
        val runner = CommandRunner { cmd ->
            executedCommands.add(cmd)
            val logFile = java.io.File.createTempFile("appops_stub_", ".log")
            try {
                // Execute via /bin/sh using stubbed commands to test real shell control flow
                val stubbed = """
                    cmd() {
                      echo "${'$'}*" >> '${logFile.absolutePath}'
                      if [ "${'$'}1" = "appops" ] && [ "${'$'}5" = "--uid" ]; then
                        echo "uid mode unsupported" >&2
                        return 1
                      fi
                      if [ "${'$'}1" = "notification" ] && [ "${'$'}2" = "allow_dnd" ]; then
                        echo "dnd denied" >&2
                        return 1
                      fi
                      return 0
                    }
                    dumpsys() { return 0; }
                    dpm() { echo "admin error" >&2; return 1; }
                    $cmd
                """.trimIndent()
                val proc = ProcessBuilder("/bin/sh", "-c", stubbed).start()
                val out = proc.inputStream.bufferedReader().readLines()
                val err = proc.errorStream.bufferedReader().readLines()
                val code = proc.waitFor()
                cmdInvocations.addAll(logFile.readLines())
                CommandResult(code, out, err)
            } finally {
                logFile.delete()
            }
        }

        val manager = SpecialPermissionsManager(context = DummyContext, commandRunner = runner)
        val failures = manager.restoreSpecialAccess(
            packageName = "com.example.app",
            userId = 0,
            specialAccess = SpecialAccessMetadata(
                allowedAppOps = listOf(
                    AppOpPermission("MANAGE_EXTERNAL_STORAGE", isUidMode = true),
                    AppOpPermission("ACCESS_RESTRICTED_SETTINGS", isUidMode = false)
                ),
                enabledNotificationListeners = listOf(
                    "com.example.app/.Listener",
                    "com.other/.ForeignListener"
                ),
                notificationPolicyAccess = true,
                ignoringBatteryOptimizations = true,
                activeDeviceAdmins = listOf(
                    "com.example.app/.AdminReceiver",
                    "com.other/.ForeignAdmin"
                )
            )
        )

        assertEquals(1, executedCommands.size)
        // ACCESS_RESTRICTED_SETTINGS must be ordered before MANAGE_EXTERNAL_STORAGE
        assertTrue(
            executedCommands[0].indexOf("ACCESS_RESTRICTED_SETTINGS") <
                executedCommands[0].indexOf("MANAGE_EXTERNAL_STORAGE")
        )
        // Verify UID-mode attempt failed and fell back to package-mode retry
        val uidIdx = cmdInvocations.indexOfFirst {
            it == "appops set --user 0 --uid com.example.app MANAGE_EXTERNAL_STORAGE allow"
        }
        val pkgIdx = cmdInvocations.indexOfFirst {
            it == "appops set --user 0 com.example.app MANAGE_EXTERNAL_STORAGE allow"
        }
        assertTrue("Expected UID-mode appops call to be attempted: $cmdInvocations", uidIdx >= 0)
        assertTrue("Expected package-mode fallback after UID-mode failure: $cmdInvocations", pkgIdx > uidIdx)
        assertEquals(
            listOf(
                "com.other/.ForeignListener (package mismatch)",
                "DND access (dnd denied)",
                "com.other/.ForeignAdmin (package mismatch)",
                "com.example.app/.AdminReceiver (admin error)"
            ),
            failures
        )
    }

    @Test
    fun restoreSpecialAccess_fallsBackToSequentialWhenBatchFailsWithoutDoneMarker() {
        val executedCommands = mutableListOf<String>()
        val runner = CommandRunner { cmd ->
            executedCommands.add(cmd)
            if (cmd.contains(BATCH_DONE_MARKER)) {
                CommandResult(code = 1, out = emptyList(), err = listOf("bridge error"))
            } else if (cmd.contains("allow_dnd")) {
                CommandResult(code = 1, out = emptyList(), err = listOf("denied"))
            } else {
                CommandResult(code = 0, out = emptyList(), err = emptyList())
            }
        }

        val manager = SpecialPermissionsManager(context = DummyContext, commandRunner = runner)
        val failures = manager.restoreSpecialAccess(
            packageName = "com.example.app",
            userId = 0,
            specialAccess = SpecialAccessMetadata(
                allowedAppOps = listOf(AppOpPermission("SYSTEM_ALERT_WINDOW", isUidMode = false)),
                notificationPolicyAccess = true
            )
        )

        assertEquals(3, executedCommands.size)
        assertEquals(listOf("DND access (denied)"), failures)
    }

    @Test
    fun restoreAccessibilityServicesBatch_mergesAllPackagesInOneReadModifyWrite() {
        val executedCommands = mutableListOf<String>()
        val runner = CommandRunner { cmd ->
            executedCommands.add(cmd)
            when {
                cmd.contains("settings get") -> CommandResult(
                    code = 0,
                    out = listOf("com.existing/.Svc"),
                    err = emptyList()
                )
                cmd.contains(BATCH_DONE_MARKER) -> CommandResult(
                    code = 0,
                    out = listOf(BATCH_DONE_MARKER),
                    err = emptyList()
                )
                else -> CommandResult(code = 0, out = emptyList(), err = emptyList())
            }
        }

        val manager = SpecialPermissionsManager(context = DummyContext, commandRunner = runner)
        val failures = manager.restoreAccessibilityServicesBatch(
            userId = 0,
            servicesByPackage = linkedMapOf(
                "com.app.one" to listOf("com.app.one/.AccOne", "com.bad/.Wrong"),
                "com.app.two" to listOf("com.app.two/.AccTwo")
            ),
            sdkInt = 35
        )

        assertEquals(3, executedCommands.size)
        assertTrue(executedCommands[0].contains("com.app.one"))
        assertTrue(executedCommands[0].contains("com.app.two"))
        assertTrue(executedCommands[0].contains("ACCESS_RESTRICTED_SETTINGS"))
        assertTrue(executedCommands[1].startsWith("settings get --user 0 secure "))
        assertTrue(executedCommands[2].contains("com.existing/.Svc:com.app.one/.AccOne:com.app.two/.AccTwo"))
        assertTrue(executedCommands[2].contains("accessibility_enabled 1"))
        assertEquals(
            mapOf("com.app.one" to listOf("com.bad/.Wrong (package mismatch)")),
            failures
        )
    }

    @Test
    fun restoreAccessibilityServicesBatch_fallsBackPerPackageWhenAppOpsChunkFailsAndStillWritesSettings() {
        val executedCommands = mutableListOf<String>()
        val runner = CommandRunner { cmd ->
            executedCommands.add(cmd)
            when {
                cmd.contains("ACCESS_RESTRICTED_SETTINGS") && cmd.contains("; true") ->
                    CommandResult(code = 124, out = emptyList(), err = listOf("timed out"))
                cmd.contains("settings get") ->
                    CommandResult(code = 0, out = listOf("com.existing/.Svc"), err = emptyList())
                cmd.contains(BATCH_DONE_MARKER) ->
                    CommandResult(code = 0, out = listOf(BATCH_DONE_MARKER), err = emptyList())
                else -> CommandResult(code = 0, out = emptyList(), err = emptyList())
            }
        }

        val manager = SpecialPermissionsManager(context = DummyContext, commandRunner = runner)
        val failures = manager.restoreAccessibilityServicesBatch(
            userId = 0,
            servicesByPackage = linkedMapOf(
                "com.app.one" to listOf("com.app.one/.AccOne"),
                "com.app.two" to listOf("com.app.two/.AccTwo")
            ),
            sdkInt = 35
        )

        assertTrue(failures.isEmpty())
        // 1 failed chunk + 2 per-package fallbacks + 1 settings get + 1 write batch
        assertEquals(5, executedCommands.size)
        assertTrue(executedCommands[1].contains("com.app.one"))
        assertTrue(executedCommands[2].contains("com.app.two"))
        assertTrue(executedCommands[3].startsWith("settings get --user 0 secure "))
        assertTrue(executedCommands[4].contains("com.existing/.Svc:com.app.one/.AccOne:com.app.two/.AccTwo"))
    }

    @Test
    fun restoreAccessibilityServicesBatch_propagatesWriteFailureToValidPackages() {
        val runner = CommandRunner { cmd ->
            when {
                cmd.contains("settings get") -> CommandResult(code = 0, out = listOf("null"), err = emptyList())
                cmd.contains(BATCH_DONE_MARKER) -> CommandResult(
                    code = 0,
                    out = listOf(
                        "${BATCH_FAIL_START_PREFIX}1",
                        "permission denied",
                        BATCH_FAIL_END_MARKER,
                        BATCH_DONE_MARKER
                    ),
                    err = emptyList()
                )
                else -> CommandResult(code = 0, out = emptyList(), err = emptyList())
            }
        }

        val manager = SpecialPermissionsManager(context = DummyContext, commandRunner = runner)
        val failures = manager.restoreAccessibilityServicesBatch(
            userId = 0,
            servicesByPackage = linkedMapOf(
                "com.app.one" to listOf("com.app.one/.AccOne"),
                "com.app.two" to listOf("com.app.two/.AccTwo")
            ),
            sdkInt = 31
        )

        assertEquals(
            mapOf(
                "com.app.one" to listOf("accessibility_enabled (permission denied)"),
                "com.app.two" to listOf("accessibility_enabled (permission denied)")
            ),
            failures
        )
    }

    private object DummyContext : android.content.ContextWrapper(null)
}

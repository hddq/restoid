package io.github.hddq.restoid.data

import android.os.IBinder
import android.os.ParcelFileDescriptor
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.util.LenientJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AndroidSettingsAndWifiBackupTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun exclusions_blockDangerousMediaComponentAndLineageHardwareKeys() {
        val excluded = listOf(
            SettingsNamespace.SECURE to "android_id",
            SettingsNamespace.SECURE to "bluetooth_address",
            SettingsNamespace.SECURE to "user_setup_complete",
            SettingsNamespace.SECURE to "enabled_accessibility_services",
            SettingsNamespace.SECURE to "enabled_notification_listeners",
            SettingsNamespace.SECURE to "default_input_method",
            SettingsNamespace.GLOBAL to "device_provisioned",
            SettingsNamespace.GLOBAL to "adb_enabled",
            SettingsNamespace.GLOBAL to "adb_wifi_enabled",
            SettingsNamespace.GLOBAL to "airplane_mode_on",
            SettingsNamespace.SYSTEM to "ringtone",
            SettingsNamespace.SYSTEM to "notification_sound",
            SettingsNamespace.SYSTEM to "alarm_alert",
            SettingsNamespace.SYSTEM to "volume_music_speaker",
            SettingsNamespace.LINEAGE_SYSTEM to "force_show_navbar",
            SettingsNamespace.LINEAGE_SYSTEM to "enable_taskbar",
            SettingsNamespace.LINEAGE_SYSTEM to "display_picture_adjustment",
            SettingsNamespace.LINEAGE_GLOBAL to "trust_restrict_usb",
            SettingsNamespace.LINEAGE_GLOBAL to "__magical_test_passing_enabler"
        )
        for ((ns, key) in excluded) {
            assertTrue("Expected $ns/$key to be excluded", AndroidSettingsExclusions.isExcludedKey(ns, key))
        }
    }

    @Test
    fun exclusions_allowNormalAospAndLineageSettings() {
        val allowed = listOf(
            SettingsNamespace.SECURE to "ui_night_mode",
            SettingsNamespace.GLOBAL to "private_dns_specifier",
            SettingsNamespace.SYSTEM to "font_scale",
            SettingsNamespace.LINEAGE_SYSTEM to "charging_control_charging_limit",
            SettingsNamespace.LINEAGE_SECURE to "network_traffic_position",
            SettingsNamespace.LINEAGE_SYSTEM to "status_bar_clock"
        )
        for ((ns, key) in allowed) {
            assertFalse("Expected $ns/$key to be allowed", AndroidSettingsExclusions.isExcludedKey(ns, key))
        }
    }

    @Test
    fun parseSettingsListOutput_parsesValuesWithEqualsMultilineAndSkipsNull() {
        val raw = """
            malformed_line_before_any_key
            font_scale=1.15
            private_dns_specifier=dns.quad9.net
            theme_customization_overlay_packages={"k":"a=b"}
            lock_screen_owner_info=Call me at 555-1234
            or email = test@example.com
            second line without equals
            empty_value=null
        """.trimIndent()

        val parsed = PrivilegedBridgeImpl.parseSettingsListOutput(raw)
        assertEquals("1.15", parsed["font_scale"])
        assertEquals("dns.quad9.net", parsed["private_dns_specifier"])
        assertEquals("{\"k\":\"a=b\"}", parsed["theme_customization_overlay_packages"])
        assertEquals(
            "Call me at 555-1234\nor email = test@example.com\nsecond line without equals",
            parsed["lock_screen_owner_info"]
        )
        assertNull(parsed["or email "])
        assertNull(parsed["empty_value"])
        assertEquals(4, parsed.size)
    }

    @Test
    fun parseSettingsListOutput_doesNotAppendTrailingNewlineFromProcessOutput() {
        val raw = "font_scale=1.15\nscreen_off_timeout=60000\n"
        val parsed = PrivilegedBridgeImpl.parseSettingsListOutput(raw)
        assertEquals("1.15", parsed["font_scale"])
        assertEquals("60000", parsed["screen_off_timeout"])
        assertEquals(2, parsed.size)

        val trailingNull = "font_scale=1.15\nempty_value=null\n"
        val parsedWithNull = PrivilegedBridgeImpl.parseSettingsListOutput(trailingNull)
        assertEquals("1.15", parsedWithNull["font_scale"])
        assertNull(parsedWithNull["empty_value"])
        assertEquals(1, parsedWithNull.size)
    }

    @Test
    fun buildWifiAddNetworkCommand_buildsExpectedArguments() {
        val wpa3 = WifiNetworkEntry(
            ssid = "My Home WiFi",
            securityType = "wpa3",
            preSharedKey = "s3cr3t!pass",
            hiddenSsid = true,
            metered = true,
            autoJoin = false,
            shared = false,
            macRandomization = "persistent"
        )
        assertEquals(
            listOf("cmd", "wifi", "add-network", "My Home WiFi", "wpa3", "s3cr3t!pass", "-m", "-d", "-h", "-p", "-r", "persistent"),
            PrivilegedBridgeImpl.buildWifiAddNetworkCommand(wpa3)
        )

        val open = WifiNetworkEntry(ssid = "Cafe", securityType = "open")
        assertEquals(
            listOf("cmd", "wifi", "add-network", "Cafe", "open"),
            PrivilegedBridgeImpl.buildWifiAddNetworkCommand(open)
        )

        val missingPsk = WifiNetworkEntry(ssid = "Broken", securityType = "wpa2", preSharedKey = null)
        assertNull(PrivilegedBridgeImpl.buildWifiAddNetworkCommand(missingPsk))
    }

    @Test
    fun parseWifiConfigStoreXml_parsesPskSaeOpenAndSkipsEnterprise() {
        val xml = """
            <WifiConfigStoreData>
              <NetworkList>
                <Network>
                  <WifiConfiguration>
                    <string name="SSID">&quot;HomeNet&quot;</string>
                    <string name="PreSharedKey">&quot;pass1234&quot;</string>
                    <boolean name="HiddenSSID" value="true" />
                    <boolean name="AutoJoinEnabled" value="true" />
                    <int name="MeteredOverride" value="1" />
                    <int name="MacRandomizationSetting" value="1" />
                    <byte-array name="AllowedKeyMgmt" num="2">0001</byte-array>
                  </WifiConfiguration>
                </Network>
                <Network>
                  <WifiConfiguration>
                    <string name="SSID">&quot;CorpWifi&quot;</string>
                    <byte-array name="AllowedKeyMgmt" num="1">04</byte-array>
                  </WifiConfiguration>
                </Network>
                <Network>
                  <WifiConfiguration>
                    <string name="SSID">&quot;OpenSpot&quot;</string>
                    <byte-array name="AllowedKeyMgmt" num="1">01</byte-array>
                  </WifiConfiguration>
                </Network>
              </NetworkList>
            </WifiConfigStoreData>
        """.trimIndent()

        val (networks, skipped) = PrivilegedBridgeImpl.parseWifiConfigStoreXml(xml)
        assertEquals(1, skipped)
        assertEquals(2, networks.size)

        val home = networks.firstOrNull { it.ssid == "HomeNet" }
        assertNotNull(home)
        assertEquals("wpa3", home!!.securityType)
        assertEquals("pass1234", home.preSharedKey)
        assertTrue(home.hiddenSsid)
        assertTrue(home.metered)
        assertEquals("persistent", home.macRandomization)

        val open = networks.firstOrNull { it.ssid == "OpenSpot" }
        assertNotNull(open)
        assertEquals("open", open!!.securityType)
        assertNull(open.preSharedKey)
    }

    @Test
    fun parseWifiConfigStoreXml_preservesWepAndNeverDowngradesToOpen() {
        val xml = """
            <WifiConfigStoreData>
              <NetworkList>
                <Network>
                  <WifiConfiguration>
                    <string name="SSID">&quot;LegacyWep&quot;</string>
                    <int name="WEPTxKeyIndex" value="1" />
                    <string-array name="WEPKeys" num="4">
                      <item value="" />
                      <item value="&quot;wepsecret&quot;" />
                      <item value="" />
                      <item value="" />
                    </string-array>
                    <byte-array name="AllowedKeyMgmt" num="1">01</byte-array>
                  </WifiConfiguration>
                </Network>
                <Network>
                  <WifiConfiguration>
                    <string name="SSID">&quot;MaskedWep&quot;</string>
                    <string-array name="WEPKeys" num="4">
                      <item value="*" />
                      <item value="" />
                      <item value="" />
                      <item value="" />
                    </string-array>
                    <byte-array name="AllowedKeyMgmt" num="1">01</byte-array>
                  </WifiConfiguration>
                </Network>
              </NetworkList>
            </WifiConfigStoreData>
        """.trimIndent()

        val (networks, skipped) = PrivilegedBridgeImpl.parseWifiConfigStoreXml(xml)
        assertEquals(1, skipped)
        assertEquals(1, networks.size)
        assertEquals("LegacyWep", networks[0].ssid)
        assertEquals("wep", networks[0].securityType)
        assertEquals("wepsecret", networks[0].preSharedKey)
    }

    @Test
    fun buildSettingsCommands_includeUserIdForAospAndLineage() {
        assertEquals(
            listOf("settings", "--user", "10", "list", "secure"),
            PrivilegedBridgeImpl.buildSettingsListCommand(SettingsNamespace.SECURE, 10)
        )
        assertEquals(
            listOf("settings", "--lineage", "--user", "10", "put", "system", "double_tap_sleep_gesture", "1"),
            PrivilegedBridgeImpl.buildSettingsPutCommand(SettingsNamespace.LINEAGE_SYSTEM, 10, "double_tap_sleep_gesture", "1")
        )
    }

    @Test
    fun outputIndicatesWifiFailure_detectsSaveFailedWithZeroExitCode() {
        assertTrue(PrivilegedBridgeImpl.outputIndicatesWifiFailure("Save failed\n", ""))
        assertTrue(PrivilegedBridgeImpl.outputIndicatesWifiFailure("", "Error: invalid passphrase"))
        assertEquals(false, PrivilegedBridgeImpl.outputIndicatesWifiFailure("Successfully added network\n", ""))
    }

    interface PublicValidator {
        fun validate(value: String?): Boolean
    }

    private class PrivateRangeValidator : PublicValidator {
        override fun validate(value: String?): Boolean = value == "1.0"
    }

    private class PrivateNoInterfaceValidator {
        fun validate(value: String?): Boolean = value != null
    }

    @Test
    fun validateSettingValue_invokesViaPublicInterfaceForPrivateAndAnonymousValidators() {
        val privateValidator = PrivateRangeValidator()
        assertEquals(
            PublicValidator::class.java,
            PrivilegedBridgeImpl.resolveValidateMethod(privateValidator.javaClass)?.declaringClass
        )
        assertEquals(
            PrivilegedBridgeImpl.ValidationResult.VALID,
            PrivilegedBridgeImpl.validateSettingValue(privateValidator, "1.0")
        )
        assertEquals(
            PrivilegedBridgeImpl.ValidationResult.REJECTED,
            PrivilegedBridgeImpl.validateSettingValue(privateValidator, "9.9")
        )

        val anonymousValidator = object : PublicValidator {
            override fun validate(value: String?): Boolean = value == "ok"
        }
        assertEquals(
            PublicValidator::class.java,
            PrivilegedBridgeImpl.resolveValidateMethod(anonymousValidator.javaClass)?.declaringClass
        )
        assertEquals(
            PrivilegedBridgeImpl.ValidationResult.VALID,
            PrivilegedBridgeImpl.validateSettingValue(anonymousValidator, "ok")
        )

        val throwingValidator = object : PublicValidator {
            override fun validate(value: String?): Boolean = error("boom")
        }
        assertEquals(
            PrivilegedBridgeImpl.ValidationResult.ERROR,
            PrivilegedBridgeImpl.validateSettingValue(throwingValidator, "ok")
        )
        assertEquals(
            PrivilegedBridgeImpl.ValidationResult.ERROR,
            PrivilegedBridgeImpl.validateSettingValue(PrivateNoInterfaceValidator(), "ok")
        )
        assertEquals(
            PrivilegedBridgeImpl.ValidationResult.REJECTED,
            PrivilegedBridgeImpl.validateSettingValue(null, "ok")
        )
    }

    @Test
    fun resolveNightModeArg_handlesAndroid11AndCustomSubtypes() {
        assertEquals("yes", PrivilegedBridgeImpl.resolveNightModeArg("2", null, sdkInt = 34))
        assertEquals("no", PrivilegedBridgeImpl.resolveNightModeArg("1", null, sdkInt = 34))
        assertEquals("auto", PrivilegedBridgeImpl.resolveNightModeArg("0", null, sdkInt = 34))
        assertEquals("custom", PrivilegedBridgeImpl.resolveNightModeArg("3", null, sdkInt = 30))
        assertEquals("custom", PrivilegedBridgeImpl.resolveNightModeArg("3", "1", sdkInt = 30))
        assertEquals("custom", PrivilegedBridgeImpl.resolveNightModeArg("3", null, sdkInt = 31))
        assertEquals("custom", PrivilegedBridgeImpl.resolveNightModeArg("3", "1", sdkInt = 32))
        assertEquals("custom_schedule", PrivilegedBridgeImpl.resolveNightModeArg("3", "0", sdkInt = 33))
        assertEquals("custom_schedule", PrivilegedBridgeImpl.resolveNightModeArg("3", "0", sdkInt = 34))
        assertEquals("custom_schedule", PrivilegedBridgeImpl.resolveNightModeArg("3", null, sdkInt = 34))
        assertEquals("custom_bedtime", PrivilegedBridgeImpl.resolveNightModeArg("3", "1", sdkInt = 34))
        assertNull(PrivilegedBridgeImpl.resolveNightModeArg("3", "99", sdkInt = 34))
        assertNull(PrivilegedBridgeImpl.resolveNightModeArg("99", null, sdkInt = 34))
    }

    @Test
    fun parseBatchedShellOutput_parsesSuccessFailureMultilineAndMissingNewlines() {
        val sentinel = "__TEST_SENTINEL__"
        val stdout = buildString {
            appendLine("$sentinel:BEGIN:0")
            appendLine("Successfully added network")
            appendLine("")
            appendLine("$sentinel:END:0:0")
            appendLine("$sentinel:BEGIN:1")
            appendLine("Save failed")
            appendLine("$sentinel:END:1:0")
            appendLine("$sentinel:BEGIN:2")
            appendLine("Error: line one")
            appendLine("line two")
            appendLine("")
            appendLine("$sentinel:END:2:1")
        }

        val parsed = PrivilegedBridgeImpl.parseBatchedShellOutput(stdout, commandCount = 4, sentinel = sentinel)
        assertEquals(3, parsed.size)
        assertEquals(0, parsed[0]?.exitCode)
        assertEquals("Successfully added network", parsed[0]?.output)
        assertFalse(PrivilegedBridgeImpl.outputIndicatesWifiFailure(parsed[0]!!.output, ""))

        assertEquals(0, parsed[1]?.exitCode)
        assertEquals("Save failed", parsed[1]?.output)
        assertTrue(PrivilegedBridgeImpl.outputIndicatesWifiFailure(parsed[1]!!.output, ""))

        assertEquals(1, parsed[2]?.exitCode)
        assertEquals("Error: line one\nline two", parsed[2]?.output)
        assertNull(parsed[3])
    }

    @Test
    fun buildBatchedShellScript_executesQuotedCommandsWithSpecialCharsInSingleShell() {
        val sentinel = "__RESTOID_TEST_BATCH__"
        val commands = listOf(
            listOf("echo", "hello 'world' \$USER"),
            listOf("sh", "-c", "printf 'no-newline'"),
            listOf("sh", "-c", "echo 'boom' >&2; exit 7")
        )
        val script = PrivilegedBridgeImpl.buildBatchedShellScript(commands, sentinel)

        val process = ProcessBuilder("/bin/sh").start()
        process.outputStream.use { it.write(script.toByteArray(Charsets.UTF_8)) }
        val stdout = process.inputStream.bufferedReader().readText()
        process.waitFor()

        val results = PrivilegedBridgeImpl.parseBatchedShellOutput(stdout, commands.size, sentinel)
        assertEquals(3, results.size)
        assertEquals(0, results[0]?.exitCode)
        assertEquals("hello 'world' \$USER", results[0]?.output)
        assertEquals(0, results[1]?.exitCode)
        assertEquals("no-newline", results[1]?.output)
        assertEquals(7, results[2]?.exitCode)
        assertEquals("boom", results[2]?.output)
    }

    @Test
    fun runBatchedCommandsLoop_resumesRemainingCommandsAfterSingleCommandTimeout() {
        val commands = listOf(
            listOf("echo", "first"),
            listOf("sleep", "5"),
            listOf("echo", "third")
        )
        var batchInvocations = 0
        val results = PrivilegedBridgeImpl.runBatchedCommandsLoop(
            commands = commands,
            isCancelled = { false },
            runBatch = { remaining, sentinel ->
                batchInvocations++
                val stdout = if (batchInvocations == 1) {
                    buildString {
                        appendLine("$sentinel:BEGIN:0")
                        appendLine("first")
                        appendLine("$sentinel:END:0:0")
                        appendLine("$sentinel:BEGIN:1")
                    }
                } else {
                    buildString {
                        appendLine("$sentinel:BEGIN:0")
                        appendLine("third")
                        appendLine("$sentinel:END:0:0")
                    }
                }
                val stderr = if (batchInvocations == 1) "Command timed out: sh" else ""
                PrivilegedBridgeImpl.ProcessResult(
                    exitCode = if (batchInvocations == 1) -1 else 0,
                    stdout = stdout,
                    stderr = stderr
                )
            }
        )

        assertEquals(2, batchInvocations)
        assertEquals(3, results.size)
        assertEquals(0, results[0]?.exitCode)
        assertEquals("first", results[0]?.output)
        assertEquals(-1, results[1]?.exitCode)
        assertTrue(results[1]!!.output.contains("timed out"))
        assertEquals(0, results[2]?.exitCode)
        assertEquals("third", results[2]?.output)
    }

    @Test
    fun runProcess_enforcesDeadlineWhenLargeStdinExceedsPipeBuffer() {
        val bridge = PrivilegedBridgeImpl()
        val largeScript = buildString {
            append(PrivilegedBridgeImpl.buildBatchedShellScript(listOf(listOf("sleep", "4")), "__DEADLINE__"))
            repeat(4_000) { appendLine("# padding-line-for-pipe-buffer-fill-$it-0123456789abcdef") }
        }
        val result = bridge.runProcess(listOf("/bin/sh"), timeoutSeconds = 1L, stdin = largeScript)

        assertEquals(-1, result.exitCode)
        assertTrue("Expected timeout error, got: ${result.stderr}", result.stderr.contains("timed out"))
        // The script was stopped inside `sleep 4`: it started the command but never reported its end.
        assertTrue(result.stdout.contains("__DEADLINE__:BEGIN:0"))
        assertFalse(result.stdout.contains("__DEADLINE__:END:0"))
    }

    private fun fakePrivilegedBridge(
        onExportSettings: (String) -> String = { """{"ok":false,"error":"unused"}""" },
        onImportSettings: (String) -> String = { """{"ok":false,"error":"unused"}""" },
        onExportWifi: () -> String = { """{"ok":false,"error":"unused"}""" },
        onImportWifi: (String) -> String = { """{"ok":false,"error":"unused"}""" }
    ): PrivilegedBridgeClient {
        val bridge = object : IPrivilegedBridge {
            override fun asBinder(): IBinder? = null
            override fun destroy() = Unit
            override fun hasLineageSettings(): Boolean = false
            override fun exportSettings(requestJson: String?): String = onExportSettings(requestJson.orEmpty())
            override fun importSettings(payloadJson: String?): String = onImportSettings(payloadJson.orEmpty())
            override fun exportWifiNetworks(): String = onExportWifi()
            override fun importWifiNetworks(payloadJson: String?): String = onImportWifi(payloadJson.orEmpty())
            override fun setSmsWriteAccess(userId: Int, packageName: String?, allowed: Boolean): String = """{"ok":true}"""
            override fun cancelCurrentOperation() = Unit
            override fun allowRestrictedSettings(userId: Int, packageName: String?): String = """{"ok":true}"""
            override fun installPackage(createCommands: Array<String>?, apks: Array<ParcelFileDescriptor>?): String = """{"ok":true}"""
            override fun runCommand(command: String?): String = """{"ok":true}"""
            override fun exportNetworkPolicies(requestJson: String?): String = """{"ok":true}"""
            override fun importNetworkPolicy(payloadJson: String?): String = """{"ok":true}"""
            override fun installArchivedPackage(payloadJson: String?): String = """{"ok":true}"""
        }
        return object : PrivilegedBridgeClient {
            override fun isAvailable(): Boolean = true
            override suspend fun <T> withBridge(block: suspend (IPrivilegedBridge) -> T): T = block(bridge)
        }
    }

    @Test
    fun androidSettingsRepository_exportAndImportRoundTrip() = runBlocking {
        val stagingDir = File(tempFolder.root, "settings")
        var exportReqJson: String? = null
        var importWrapperJson: String? = null

        val payload = AndroidSettingsBackupPayload(
            sdkInt = 35,
            deviceModel = "Pixel",
            entries = listOf(SettingEntry("system", "font_scale", "1.15"))
        )
        val exportResponse = buildJsonObject {
            put("ok", true)
            put("payload", LenientJson.encodeToString(AndroidSettingsBackupPayload.serializer(), payload))
            put("skippedNamespaces", JsonArray(listOf(JsonPrimitive("lineage_global"), JsonPrimitive(""))))
        }.toString()

        val repo = AndroidSettingsBackupRepository(
            bridgeClient = fakePrivilegedBridge(
                onExportSettings = { req ->
                    exportReqJson = req
                    exportResponse
                },
                onImportSettings = { wrapper ->
                    importWrapperJson = wrapper
                    """{"ok":true,"restoredCount":1,"skippedCount":2,"failedCount":0}"""
                }
            ),
            isSdkSupported = { true },
            userIdProvider = { 10 }
        )

        val exported = repo.exportSettings(stagingDir)
        assertEquals(1, exported.settingCount)
        assertEquals(listOf("lineage_global"), exported.skippedNamespaces)
        assertTrue(exported.totalSizeBytes > 0L)
        assertEquals(10, LenientJson.parseToJsonElement(requireNotNull(exportReqJson)).jsonObject["userId"]!!.jsonPrimitive.int)

        val imported = repo.importSettings(stagingDir)
        assertEquals(ImportedAndroidSettingsResult(restoredCount = 1, skippedCount = 2, failedCount = 0), imported)
        val wrapperObj = LenientJson.parseToJsonElement(requireNotNull(importWrapperJson)).jsonObject
        assertEquals(10, wrapperObj["userId"]!!.jsonPrimitive.int)
        val restoredPayload = LenientJson.decodeFromString(
            AndroidSettingsBackupPayload.serializer(),
            wrapperObj["payload"]!!.jsonPrimitive.content
        )
        assertEquals(payload.entries, restoredPayload.entries)
    }

    @Test
    fun wifiNetworksRepository_exportAndImportRoundTrip() = runBlocking {
        val stagingDir = File(tempFolder.root, "wifi")
        var importedRawPayload: String? = null
        val payload = WifiNetworksBackupPayload(
            sdkInt = 35,
            deviceModel = "Pixel",
            networks = listOf(WifiNetworkEntry(ssid = "HomeNet", securityType = "wpa3", preSharedKey = "secret")),
            skippedCount = 1
        )
        val exportResponse = buildJsonObject {
            put("ok", true)
            put("payload", LenientJson.encodeToString(WifiNetworksBackupPayload.serializer(), payload))
        }.toString()

        val repo = WifiNetworksBackupRepository(
            bridgeClient = fakePrivilegedBridge(
                onExportWifi = { exportResponse },
                onImportWifi = { raw ->
                    importedRawPayload = raw
                    """{"ok":true,"restoredCount":1,"skippedCount":0,"failedCount":0}"""
                }
            )
        )

        val exported = repo.exportWifiNetworks(stagingDir)
        assertEquals(1, exported.networkCount)
        assertEquals(1, exported.skippedCount)
        assertTrue(exported.totalSizeBytes > 0L)

        val imported = repo.importWifiNetworks(stagingDir)
        assertEquals(ImportedWifiNetworksResult(restoredCount = 1, skippedCount = 0, failedCount = 0), imported)
        val decoded = LenientJson.decodeFromString(
            WifiNetworksBackupPayload.serializer(),
            requireNotNull(importedRawPayload)
        )
        assertEquals(payload.networks, decoded.networks)
    }
}

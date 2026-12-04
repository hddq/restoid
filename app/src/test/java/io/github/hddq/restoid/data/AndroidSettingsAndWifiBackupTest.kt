package io.github.hddq.restoid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidSettingsAndWifiBackupTest {

    @Test
    fun catalog_excludesDangerousAndHardwareSpecificKeys() {
        val forbidden = listOf(
            SettingsNamespace.SECURE to "android_id",
            SettingsNamespace.SECURE to "bluetooth_address",
            SettingsNamespace.SECURE to "user_setup_complete",
            SettingsNamespace.SECURE to "enabled_accessibility_services",
            SettingsNamespace.SECURE to "default_input_method",
            SettingsNamespace.SECURE to "display_density_forced",
            SettingsNamespace.GLOBAL to "device_provisioned",
            SettingsNamespace.GLOBAL to "adb_enabled",
            SettingsNamespace.GLOBAL to "adb_wifi_enabled",
            SettingsNamespace.GLOBAL to "airplane_mode_on",
            SettingsNamespace.SYSTEM to "screen_brightness"
        )
        for ((ns, key) in forbidden) {
            assertNull("Expected $ns/$key to be excluded", AndroidSettingsCatalog.findSpec(ns, key))
        }
    }

    @Test
    fun catalog_mapsPortableAospAndLineageKeysToCategories() {
        assertEquals(
            AndroidSettingsCategory.DISPLAY,
            AndroidSettingsCatalog.findSpec(SettingsNamespace.SECURE, "ui_night_mode")?.category
        )
        assertEquals(
            AndroidSettingsCategory.NETWORK,
            AndroidSettingsCatalog.findSpec(SettingsNamespace.GLOBAL, "private_dns_specifier")?.category
        )
        assertEquals(
            AndroidSettingsCategory.LINEAGE_EXTRAS,
            AndroidSettingsCatalog.findSpec(SettingsNamespace.LINEAGE_SYSTEM, "charging_control_charging_limit")?.category
        )
        assertEquals(
            AndroidSettingsCategory.LINEAGE_EXTRAS,
            AndroidSettingsCatalog.findSpec(SettingsNamespace.LINEAGE_SECURE, "network_traffic_position")?.category
        )
    }

    @Test
    fun parseSettingsListOutput_parsesValuesWithEqualsAndSkipsNull() {
        val raw = """
            font_scale=1.15
            private_dns_specifier=dns.quad9.net
            theme_customization_overlay_packages={"k":"a=b"}
            empty_value=null
            malformed_line
        """.trimIndent()

        val parsed = PrivilegedBridgeImpl.parseSettingsListOutput(raw)
        assertEquals("1.15", parsed["font_scale"])
        assertEquals("dns.quad9.net", parsed["private_dns_specifier"])
        assertEquals("{\"k\":\"a=b\"}", parsed["theme_customization_overlay_packages"])
        assertNull(parsed["empty_value"])
        assertEquals(3, parsed.size)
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
}

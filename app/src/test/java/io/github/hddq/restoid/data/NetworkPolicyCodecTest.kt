package io.github.hddq.restoid.data

import android.content.pm.ApplicationInfo
import io.github.hddq.restoid.work.BackupTypeSelection
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPolicyCodecTest {

    private val lineageConstants = mapOf(
        "POLICY_REJECT_METERED_BACKGROUND" to 0x1,
        "POLICY_ALLOW_METERED_BACKGROUND" to 0x4,
        "POLICY_REJECT_ON_WLAN" to 0x8000,
        "POLICY_REJECT_ON_DATA" to 0x10000,
        "POLICY_REJECT_ON_VPN" to 0x20000,
        "POLICY_REJECT_ALL" to 0x40000
    )

    private val alternateRomConstants = mapOf(
        "POLICY_REJECT_METERED_BACKGROUND" to 0x1,
        "POLICY_ALLOW_METERED_BACKGROUND" to 0x4,
        "POLICY_REJECT_WIFI" to 0x8000,
        "POLICY_REJECT_CELLULAR" to 0x10000,
        "POLICY_REJECT_VPN" to 0x20000,
        "POLICY_REJECT_ALL" to 0x40000
    )

    private val stockAospConstants = mapOf(
        "POLICY_REJECT_METERED_BACKGROUND" to 0x1,
        "POLICY_ALLOW_METERED_BACKGROUND" to 0x4
    )

    @Test
    fun encodePolicyMask_returnsEmptyForZero() {
        assertEquals(emptyList<String>(), NetworkPolicyCodec.encodePolicyMask(0, lineageConstants))
    }

    @Test
    fun encodePolicyMask_encodesLineageAndAospFlagsDeterministically() {
        val mask = 0x1 or 0x8000 or 0x40000
        assertEquals(
            listOf("POLICY_REJECT_METERED_BACKGROUND", "POLICY_REJECT_ON_WLAN", "POLICY_REJECT_ALL"),
            NetworkPolicyCodec.encodePolicyMask(mask, lineageConstants)
        )
    }

    @Test
    fun encodePolicyMask_preservesUnknownBitsAsRawHex() {
        val unknownBit = 1 shl 20 // 0x100000
        assertEquals(
            listOf("POLICY_REJECT_ALL", "RAW_0x100000"),
            NetworkPolicyCodec.encodePolicyMask(0x40000 or unknownBit, lineageConstants)
        )
    }

    @Test
    fun decodePolicyFlags_roundTripsExactFlags() {
        val flags = listOf("POLICY_REJECT_ON_DATA", "POLICY_REJECT_ON_VPN")
        val decoded = NetworkPolicyCodec.decodePolicyFlags(flags, lineageConstants)
        assertEquals(0x10000 or 0x20000, decoded.bitmask)
        assertTrue(decoded.unsupportedFlags.isEmpty())
    }

    @Test
    fun decodePolicyFlags_mapsRomAliasesAcrossRoms() {
        val lineageFlags = listOf("POLICY_REJECT_ON_WLAN", "POLICY_REJECT_ON_DATA", "POLICY_REJECT_ON_VPN")
        val decoded = NetworkPolicyCodec.decodePolicyFlags(lineageFlags, alternateRomConstants)
        assertEquals(0x8000 or 0x10000 or 0x20000, decoded.bitmask)
        assertTrue(decoded.unsupportedFlags.isEmpty())
    }

    @Test
    fun decodePolicyFlags_reportsUnsupportedFlagsWithoutDroppingSupportedOnes() {
        val flags = listOf("POLICY_REJECT_METERED_BACKGROUND", "POLICY_REJECT_ALL")
        val decoded = NetworkPolicyCodec.decodePolicyFlags(flags, stockAospConstants)
        assertEquals(0x1, decoded.bitmask)
        assertEquals(listOf("POLICY_REJECT_ALL"), decoded.unsupportedFlags)
    }

    @Test
    fun decodePolicyFlags_mapsLegacyLineageIsolatedAlias() {
        val decoded = NetworkPolicyCodec.decodePolicyFlags(listOf("POLICY_NETWORK_ISOLATED"), lineageConstants)
        assertEquals(0x40000, decoded.bitmask)
        assertTrue(decoded.unsupportedFlags.isEmpty())
    }

    @Test
    fun decodePolicyFlags_reportsRawHexAsUnsupportedInsteadOfApplyingBlindly() {
        val decoded = NetworkPolicyCodec.decodePolicyFlags(listOf("RAW_0x40000"), stockAospConstants)
        assertEquals(0, decoded.bitmask)
        assertEquals(listOf("RAW_0x40000"), decoded.unsupportedFlags)
    }

    @Test
    fun legacyBackupTypeSelectionJsonWithoutNetworkPolicy_deserializesAsFalse() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyJson = """{"apk":true,"data":false,"permissions":true,"specialAccess":false,"accessibility":false,"ssaid":false}"""
        val decoded = json.decodeFromString(BackupTypeSelection.serializer(), legacyJson)
        assertFalse(decoded.networkPolicy)
    }

    @Test
    fun resolvePackageUidsFromInstalledApps_preservesOrderAndFiltersNonAppUids() {
        fun appInfo(pkg: String, appUid: Int): ApplicationInfo = ApplicationInfo().apply {
            packageName = pkg
            uid = appUid
        }
        val installed = listOf(
            appInfo("com.system.low", 1000),
            appInfo("com.example.b", 10202),
            appInfo("com.example.a", 10101),
            appInfo("com.example.extra", 10303)
        )

        val resolved = NetworkPolicyManagerHelper.resolvePackageUidsFromInstalledApps(
            packageNames = listOf("com.example.a", "com.missing.app", "com.system.low", "com.example.b"),
            installedApps = installed,
            firstApplicationUid = 10000
        )

        assertEquals(listOf("com.example.a", "com.example.b"), resolved.keys.toList())
        assertEquals(10101, resolved["com.example.a"])
        assertEquals(10202, resolved["com.example.b"])
    }
}

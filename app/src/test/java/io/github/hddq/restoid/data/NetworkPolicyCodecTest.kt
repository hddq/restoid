package io.github.hddq.restoid.data

import org.junit.Assert.assertEquals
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
    fun decodePolicyFlags_supportsRawHexFallback() {
        val decoded = NetworkPolicyCodec.decodePolicyFlags(listOf("RAW_0x40000"), stockAospConstants)
        assertEquals(0x40000, decoded.bitmask)
        assertTrue(decoded.unsupportedFlags.isEmpty())
    }
}

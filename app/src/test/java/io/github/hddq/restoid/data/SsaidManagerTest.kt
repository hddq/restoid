package io.github.hddq.restoid.data

import io.github.hddq.restoid.model.AppMetadata
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.ui.restore.RestoreTypes
import io.github.hddq.restoid.ui.restore.toUiModel
import io.github.hddq.restoid.ui.shared.BackupTypes
import io.github.hddq.restoid.ui.shared.toUiModel
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SsaidManagerTest {

    private val sampleSsaidXml = """
        <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
        <settings version="-1">
          <setting id="0" name="userkey" value="AABBCCDDEEFF00112233445566778899AABBCCDDEEFF00112233445566778899" package="android" defaultValue="AABBCCDDEEFF00112233445566778899AABBCCDDEEFF00112233445566778899" defaultSysSet="false" tag="null" />
          <setting id="1" name="10123" value="1a2b3c4d5e6f7081" package="com.example.one" defaultValue="1a2b3c4d5e6f7081" defaultSysSet="true" tag="null" />
          <setting id="4" name="10456" value="fedcba9876543210" package="com.example.two" defaultValue="fedcba9876543210" defaultSysSet="true" tag="null" />
        </settings>
    """.trimIndent()

    @Test
    fun parseSsaidMap_skipsUserkeyAndExtractsValidPackages() {
        val parsed = SsaidXmlCodec.parseSsaidMap(sampleSsaidXml)

        assertEquals(2, parsed.size)
        assertEquals("1a2b3c4d5e6f7081", parsed["com.example.one"])
        assertEquals("fedcba9876543210", parsed["com.example.two"])
        assertNull(parsed["android"])
    }

    @Test
    fun patchSsaidXml_updatesExistingRemapsUidInsertsMissingAndPreservesUserkey() {
        val patched = SsaidXmlCodec.patchSsaidXml(
            xml = sampleSsaidXml,
            targets = mapOf(
                // Existing package with new UID -> remaps UID and updates SSAID
                "com.example.one" to SsaidPatchTarget(uid = 10999, ssaid = "0011223344556677"),
                // Newly installed package not yet in settings_ssaid.xml -> inserted with next id (5)
                "com.example.newapp" to SsaidPatchTarget(uid = 10777, ssaid = "abcdef0123456789")
            )
        )

        val reparsed = SsaidXmlCodec.parseSsaidMap(patched)
        assertEquals("0011223344556677", reparsed["com.example.one"])
        assertEquals("fedcba9876543210", reparsed["com.example.two"])
        assertEquals("abcdef0123456789", reparsed["com.example.newapp"])

        // userkey must be preserved untouched
        assertTrue(patched.contains("""name="userkey""""))
        assertTrue(patched.contains("""value="AABBCCDDEEFF00112233445566778899AABBCCDDEEFF00112233445566778899""""))
        // remapped UID and inserted id
        assertTrue(patched.contains("""name="10999""""))
        assertFalse(patched.contains("""name="10123""""))
        assertTrue(patched.contains("""id="5""""))
        assertTrue(patched.contains("""name="10777""""))
    }

    @Test
    fun patchSsaidXml_updatesByTargetUidAndRemovesStalePackageEntry() {
        val xmlWithBothUidAndStalePkg = """
            <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
            <settings version="-1">
              <setting id="0" name="userkey" value="AABBCCDDEEFF00112233445566778899AABBCCDDEEFF00112233445566778899" package="android" />
              <setting id="1" name="10100" value="1111111111111111" package="com.example.app" />
              <setting id="2" name="10200" value="2222222222222222" package="com.example.app" />
            </settings>
        """.trimIndent()

        val patched = SsaidXmlCodec.patchSsaidXml(
            xml = xmlWithBothUidAndStalePkg,
            targets = mapOf("com.example.app" to SsaidPatchTarget(uid = 10200, ssaid = "9999888877776666"))
        )

        val reparsed = SsaidXmlCodec.parseSsaidMap(patched)
        assertEquals(mapOf("com.example.app" to "9999888877776666"), reparsed)
        assertFalse(patched.contains("""name="10100""""))
        assertTrue(patched.contains("""name="10200""""))
    }

    @Test
    fun isValidSsaid_acceptsLegacy1To16And64HexAndRejectsMalformed() {
        assertTrue(SsaidXmlCodec.isValidSsaid("0123456789abcdef"))
        assertTrue(SsaidXmlCodec.isValidSsaid("123456789abcdef")) // 15-char legacy Long.toHexString
        assertTrue(SsaidXmlCodec.isValidSsaid("01234567"))
        assertTrue(SsaidXmlCodec.isValidSsaid("0123456789ABCDEF0123456789abcdef0123456789ABCDEF0123456789abcdef"))
        assertFalse(SsaidXmlCodec.isValidSsaid(null))
        assertFalse(SsaidXmlCodec.isValidSsaid(""))
        assertFalse(SsaidXmlCodec.isValidSsaid("not-hex-value!!!"))
        assertFalse(SsaidXmlCodec.isValidSsaid("0123456789abcdef0")) // 17 chars
    }

    @Test
    fun multiRootAndroid11And12SettingsXml_parsesAndPreservesNamespaceHashes() {
        val multiRootXml = """
            <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
            <settings version="-1">
              <setting id="0" name="userkey" value="AABBCCDDEEFF00112233445566778899AABBCCDDEEFF00112233445566778899" package="android" defaultSysSet="false" />
              <setting id="1" name="10123" value="123456789abcdef" package="com.example.legacy" defaultValue="123456789abcdef" defaultSysSet="true" />
            </settings>
            <namespaceHashes />
        """.trimIndent()

        val parsed = SsaidXmlCodec.parseSsaidMap(multiRootXml)
        assertEquals("123456789abcdef", parsed["com.example.legacy"])

        val patched = SsaidXmlCodec.patchSsaidXml(
            xml = multiRootXml,
            targets = mapOf("com.example.newapp" to SsaidPatchTarget(uid = 10555, ssaid = "abcdef0123456789"))
        )
        assertTrue(patched.contains("<namespaceHashes />"))
        val reparsed = SsaidXmlCodec.parseSsaidMap(patched)
        assertEquals("123456789abcdef", reparsed["com.example.legacy"])
        assertEquals("abcdef0123456789", reparsed["com.example.newapp"])
    }

    @Test
    fun resolvePackageSsaids_resolvesSharedUidSiblingPackages() {
        val resolved = SsaidXmlCodec.resolvePackageSsaids(
            xml = sampleSsaidXml,
            installedPackageUids = mapOf(
                "com.example.one" to 10123,
                "com.example.one.sibling" to 10123,
                "com.example.unmatched" to 10999
            )
        )

        assertEquals("1a2b3c4d5e6f7081", resolved["com.example.one"])
        assertEquals("1a2b3c4d5e6f7081", resolved["com.example.one.sibling"])
        assertEquals("fedcba9876543210", resolved["com.example.two"])
        assertNull(resolved["com.example.unmatched"])
    }

    @Test
    fun resolvePatchTargets_handlesMatchingAndConflictingSharedUids() {
        val resolved = SsaidXmlCodec.resolvePatchTargets(
            mapOf(
                // Shared UID with matching SSAID -> one patch target, both covered
                "com.shared.ok1" to SsaidPatchTarget(uid = 10100, ssaid = "1111222233334444"),
                "com.shared.ok2" to SsaidPatchTarget(uid = 10100, ssaid = "1111222233334444"),
                // Shared UID with conflicting SSAIDs -> both rejected, UID skipped
                "com.shared.bad1" to SsaidPatchTarget(uid = 10200, ssaid = "aaaaaaaaaaaaaaaa"),
                "com.shared.bad2" to SsaidPatchTarget(uid = 10200, ssaid = "bbbbbbbbbbbbbbbb"),
                // Unrelated UID -> proceeds normally
                "com.solo.app" to SsaidPatchTarget(uid = 10300, ssaid = "cccccccccccccccc")
            )
        )

        assertEquals(2, resolved.patchTargets.size)
        assertEquals(setOf("com.shared.ok1", "com.shared.ok2", "com.solo.app"), resolved.coveredPackages)
        assertEquals(setOf("com.shared.bad1", "com.shared.bad2"), resolved.conflictsByPackage.keys)
    }

    @Test
    fun isAbxBinaryXml_detectsAbxMagicHeader() {
        assertTrue(SsaidXmlCodec.isAbxBinaryXml(byteArrayOf(0x41, 0x42, 0x58, 0x00, 0x01)))
        assertFalse(SsaidXmlCodec.isAbxBinaryXml("<?xml".toByteArray()))
        assertFalse(SsaidXmlCodec.isAbxBinaryXml(byteArrayOf(0x41, 0x42)))
    }

    @Test
    fun parsePackageUids_parsesSingleAndMultiUserLines() {
        val lines = listOf(
            "package:com.example.one uid:10123",
            "package:com.example.multi uid:10200,1010200",
            "malformed line"
        )

        val user0 = SsaidXmlCodec.parsePackageUids(lines, userId = 0)
        assertEquals(10123, user0["com.example.one"])
        assertEquals(10200, user0["com.example.multi"])

        val user10 = SsaidXmlCodec.parsePackageUids(lines, userId = 10)
        assertEquals(1010200, user10["com.example.multi"])
    }

    @Test
    fun metadataAndTypeDefaults_areBackwardsCompatibleWithSsaid() {
        val json = Json { ignoreUnknownKeys = true }

        val legacyMetadata = json.decodeFromString<RestoidMetadata>(
            """
            {
              "apps": {
                "com.legacy": {
                  "size": 123,
                  "types": ["apk", "data"],
                  "versionCode": 1,
                  "versionName": "1.0"
                }
              }
            }
            """.trimIndent()
        )
        val legacyApp = legacyMetadata.apps.getValue("com.legacy")
        assertNull(legacyApp.ssaid)
        assertFalse(legacyApp.hasSsaidBackup())

        val modernMetadata = RestoidMetadata(
            apps = mapOf(
                "com.modern" to AppMetadata(
                    size = 0L,
                    types = listOf("ssaid"),
                    versionCode = 2L,
                    versionName = "2.0",
                    ssaid = "1a2b3c4d5e6f7081"
                )
            )
        )
        val roundTripped = json.decodeFromString<RestoidMetadata>(json.encodeToString(modernMetadata))
        val modernApp = roundTripped.apps.getValue("com.modern")
        assertTrue(modernApp.hasSsaidBackup())
        assertEquals("1a2b3c4d5e6f7081", modernApp.ssaid)
        assertTrue("ssaid" in AppMetadata.METADATA_ONLY_BACKUP_TYPES)

        val legacyBackupTypes = json.decodeFromString<BackupTypes>("""{"apk":true}""")
        assertTrue(legacyBackupTypes.ssaid)
        assertEquals(legacyBackupTypes, legacyBackupTypes.toSelection().toUiModel())

        val legacyRestoreTypes = json.decodeFromString<RestoreTypes>("""{"apk":true}""")
        assertFalse(legacyRestoreTypes.ssaid)
        assertEquals(legacyRestoreTypes, legacyRestoreTypes.toSelection().toUiModel())
    }
}

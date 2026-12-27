package io.github.hddq.restoid.data

import android.os.IBinder
import android.os.ParcelFileDescriptor
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PrivilegedJsonBackupHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Serializable
    private data class SamplePayload(
        val formatVersion: Int = 1,
        val items: List<String> = emptyList()
    )

    private fun stubBridge(
        onExport: () -> String = { """{"ok":true,"payload":"{}"}""" },
        onImport: (String) -> String = { """{"ok":true}""" },
        onCancel: () -> Unit = {}
    ): IPrivilegedBridge = object : IPrivilegedBridge {
        override fun asBinder(): IBinder? = null
        override fun destroy() = Unit
        override fun hasLineageSettings(): Boolean = false
        override fun exportSettings(requestJson: String?): String = onExport()
        override fun importSettings(payloadJson: String?): String = onImport(payloadJson.orEmpty())
        override fun exportWifiNetworks(): String = onExport()
        override fun importWifiNetworks(payloadJson: String?): String = onImport(payloadJson.orEmpty())
        override fun setSmsWriteAccess(userId: Int, packageName: String?, allowed: Boolean): String = """{"ok":true}"""
        override fun cancelCurrentOperation() = onCancel()
        override fun allowRestrictedSettings(userId: Int, packageName: String?): String = """{"ok":true}"""
        override fun installPackage(createCommands: Array<String>?, apks: Array<ParcelFileDescriptor>?): String = """{"ok":true}"""
        override fun runCommand(command: String?): String = """{"ok":true}"""
        override fun exportNetworkPolicies(requestJson: String?): String = """{"ok":true}"""
        override fun importNetworkPolicy(payloadJson: String?): String = """{"ok":true}"""
        override fun installArchivedPackage(payloadJson: String?): String = """{"ok":true}"""
    }

    private fun client(available: Boolean = true, bridge: IPrivilegedBridge = stubBridge()): PrivilegedBridgeClient =
        object : PrivilegedBridgeClient {
            override fun isAvailable(): Boolean = available
            override suspend fun <T> withBridge(block: suspend (IPrivilegedBridge) -> T): T = block(bridge)
        }

    @Test
    fun exportPayload_writesPrettyJsonWithDefaultsAndReplacesOldStagingFiles() = runBlocking {
        val outputDir = File(tempFolder.root, "staging").apply { mkdirs() }
        val staleFile = File(outputDir, "stale.txt").apply { writeText("old") }
        val innerPayload = Json.encodeToString(SamplePayload.serializer(), SamplePayload(items = listOf("a", "b")))
        val envelope = buildJsonObject {
            put("ok", true)
            put("payload", innerPayload)
            put("extra", "meta")
        }.toString()

        val result = PrivilegedJsonBackupHelper.exportPayload(
            bridgeClient = client(bridge = stubBridge(onExport = { envelope })),
            label = "Sample",
            outputDir = outputDir,
            fileName = "sample.json",
            serializer = SamplePayload.serializer(),
            shouldStop = { false },
            bridgeCall = { it.exportWifiNetworks() }
        )

        assertFalse(staleFile.exists())
        assertTrue(result.outputFile.isFile)
        assertEquals(listOf("a", "b"), result.payload.items)
        val written = result.outputFile.readText()
        assertTrue("Expected default formatVersion to be encoded", written.contains("\"formatVersion\": 1"))
        assertTrue("Expected pretty-printed output", written.contains("\n"))
    }

    @Test
    fun exportPayload_enforcesPreCheckAccessAndStopGuards() = runBlocking {
        val dir = File(tempFolder.root, "guards")

        val preCheckErr = runCatching {
            PrivilegedJsonBackupHelper.exportPayload(
                bridgeClient = client(available = false),
                label = "Sample",
                outputDir = dir,
                fileName = "sample.json",
                serializer = SamplePayload.serializer(),
                shouldStop = { false },
                preCheck = { throw IllegalStateException("SDK too old") },
                bridgeCall = { error("unused") }
            )
        }.exceptionOrNull()
        assertEquals("SDK too old", preCheckErr?.message)

        val accessErr = runCatching {
            PrivilegedJsonBackupHelper.exportPayload(
                bridgeClient = client(available = false),
                label = "Sample",
                outputDir = dir,
                fileName = "sample.json",
                serializer = SamplePayload.serializer(),
                shouldStop = { false },
                bridgeCall = { error("unused") }
            )
        }.exceptionOrNull()
        assertEquals("Root or Shizuku access is required to back up Sample", accessErr?.message)

        val stopErr = runCatching {
            PrivilegedJsonBackupHelper.exportPayload(
                bridgeClient = client(available = true),
                label = "Sample",
                outputDir = dir,
                fileName = "sample.json",
                serializer = SamplePayload.serializer(),
                shouldStop = { true },
                bridgeCall = { error("unused") }
            )
        }.exceptionOrNull()
        assertEquals("Sample export cancelled", stopErr?.message)
    }

    @Test
    fun exportPayload_propagatesBridgeErrorOrDefaultMessage() = runBlocking {
        val dir = File(tempFolder.root, "err")

        val explicitErr = runCatching {
            PrivilegedJsonBackupHelper.exportPayload(
                bridgeClient = client(bridge = stubBridge(onExport = { """{"ok":false,"error":"bridge exploded"}""" })),
                label = "Sample",
                outputDir = dir,
                fileName = "sample.json",
                serializer = SamplePayload.serializer(),
                shouldStop = { false },
                bridgeCall = { it.exportWifiNetworks() }
            )
        }.exceptionOrNull()
        assertEquals("bridge exploded", explicitErr?.message)

        val defaultErr = runCatching {
            PrivilegedJsonBackupHelper.exportPayload(
                bridgeClient = client(bridge = stubBridge(onExport = { """{"ok":false}""" })),
                label = "Sample",
                outputDir = dir,
                fileName = "sample.json",
                serializer = SamplePayload.serializer(),
                shouldStop = { false },
                bridgeCall = { it.exportWifiNetworks() }
            )
        }.exceptionOrNull()
        assertEquals("Sample export failed", defaultErr?.message)
    }

    @Test
    fun importPayload_readsFileAndParsesCountsAndMissingFileError() = runBlocking {
        val inputDir = File(tempFolder.root, "in").apply { mkdirs() }
        val missingErr = runCatching {
            PrivilegedJsonBackupHelper.importPayload(
                bridgeClient = client(),
                label = "Sample",
                inputDir = inputDir,
                fileName = "sample.json",
                shouldStop = { false },
                bridgeCall = { _, _ -> error("unused") }
            )
        }.exceptionOrNull()
        assertTrue(missingErr?.message.orEmpty().startsWith("Sample backup file not found:"))

        val inputFile = File(inputDir, "sample.json").apply { writeText("""{"items":["x"]}""") }
        var receivedPayload: String? = null
        val counts = PrivilegedJsonBackupHelper.importPayload(
            bridgeClient = client(
                bridge = stubBridge(
                    onImport = { payload ->
                        receivedPayload = payload
                        """{"ok":true,"restoredCount":4,"skippedCount":2,"failedCount":1}"""
                    }
                )
            ),
            label = "Sample",
            inputDir = inputDir,
            fileName = "sample.json",
            shouldStop = { false },
            bridgeCall = { bridge, text -> bridge.importWifiNetworks(text) }
        )

        assertEquals(inputFile.readText(), receivedPayload)
        assertEquals(PrivilegedJsonImportCounts(restoredCount = 4, skippedCount = 2, failedCount = 1), counts)
    }
}

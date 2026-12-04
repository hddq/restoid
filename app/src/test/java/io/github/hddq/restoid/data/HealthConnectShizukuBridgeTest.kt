package io.github.hddq.restoid.data

import android.content.Context
import android.content.ContextWrapper
import android.os.IBinder
import io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HealthConnectShizukuBridgeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun dummyContext(): Context = ContextWrapper(null)

    private fun fakeBridge(root: Boolean): IHealthConnectBackupBridge = object : IHealthConnectBackupBridge {
        override fun asBinder(): IBinder? = null
        override fun isRootProcess(): Boolean = root
        override fun isSupported(userId: Int): Boolean = true
        override fun exportToDirectory(outputDirPath: String?, userId: Int): String = """{"ok":true}"""
        override fun exportToContentUri(contentUriString: String?, userId: Int): String = """{"ok":true}"""
        override fun importFromDirectory(inputDirPath: String?, userId: Int): String = """{"ok":true}"""
        override fun importFromContentUri(contentUriString: String?, userId: Int): String = """{"ok":true}"""
        override fun cancelCurrentOperation() = Unit
    }

    @Test
    fun isAvailable_reflectsRootOrShizuku() {
        val neither = DefaultHealthConnectBridgeClient(dummyContext(), hasRootProvider = { false }, hasShizukuProvider = { false })
        val shizukuOnly = DefaultHealthConnectBridgeClient(dummyContext(), hasRootProvider = { false }, hasShizukuProvider = { true })
        val rootOnly = DefaultHealthConnectBridgeClient(dummyContext(), hasRootProvider = { true }, hasShizukuProvider = { false })

        assertFalse(neither.isAvailable())
        assertTrue(shizukuOnly.isAvailable())
        assertTrue(rootOnly.isAvailable())
    }

    @Test
    fun withBridge_prefersRootAndFallsBackToShizukuOnBindFailure() = runBlocking {
        val shizukuBridge = fakeBridge(root = false)
        var shizukuUsed = false
        val client = DefaultHealthConnectBridgeClient(
            context = dummyContext(),
            hasRootProvider = { true },
            hasShizukuProvider = { true },
            rootInvoker = { throw IllegalStateException("root bind failed") },
            shizukuInvoker = { block ->
                shizukuUsed = true
                block(shizukuBridge)
            }
        )

        val result = client.withBridge { bridge -> bridge.isRootProcess() }

        assertTrue(shizukuUsed)
        assertFalse(result)
    }

    @Test
    fun withBridge_doesNotFallbackAfterRootBlockStarts() = runBlocking {
        val rootBridge = fakeBridge(root = true)
        var shizukuUsed = false
        val client = DefaultHealthConnectBridgeClient(
            context = dummyContext(),
            hasRootProvider = { true },
            hasShizukuProvider = { true },
            rootInvoker = { block -> block(rootBridge) },
            shizukuInvoker = { block ->
                shizukuUsed = true
                block(fakeBridge(root = false))
            }
        )

        val error = runCatching {
            client.withBridge<Unit> { throw IllegalStateException("operation failed") }
        }.exceptionOrNull()

        assertEquals("operation failed", error?.message)
        assertFalse(shizukuUsed)
    }

    @Test
    fun withBridge_usesShizukuWhenRootUnavailable() = runBlocking {
        val shizukuBridge = fakeBridge(root = false)
        var shizukuUsed = false
        val client = DefaultHealthConnectBridgeClient(
            context = dummyContext(),
            hasRootProvider = { false },
            hasShizukuProvider = { true },
            rootInvoker = { error("root should not be called") },
            shizukuInvoker = { block ->
                shizukuUsed = true
                block(shizukuBridge)
            }
        )

        val isRoot = client.withBridge { it.isRootProcess() }

        assertTrue(shizukuUsed)
        assertFalse(isRoot)
    }

    @Test
    fun zipAndExtractSingleEntry_roundTripsDatabaseFile() {
        val sourceDb = File(tempFolder.root, "source.db").apply {
            writeBytes("SQLite format 3\u0000test-payload".toByteArray())
        }
        val zipFile = File(tempFolder.root, "transfer.zip")
        val extractedDb = File(tempFolder.root, "extracted.db")

        assertTrue(
            HealthConnectBackupRepository.zipSingleEntry(
                sourceFile = sourceDb,
                entryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                destZip = zipFile
            )
        )
        assertTrue(
            HealthConnectBackupRepository.extractSingleZipEntry(
                zipFile = zipFile,
                targetEntryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                destFile = extractedDb
            )
        )
        assertEquals(sourceDb.readText(), extractedDb.readText())
    }

    @Test
    fun extractSingleZipEntry_returnsFalseWhenTargetMissing() {
        val sourceFile = File(tempFolder.root, "other.txt").apply { writeText("hello") }
        val zipFile = File(tempFolder.root, "other.zip")
        val extractedDb = File(tempFolder.root, "extracted.db")

        assertTrue(HealthConnectBackupRepository.zipSingleEntry(sourceFile, "other.txt", zipFile))
        assertFalse(
            HealthConnectBackupRepository.extractSingleZipEntry(
                zipFile = zipFile,
                targetEntryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                destFile = extractedDb
            )
        )
    }
}

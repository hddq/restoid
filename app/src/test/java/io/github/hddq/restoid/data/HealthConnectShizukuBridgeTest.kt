package io.github.hddq.restoid.data

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.IBinder
import io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

    private fun testContext(cacheDir: File = tempFolder.root): Context = object : ContextWrapper(null) {
        override fun getCacheDir(): File = cacheDir
    }

    private fun fakeBridge(
        root: Boolean,
        onExportContentUri: (String, Int) -> String = { _, _ -> """{"ok":true}""" },
        onImportContentUri: (String, Int) -> String = { _, _ -> """{"ok":true}""" },
        onCancel: () -> Unit = {}
    ): IHealthConnectBackupBridge = object : IHealthConnectBackupBridge {
        override fun asBinder(): IBinder? = null
        override fun destroy() = Unit
        override fun isRootProcess(): Boolean = root
        override fun isSupported(userId: Int): Boolean = true
        override fun exportToDirectory(outputDirPath: String?, userId: Int): String = """{"ok":true}"""
        override fun exportToContentUri(contentUriString: String?, userId: Int): String =
            onExportContentUri(contentUriString.orEmpty(), userId)
        override fun importFromDirectory(inputDirPath: String?, userId: Int): String = """{"ok":true}"""
        override fun importFromContentUri(contentUriString: String?, userId: Int): String =
            onImportContentUri(contentUriString.orEmpty(), userId)
        override fun cancelCurrentOperation() = onCancel()
    }

    private fun fixedBridgeClient(bridge: IHealthConnectBackupBridge): HealthConnectBridgeClient =
        object : HealthConnectBridgeClient {
            override fun isAvailable(): Boolean = true
            override suspend fun <T> withBridge(block: suspend (IHealthConnectBackupBridge) -> T): T = block(bridge)
        }

    @Test
    fun isAvailable_reflectsRootOrShizuku() {
        val neither = DefaultHealthConnectBridgeClient(testContext(), hasRootProvider = { false }, hasShizukuProvider = { false })
        val shizukuOnly = DefaultHealthConnectBridgeClient(testContext(), hasRootProvider = { false }, hasShizukuProvider = { true })
        val rootOnly = DefaultHealthConnectBridgeClient(testContext(), hasRootProvider = { true }, hasShizukuProvider = { false })

        assertFalse(neither.isAvailable())
        assertTrue(shizukuOnly.isAvailable())
        assertTrue(rootOnly.isAvailable())
    }

    @Test
    fun withBridge_prefersRootAndFallsBackToShizukuOnBindFailure() = runBlocking {
        val shizukuBridge = fakeBridge(root = false)
        var shizukuUsed = false
        val client = DefaultHealthConnectBridgeClient(
            context = testContext(),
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
            context = testContext(),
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
            context = testContext(),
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
    fun zipSingleEntry_usesNoCompressionForEphemeralTransferAndRoundTripsLargePayload() {
        val payload = ByteArray(256 * 1024) { 'A'.code.toByte() }
        val sourceDb = File(tempFolder.root, "compressible.db").apply { writeBytes(payload) }
        val zipFile = File(tempFolder.root, "transfer_nocomp.zip")
        val extractedDb = File(tempFolder.root, "extracted_nocomp.db")

        assertTrue(
            HealthConnectBackupRepository.zipSingleEntry(
                sourceFile = sourceDb,
                entryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                destZip = zipFile
            )
        )
        // NO_COMPRESSION emits stored DEFLATE blocks, so a highly compressible payload stays >= raw size.
        assertTrue("Expected uncompressed staging zip >= source size, got ${zipFile.length()}", zipFile.length() >= payload.size)
        assertTrue(
            HealthConnectBackupRepository.extractSingleZipEntry(
                zipFile = zipFile,
                targetEntryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                destFile = extractedDb
            )
        )
        assertTrue(payload.contentEquals(extractedDb.readBytes()))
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

    @Test
    fun exportHealthConnect_shizukuSuccess_extractsDbWritesManifestRevokesGrantAndCleansTransferZip() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache")
        val outputDir = tempFolder.newFolder("out")
        val sourceDb = File(tempFolder.root, "hc_source.db").apply { writeText("fake-sqlite-db-bytes") }
        var createdTransferZip: File? = null
        val granted = mutableListOf<Int>()
        val revoked = mutableListOf<Int>()

        val bridge = fakeBridge(
            root = false,
            onExportContentUri = { _, _ ->
                val targetZip = requireNotNull(createdTransferZip)
                assertTrue(
                    HealthConnectBackupRepository.zipSingleEntry(
                        sourceFile = sourceDb,
                        entryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                        destZip = targetZip
                    )
                )
                """{"ok":true}"""
            }
        )

        val repo = HealthConnectBackupRepository(
            context = testContext(cacheDir),
            bridgeClient = fixedBridgeClient(bridge),
            inspectDatabase = { 21 to 42 },
            contentUriProvider = { file ->
                createdTransferZip = file
                "content://io.github.hddq.restoid.test.fileprovider/${file.name}"
            },
            grantUriPermission = { _, flags -> granted.add(flags) },
            revokeUriPermission = { _, flags -> revoked.add(flags) },
            isEnvironmentSupported = { true },
            userIdProvider = { 0 }
        )

        val result = repo.exportHealthConnect(outputDir)

        assertEquals(42, result.recordCount)
        assertEquals(21, result.hcVersion)
        assertEquals(1, result.chunkCount)
        val expectedFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        assertEquals(listOf(expectedFlags), granted)
        assertEquals(listOf(expectedFlags), revoked)
        assertFalse(requireNotNull(createdTransferZip).exists())

        val extractedDb = File(outputDir, HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME)
        val manifestFile = File(outputDir, HealthConnectBackupBridgeImpl.MANIFEST_FILE_NAME)
        assertTrue(extractedDb.isFile)
        assertEquals("fake-sqlite-db-bytes", extractedDb.readText())
        assertTrue(manifestFile.isFile)
        val manifest = Json.parseToJsonElement(manifestFile.readText()).jsonObject
        assertEquals(21, manifest["dbVersion"]!!.jsonPrimitive.int)
        assertEquals(42, manifest["recordCount"]!!.jsonPrimitive.int)
    }

    @Test
    fun exportHealthConnect_shizukuBridgeError_revokesGrantAndDeletesTransferZip() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache_err")
        val outputDir = tempFolder.newFolder("out_err")
        var createdTransferZip: File? = null
        val granted = mutableListOf<Int>()
        val revoked = mutableListOf<Int>()

        val bridge = fakeBridge(
            root = false,
            onExportContentUri = { _, _ -> """{"ok":false,"error":"scheduled export active"}""" }
        )

        val repo = HealthConnectBackupRepository(
            context = testContext(cacheDir),
            bridgeClient = fixedBridgeClient(bridge),
            inspectDatabase = { 21 to 0 },
            contentUriProvider = { file ->
                createdTransferZip = file
                "content://io.github.hddq.restoid.test.fileprovider/${file.name}"
            },
            grantUriPermission = { _, flags -> granted.add(flags) },
            revokeUriPermission = { _, flags -> revoked.add(flags) },
            isEnvironmentSupported = { true },
            userIdProvider = { 0 }
        )

        val error = runCatching { repo.exportHealthConnect(outputDir) }.exceptionOrNull()

        assertEquals("scheduled export active", error?.message)
        assertEquals(granted, revoked)
        assertEquals(1, revoked.size)
        assertFalse(requireNotNull(createdTransferZip).exists())
    }

    @Test
    fun exportHealthConnect_shizukuEmptyExportWithPopulatedTypes_failsAndDeletesDb() = runBlocking {
        val outputDir = tempFolder.newFolder("out_empty")
        val sourceDb = File(tempFolder.root, "hc_empty.db").apply { writeText("empty-db") }
        var createdTransferZip: File? = null

        fun repoReporting(populatedJson: String) = HealthConnectBackupRepository(
            context = testContext(tempFolder.newFolder()),
            bridgeClient = fixedBridgeClient(
                fakeBridge(
                    root = false,
                    onExportContentUri = { _, _ ->
                        HealthConnectBackupRepository.zipSingleEntry(
                            sourceFile = sourceDb,
                            entryName = HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME,
                            destZip = requireNotNull(createdTransferZip)
                        )
                        populatedJson
                    }
                )
            ),
            inspectDatabase = { 21 to 0 },
            contentUriProvider = { file ->
                createdTransferZip = file
                "content://io.github.hddq.restoid.test.fileprovider/${file.name}"
            },
            grantUriPermission = { _, _ -> },
            revokeUriPermission = { _, _ -> },
            isEnvironmentSupported = { true },
            userIdProvider = { 0 }
        )

        val error = runCatching {
            repoReporting("""{"ok":true,"populatedRecordTypes":3}""").exportHealthConnect(outputDir)
        }.exceptionOrNull()
        assertTrue("Expected empty-export error, got: ${error?.message}", error?.message.orEmpty().contains("empty export"))
        assertFalse(File(outputDir, HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME).exists())
        assertFalse(File(outputDir, HealthConnectBackupBridgeImpl.MANIFEST_FILE_NAME).exists())

        // A genuinely empty Health Connect (no populated types) is still a valid backup.
        val emptyResult = repoReporting("""{"ok":true,"populatedRecordTypes":0}""").exportHealthConnect(outputDir)
        assertEquals(0, emptyResult.recordCount)
    }

    @Test
    fun exportHealthConnect_shizukuCancelled_revokesGrantAndDeletesTransferZip() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache_cancel")
        val outputDir = tempFolder.newFolder("out_cancel")
        var createdTransferZip: File? = null
        var cancelCalled = false
        var stop = false
        val granted = mutableListOf<Int>()
        val revoked = mutableListOf<Int>()

        val bridge = fakeBridge(
            root = false,
            onExportContentUri = { _, _ -> error("should not run after stop") },
            onCancel = { cancelCalled = true }
        )

        val repo = HealthConnectBackupRepository(
            context = testContext(cacheDir),
            bridgeClient = fixedBridgeClient(bridge),
            inspectDatabase = { 21 to 0 },
            contentUriProvider = { file ->
                createdTransferZip = file
                stop = true
                "content://io.github.hddq.restoid.test.fileprovider/${file.name}"
            },
            grantUriPermission = { _, flags -> granted.add(flags) },
            revokeUriPermission = { _, flags -> revoked.add(flags) },
            isEnvironmentSupported = { true },
            userIdProvider = { 0 }
        )

        val error = runCatching { repo.exportHealthConnect(outputDir, shouldStop = { stop }) }.exceptionOrNull()

        assertEquals(HealthConnectBackupBridgeImpl.ERR_CANCELLED, error?.message)
        assertTrue(cancelCalled)
        assertEquals(granted, revoked)
        assertEquals(1, revoked.size)
        assertFalse(requireNotNull(createdTransferZip).exists())
    }

    @Test
    fun importHealthConnect_shizukuSuccess_zipsDbGrantsRevokesAndCleansTransferZip() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache_imp")
        val inputDir = tempFolder.newFolder("in_imp")
        File(inputDir, HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME).writeText("db-to-restore")
        File(inputDir, HealthConnectBackupBridgeImpl.MANIFEST_FILE_NAME).writeText("""{"recordCount":17}""")

        var createdTransferZip: File? = null
        var zipPresentDuringBridgeCall = false
        val granted = mutableListOf<Int>()
        val revoked = mutableListOf<Int>()

        val bridge = fakeBridge(
            root = false,
            onImportContentUri = { _, _ ->
                val zip = requireNotNull(createdTransferZip)
                zipPresentDuringBridgeCall = zip.isFile && zip.length() > 0L
                """{"ok":true}"""
            }
        )

        val repo = HealthConnectBackupRepository(
            context = testContext(cacheDir),
            bridgeClient = fixedBridgeClient(bridge),
            contentUriProvider = { file ->
                createdTransferZip = file
                "content://io.github.hddq.restoid.test.fileprovider/${file.name}"
            },
            grantUriPermission = { _, flags -> granted.add(flags) },
            revokeUriPermission = { _, flags -> revoked.add(flags) },
            isEnvironmentSupported = { true },
            userIdProvider = { 0 }
        )

        val result = repo.importHealthConnect(inputDir)

        assertTrue(zipPresentDuringBridgeCall)
        assertEquals(17, result.restoredCount)
        assertEquals(0, result.failedCount)
        assertEquals(listOf(Intent.FLAG_GRANT_READ_URI_PERMISSION), granted)
        assertEquals(listOf(Intent.FLAG_GRANT_READ_URI_PERMISSION), revoked)
        assertFalse(requireNotNull(createdTransferZip).exists())
    }

    @Test
    fun importHealthConnect_shizukuBridgeError_revokesGrantAndDeletesTransferZip() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache_imp_err")
        val inputDir = tempFolder.newFolder("in_imp_err")
        File(inputDir, HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME).writeText("db-to-restore")

        var createdTransferZip: File? = null
        val granted = mutableListOf<Int>()
        val revoked = mutableListOf<Int>()

        val bridge = fakeBridge(
            root = false,
            onImportContentUri = { _, _ -> """{"ok":false,"error":"version mismatch"}""" }
        )

        val repo = HealthConnectBackupRepository(
            context = testContext(cacheDir),
            bridgeClient = fixedBridgeClient(bridge),
            contentUriProvider = { file ->
                createdTransferZip = file
                "content://io.github.hddq.restoid.test.fileprovider/${file.name}"
            },
            grantUriPermission = { _, flags -> granted.add(flags) },
            revokeUriPermission = { _, flags -> revoked.add(flags) },
            isEnvironmentSupported = { true },
            userIdProvider = { 0 }
        )

        val error = runCatching { repo.importHealthConnect(inputDir) }.exceptionOrNull()

        assertEquals("version mismatch", error?.message)
        assertEquals(granted, revoked)
        assertEquals(1, revoked.size)
        assertFalse(requireNotNull(createdTransferZip).exists())
    }

    @Test
    fun importHealthConnect_shizukuCancelled_revokesGrantAndDeletesTransferZip() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache_imp_cancel")
        val inputDir = tempFolder.newFolder("in_imp_cancel")
        File(inputDir, HealthConnectBackupBridgeImpl.EXPORT_DB_FILE_NAME).writeText("db-to-restore")

        var createdTransferZip: File? = null
        var cancelCalled = false
        var stop = false
        val granted = mutableListOf<Int>()
        val revoked = mutableListOf<Int>()

        val bridge = fakeBridge(
            root = false,
            onImportContentUri = { _, _ -> error("should not run after stop") },
            onCancel = { cancelCalled = true }
        )

        val repo = HealthConnectBackupRepository(
            context = testContext(cacheDir),
            bridgeClient = fixedBridgeClient(bridge),
            contentUriProvider = { file ->
                createdTransferZip = file
                stop = true
                "content://io.github.hddq.restoid.test.fileprovider/${file.name}"
            },
            grantUriPermission = { _, flags -> granted.add(flags) },
            revokeUriPermission = { _, flags -> revoked.add(flags) },
            isEnvironmentSupported = { true },
            userIdProvider = { 0 }
        )

        val error = runCatching { repo.importHealthConnect(inputDir, shouldStop = { stop }) }.exceptionOrNull()

        assertEquals(HealthConnectBackupBridgeImpl.ERR_CANCELLED, error?.message)
        assertTrue(cancelCalled)
        assertEquals(granted, revoked)
        assertEquals(1, revoked.size)
        assertFalse(requireNotNull(createdTransferZip).exists())
    }
}

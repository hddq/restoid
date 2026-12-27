package io.github.hddq.restoid.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.InvalidKeyException
import java.security.UnrecoverableKeyException
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

class CryptoHelperTest {

    private fun generateAesKey(): SecretKey {
        val gen = KeyGenerator.getInstance("AES")
        gen.init(256)
        return gen.generateKey()
    }

    @Test
    fun aesGcmCryptoEngine_cachesKeyHandleAcrossEncryptAndDecryptCalls() {
        var loadCount = 0
        var regenCount = 0
        val key = generateAesKey()

        val engine = CryptoHelper.AesGcmCryptoEngine(
            loadOrCreateKey = {
                loadCount++
                key
            },
            regenerateKey = {
                regenCount++
                generateAesKey()
            },
            encodeBase64 = { Base64.getEncoder().encodeToString(it) },
            decodeBase64 = { Base64.getDecoder().decode(it) }
        )

        repeat(25) { idx ->
            val plain = "secret-password-$idx"
            val encrypted = engine.encrypt(plain)
            val decrypted = engine.decryptDetailed(encrypted)
            assertEquals(CryptoHelper.DecryptionResult.Success(plain), decrypted)
        }

        assertEquals(1, loadCount)
        assertEquals(0, regenCount)
    }

    @Test
    fun aesGcmCryptoEngine_invalidatesAndRegeneratesKeyOnUnrecoverableError() {
        var loadCount = 0
        var regenCount = 0
        var failLoad = true
        val replacementKey = generateAesKey()

        val engine = CryptoHelper.AesGcmCryptoEngine(
            loadOrCreateKey = {
                loadCount++
                if (failLoad) throw UnrecoverableKeyException("stale key")
                replacementKey
            },
            regenerateKey = {
                regenCount++
                replacementKey
            },
            encodeBase64 = { Base64.getEncoder().encodeToString(it) },
            decodeBase64 = { Base64.getDecoder().decode(it) }
        )

        val encrypted = engine.encrypt("recovered-secret")
        assertEquals(1, loadCount)
        assertEquals(1, regenCount)

        // Subsequent decrypt uses the regenerated cached handle without reloading.
        failLoad = false
        assertEquals(
            CryptoHelper.DecryptionResult.Success("recovered-secret"),
            engine.decryptDetailed(encrypted)
        )
        assertEquals(1, loadCount)

        // Explicit invalidation forces next call to reload from backing store.
        engine.invalidateCachedKey()
        assertEquals(
            CryptoHelper.DecryptionResult.Success("recovered-secret"),
            engine.decryptDetailed(encrypted)
        )
        assertEquals(2, loadCount)
    }

    @Test
    fun aesGcmCryptoEngine_handlesCorruptCiphertextAndKeyInvalidationOnDecrypt() {
        val key = generateAesKey()
        var shouldFailLoad = false
        var loadCount = 0

        val engine = CryptoHelper.AesGcmCryptoEngine(
            loadOrCreateKey = {
                loadCount++
                if (shouldFailLoad) throw UnrecoverableKeyException("gone")
                key
            },
            regenerateKey = ::generateAesKey,
            encodeBase64 = { Base64.getEncoder().encodeToString(it) },
            decodeBase64 = { Base64.getDecoder().decode(it) }
        )

        assertTrue(engine.decryptDetailed("not-a-valid-payload") is CryptoHelper.DecryptionResult.Invalid)

        val encrypted = engine.encrypt("hello")
        val parts = encrypted.split("]")
        val ctBytes = Base64.getDecoder().decode(parts[1])
        ctBytes[0] = (ctBytes[0].toInt() xor 0xFF).toByte()
        val tampered = "${parts[0]}]${Base64.getEncoder().encodeToString(ctBytes)}"
        assertTrue(engine.decryptDetailed(tampered) is CryptoHelper.DecryptionResult.Invalid)
        // Corrupt ciphertext must NOT evict a healthy cached key handle.
        assertEquals(1, loadCount)

        engine.invalidateCachedKey()
        shouldFailLoad = true
        assertTrue(engine.decryptDetailed(encrypted) is CryptoHelper.DecryptionResult.Invalid)
        assertEquals(2, loadCount)
    }

    @Test
    fun aesGcmCryptoEngine_genericInvalidKeyReloadsWithoutDeletingSharedKey() {
        var loadCount = 0
        var regenCount = 0
        val badKey = SecretKeySpec(ByteArray(3), "AES") // invalid AES key length triggers generic InvalidKeyException
        val goodKey = generateAesKey()

        // Transient rejection on cached handle recovers via reload without calling regenerateKey.
        val recoveringEngine = CryptoHelper.AesGcmCryptoEngine(
            loadOrCreateKey = {
                loadCount++
                if (loadCount == 1) badKey else goodKey
            },
            regenerateKey = {
                regenCount++
                generateAesKey()
            },
            encodeBase64 = { Base64.getEncoder().encodeToString(it) },
            decodeBase64 = { Base64.getDecoder().decode(it) }
        )

        val encrypted = recoveringEngine.encrypt("keep-existing-key")
        assertEquals(2, loadCount)
        assertEquals(0, regenCount)
        assertEquals(
            CryptoHelper.DecryptionResult.Success("keep-existing-key"),
            recoveringEngine.decryptDetailed(encrypted)
        )

        // Persistent generic InvalidKeyException must propagate without retiring the shared device key.
        var persistentRegenCount = 0
        val failingEngine = CryptoHelper.AesGcmCryptoEngine(
            loadOrCreateKey = { badKey },
            regenerateKey = {
                persistentRegenCount++
                goodKey
            },
            encodeBase64 = { Base64.getEncoder().encodeToString(it) },
            decodeBase64 = { Base64.getDecoder().decode(it) }
        )
        try {
            failingEngine.encrypt("should-not-wipe-key")
            fail("Expected InvalidKeyException to propagate")
        } catch (_: InvalidKeyException) {
            // Expected
        }
        assertEquals(0, persistentRegenCount)
    }
}

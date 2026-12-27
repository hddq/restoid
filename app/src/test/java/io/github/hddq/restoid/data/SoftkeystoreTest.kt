package io.github.hddq.restoid.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftkeystoreTest {

    @Test
    fun buildExportScripts_inlineTempCleanupAndPreserveSubshellExitCode() {
        val keysScript = Softkeystore.buildExportKeysScript(
            userId = 0,
            tempFilePath = "/data/user/0/io.github.hddq.restoid/cache/softkeystore_test",
            packages = listOf("com.example.one", "com.example.two")
        )
        assertTrue(keysScript.contains("export --user 0 '/data/user/0/io.github.hddq.restoid/cache/softkeystore_test' 'com.example.one' 'com.example.two'"))
        assertTrue(keysScript.contains("&& cat '/data/user/0/io.github.hddq.restoid/cache/softkeystore_test'"))
        assertTrue(keysScript.contains("_rc=\$?; rm -f '/data/user/0/io.github.hddq.restoid/cache/softkeystore_test'; (exit \$_rc)"))
        assertFalse(keysScript.endsWith("; exit \$_rc"))

        val identityScript = Softkeystore.buildExportIdentityScript(
            tempFilePath = "/data/user/0/io.github.hddq.restoid/cache/softkeystore_id"
        )
        assertTrue(identityScript.contains("identity export '/data/user/0/io.github.hddq.restoid/cache/softkeystore_id'"))
        assertTrue(identityScript.contains("&& base64 -w 0 '/data/user/0/io.github.hddq.restoid/cache/softkeystore_id'"))
        assertTrue(identityScript.contains("_rc=\$?; rm -f '/data/user/0/io.github.hddq.restoid/cache/softkeystore_id'; (exit \$_rc)"))
    }
}

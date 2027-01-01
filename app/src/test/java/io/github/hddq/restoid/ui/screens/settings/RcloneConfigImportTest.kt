package io.github.hddq.restoid.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class RcloneConfigImportTest {

    @Test
    fun readTextUpTo_returnsTextAtLimit() {
        val text = "[remote]\ntype = ftp\n"
        val bytes = text.toByteArray(Charsets.UTF_8)
        assertEquals(text, readTextUpTo(ByteArrayInputStream(bytes), maxBytes = bytes.size))
    }

    @Test
    fun readTextUpTo_returnsNullWhenLargerThanLimit() {
        assertNull(readTextUpTo(ByteArrayInputStream(ByteArray(11)), maxBytes = 10))
    }
}

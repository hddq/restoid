package io.github.hddq.restoid.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TrimForgetHostsTest {

    @Test
    fun trimsDropsBlanksAndDeduplicatesKeepingFirstSeenOrder() {
        val trimmed = trimForgetHosts(listOf("  Pixel-8  ", "", "   ", "\tTablet\n", "Pixel-8", "NAS", "Tablet"))

        assertEquals(listOf("Pixel-8", "Tablet", "NAS"), trimmed)
    }

    @Test
    fun keepsInteriorWhitespaceAndCase() {
        val trimmed = trimForgetHosts(listOf(" Work  Tablet ", "nas", "NAS"))

        assertEquals(listOf("Work  Tablet", "nas", "NAS"), trimmed)
    }

    @Test
    fun keepsNonWhitespaceControlCharacters() {
        // Only the UI normalizer strips control characters; the run request path only trims.
        assertEquals(listOf("host\u0000"), trimForgetHosts(listOf(" host\u0000 ")))
    }

    @Test
    fun emptyInputGivesEmptyList() {
        assertEquals(emptyList<String>(), trimForgetHosts(emptyList()))
        assertEquals(emptyList<String>(), trimForgetHosts(listOf(" ", "\n")))
    }
}

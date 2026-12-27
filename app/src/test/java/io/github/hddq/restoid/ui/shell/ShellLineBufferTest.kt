package io.github.hddq.restoid.ui.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ShellLineBufferTest {

    @Test
    fun `append assigns monotonic ids and bounds buffer at maxLines`() {
        val buffer = ShellLineBuffer(maxLines = 5)
        repeat(12) { index ->
            buffer.append("line-$index")
        }

        val snapshot = buffer.snapshot()
        assertEquals(5, snapshot.size)
        assertEquals(listOf(7L, 8L, 9L, 10L, 11L), snapshot.map { it.id })
        assertEquals(listOf("line-7", "line-8", "line-9", "line-10", "line-11"), snapshot.map { it.text })
    }

    @Test
    fun `snapshotIfDirty returns null until new lines arrive and advances last id when full`() {
        val buffer = ShellLineBuffer(maxLines = 3)
        assertNull(buffer.snapshotIfDirty())

        buffer.append("a")
        buffer.append("b")
        buffer.append("c")
        val first = buffer.snapshotIfDirty()
        assertNotNull(first)
        assertEquals(listOf(0L, 1L, 2L), first!!.map { it.id })
        assertNull(buffer.snapshotIfDirty())

        // Once at capacity, size stays 3 but last id advances so auto-scroll triggers.
        buffer.append("d")
        val second = buffer.snapshotIfDirty()
        assertNotNull(second)
        assertEquals(3, second!!.size)
        assertEquals(3L, second.last().id)
        assertEquals("d", second.last().text)
        assertNull(buffer.snapshotIfDirty())
    }
}

package io.github.hddq.restoid.ui.operation

import io.github.hddq.restoid.data.OperationAction
import io.github.hddq.restoid.data.OperationStatus
import io.github.hddq.restoid.data.OperationTrigger
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

class OperationLogFilterStateTest {

    // The filter sheet keeps its draft with rememberSaveable, which stores it in the saved-instance Bundle.
    @Test
    fun `filter draft survives a Java serialization round trip`() {
        val draft = OperationLogFilterState(
            statuses = setOf(OperationStatus.FAILED) + OperationStatus.SUCCESS,
            triggers = setOf(OperationTrigger.MANUAL),
            actions = setOf(OperationAction.BACKUP, OperationAction.FORGET) - OperationAction.FORGET,
            sourceNames = setOf("Nightly"),
            dateRange = OperationLogDateRange.LAST_7_DAYS
        )

        val bytes = ByteArrayOutputStream().also { out ->
            ObjectOutputStream(out).use { it.writeObject(draft) }
        }.toByteArray()
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() }

        assertEquals(draft, restored)
    }
}

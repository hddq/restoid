package io.github.hddq.restoid.data

import android.os.IBinder
import io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuUserServiceDestroyTest {

    @Test
    fun aidlStubs_exposeShizukuDestroyTransactionCode() {
        val expected = IBinder.FIRST_CALL_TRANSACTION + 16777114
        val privilegedCode = IPrivilegedBridge.Stub::class.java
            .getDeclaredField("TRANSACTION_destroy")
            .apply { isAccessible = true }
            .getInt(null)
        val healthConnectCode = IHealthConnectBackupBridge.Stub::class.java
            .getDeclaredField("TRANSACTION_destroy")
            .apply { isAccessible = true }
            .getInt(null)

        assertEquals(expected, privilegedCode)
        assertEquals(expected, healthConnectCode)
    }

    @Test
    fun rootBridgeImpls_destroyIsNoOp() {
        PrivilegedBridgeImpl().destroy()
        HealthConnectBackupBridgeImpl().destroy()
    }

    @Test
    fun shizukuServices_preserveNoArgConstructorAndDeclareDestroy() {
        PrivilegedShizukuService::class.java.getDeclaredConstructor()
        PrivilegedShizukuService::class.java.getDeclaredMethod("destroy")
        HealthConnectShizukuService::class.java.getDeclaredConstructor()
        HealthConnectShizukuService::class.java.getDeclaredMethod("destroy")
    }
}

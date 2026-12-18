package io.github.hddq.restoid.data

import android.os.IBinder
import io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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

    @Test
    fun refCountedSession_nestedReentrantCallsReuseWithoutDeadlockAndUnbindOnce() = runBlocking {
        val session = RefCountedShizukuSession<String>()
        var bindCount = 0
        val unbindCalls = mutableListOf<Boolean>()

        val bind: suspend (() -> Unit) -> ShizukuSessionHandle<String> = {
            val id = "bridge-${++bindCount}"
            ShizukuSessionHandle(
                bridge = id,
                isAlive = { true },
                unbind = { remove -> unbindCalls.add(remove) }
            )
        }

        val result = session.withSession(bind) { outerBridge ->
            val innerBridge = session.withSession(bind) { inner ->
                assertEquals(1, bindCount)
                assertEquals(emptyList<Boolean>(), unbindCalls)
                inner
            }
            assertSame(outerBridge, innerBridge)
            // Still inside outer session: must not have unbound yet.
            assertEquals(emptyList<Boolean>(), unbindCalls)
            outerBridge
        }

        assertEquals("bridge-1", result)
        assertEquals(1, bindCount)
        assertEquals(listOf(true), unbindCalls)
    }

    @Test
    fun refCountedSession_concurrentOverlappingCallsShareAndUnbindAfterLastCompletes() = runBlocking {
        val session = RefCountedShizukuSession<String>()
        var bindCount = 0
        val unbindCalls = mutableListOf<Boolean>()
        val firstEntered = CompletableDeferred<Unit>()
        val allowFirstToFinish = CompletableDeferred<Unit>()

        val bind: suspend (() -> Unit) -> ShizukuSessionHandle<String> = {
            val id = "bridge-${++bindCount}"
            ShizukuSessionHandle(
                bridge = id,
                isAlive = { true },
                unbind = { remove -> unbindCalls.add(remove) }
            )
        }

        val first = async(Dispatchers.Default) {
            session.withSession(bind) { bridge ->
                firstEntered.complete(Unit)
                allowFirstToFinish.await()
                bridge
            }
        }
        firstEntered.await()

        // Second concurrent caller finishes while first is still active.
        val secondBridge = session.withSession(bind) { bridge -> bridge }
        assertEquals("bridge-1", secondBridge)
        assertEquals(1, bindCount)
        assertEquals(emptyList<Boolean>(), unbindCalls)

        allowFirstToFinish.complete(Unit)
        assertEquals("bridge-1", first.await())
        assertEquals(1, bindCount)
        assertEquals(listOf(true), unbindCalls)
    }

    @Test
    fun refCountedSession_rebindsAfterDisconnectWithoutRemovingReplacement() = runBlocking {
        val session = RefCountedShizukuSession<String>()
        var bindCount = 0
        val unbindCalls = mutableListOf<Pair<String, Boolean>>()
        val disconnectCallbacks = mutableListOf<() -> Unit>()
        val firstEntered = CompletableDeferred<Unit>()
        val allowFirstToFinish = CompletableDeferred<Unit>()

        val bind: suspend (() -> Unit) -> ShizukuSessionHandle<String> = { onDisconnect ->
            val id = "bridge-${++bindCount}"
            disconnectCallbacks.add(onDisconnect)
            ShizukuSessionHandle(
                bridge = id,
                isAlive = { true },
                unbind = { remove -> unbindCalls.add(id to remove) }
            )
        }

        val first = async(Dispatchers.Default) {
            session.withSession(bind) { bridge ->
                firstEntered.complete(Unit)
                allowFirstToFinish.await()
                bridge
            }
        }
        firstEntered.await()

        // Simulate onServiceDisconnected while first caller is still active.
        disconnectCallbacks[0].invoke()

        // Next caller must rebind a fresh session.
        val secondEntered = CompletableDeferred<Unit>()
        val allowSecondToFinish = CompletableDeferred<Unit>()
        val second = async(Dispatchers.Default) {
            session.withSession(bind) { bridge ->
                secondEntered.complete(Unit)
                allowSecondToFinish.await()
                bridge
            }
        }
        secondEntered.await()
        assertEquals(2, bindCount)

        // First caller finishes on the dead session: unbinds with remove = false so bridge-2 stays alive.
        allowFirstToFinish.complete(Unit)
        assertEquals("bridge-1", first.await())
        assertEquals(listOf("bridge-1" to false), unbindCalls)

        // Second caller finishes: unbinds bridge-2 with remove = true.
        allowSecondToFinish.complete(Unit)
        assertEquals("bridge-2", second.await())
        assertEquals(listOf("bridge-1" to false, "bridge-2" to true), unbindCalls)
    }
}

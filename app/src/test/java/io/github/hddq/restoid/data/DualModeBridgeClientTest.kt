package io.github.hddq.restoid.data

import android.content.ContextWrapper
import android.os.Binder
import android.os.IBinder
import android.os.IInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class DualModeBridgeClientTest {

    private interface FakeBridge : IInterface {
        val tag: String
    }

    private fun fakeBridge(tag: String): FakeBridge = object : FakeBridge {
        override val tag: String = tag
        override fun asBinder(): IBinder = Binder()
    }

    private fun client(
        hasRoot: Boolean = false,
        hasShizuku: Boolean = false,
        rootInvoker: (suspend (suspend (FakeBridge) -> Any?) -> Any?)? = null,
        shizukuInvoker: (suspend (suspend (FakeBridge) -> Any?) -> Any?)? = null
    ): DualModeBridgeClient<FakeBridge> = DualModeBridgeClient(
        context = ContextWrapper(null),
        rootServiceClass = PrivilegedRootService::class.java,
        shizukuServiceClass = PrivilegedShizukuService::class.java,
        shizukuProcessSuffix = "test",
        asInterface = { null },
        shizukuSession = RefCountedShizukuSession(),
        hasRootProvider = { hasRoot },
        hasShizukuProvider = { hasShizuku },
        rootInvoker = rootInvoker,
        shizukuInvoker = shizukuInvoker
    )

    @Test
    fun isAvailable_reflectsRootAndShizukuProviders() {
        assertFalse(client(hasRoot = false, hasShizuku = false).isAvailable())
        assertTrue(client(hasRoot = true, hasShizuku = false).isAvailable())
        assertTrue(client(hasRoot = false, hasShizuku = true).isAvailable())
        assertTrue(client(hasRoot = true, hasShizuku = true).isAvailable())
    }

    @Test
    fun withBridge_throwsWhenNeitherRootNorShizukuAvailable() = runBlocking {
        val error = runCatching {
            client(hasRoot = false, hasShizuku = false).withBridge { it.tag }
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertEquals("Root or Shizuku access is required", error?.message)
    }

    @Test
    fun withBridge_prefersRootWhenAvailable() = runBlocking {
        val rootBridge = fakeBridge("root")
        var shizukuCalled = false
        val c = client(
            hasRoot = true,
            hasShizuku = true,
            rootInvoker = { block -> block(rootBridge) },
            shizukuInvoker = { block ->
                shizukuCalled = true
                block(fakeBridge("shizuku"))
            }
        )

        assertEquals("root", c.withBridge { it.tag })
        assertFalse(shizukuCalled)
    }

    @Test
    fun withBridge_fallsBackToShizukuWhenRootBindFailsBeforeBlockStarts() = runBlocking {
        val shizukuBridge = fakeBridge("shizuku")
        val c = client(
            hasRoot = true,
            hasShizuku = true,
            rootInvoker = { throw IllegalStateException("root bind failed") },
            shizukuInvoker = { block -> block(shizukuBridge) }
        )

        assertEquals("shizuku", c.withBridge { it.tag })
    }

    @Test
    fun withBridge_doesNotFallbackWhenBlockThrowsAfterRootBound() = runBlocking {
        val rootBridge = fakeBridge("root")
        var shizukuCalled = false
        val c = client(
            hasRoot = true,
            hasShizuku = true,
            rootInvoker = { block -> block(rootBridge) },
            shizukuInvoker = { block ->
                shizukuCalled = true
                block(fakeBridge("shizuku"))
            }
        )

        val error = runCatching {
            c.withBridge<Unit> { throw IllegalStateException("inner failure") }
        }.exceptionOrNull()

        assertEquals("inner failure", error?.message)
        assertFalse(shizukuCalled)
    }

    @Test
    fun withBridge_doesNotFallbackOnCancellationException() = runBlocking {
        var shizukuCalled = false
        val c = client(
            hasRoot = true,
            hasShizuku = true,
            rootInvoker = { throw CancellationException("cancelled") },
            shizukuInvoker = { block ->
                shizukuCalled = true
                block(fakeBridge("shizuku"))
            }
        )

        val error = runCatching {
            c.withBridge { it.tag }
        }.exceptionOrNull()

        assertTrue(error is CancellationException)
        assertFalse(shizukuCalled)
    }

    @Test
    fun createBridgeServiceConnection_completesOnValidBinder() = runBlocking {
        val bridge = fakeBridge("ok")
        val deferred = CompletableDeferred<FakeBridge>()
        var disconnectCalls = 0
        val conn = createBridgeServiceConnection(
            serviceName = "TestService",
            connected = deferred,
            asInterface = { bridge },
            onDisconnect = { disconnectCalls++ }
        )

        conn.onServiceConnected(null, Binder())
        assertSame(bridge, deferred.await())

        // Disconnect after completion still notifies onDisconnect without failing.
        conn.onServiceDisconnected(null)
        assertEquals(1, disconnectCalls)
    }

    @Test
    fun createBridgeServiceConnection_failsOnNullInterface() = runBlocking {
        val deferred = CompletableDeferred<FakeBridge>()
        val conn = createBridgeServiceConnection<FakeBridge>(
            serviceName = "TestService",
            connected = deferred,
            asInterface = { null }
        )

        conn.onServiceConnected(null, null)
        val error = runCatching { deferred.await() }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertEquals("Failed to bind TestService", error?.message)
    }

    @Test
    fun createBridgeServiceConnection_failsOnEarlyDisconnect() = runBlocking {
        val deferred = CompletableDeferred<FakeBridge>()
        var disconnected = false
        val conn = createBridgeServiceConnection<FakeBridge>(
            serviceName = "TestService",
            connected = deferred,
            asInterface = { null },
            onDisconnect = { disconnected = true }
        )

        conn.onServiceDisconnected(null)
        val error = runCatching { deferred.await() }.exceptionOrNull()

        assertTrue(disconnected)
        assertTrue(error is IllegalStateException)
        assertEquals("TestService disconnected before binding", error?.message)
    }

    @Test
    fun safeCancel_swallowsExceptions() {
        var ran = false
        safeCancel {
            ran = true
            throw RuntimeException("binder dead")
        }
        assertTrue(ran)
    }

    @Test
    fun runBridgeCallWithCancellation_returnsValueWhenNotStopped() = runBlocking {
        val cancels = AtomicInteger(0)
        val result = runBridgeCallWithCancellation(
            onCancel = { cancels.incrementAndGet() },
            cancelledMessage = "Operation cancelled",
            shouldStop = { false },
            pollIntervalMs = 20L
        ) {
            "done"
        }

        assertEquals("done", result)
        assertEquals(0, cancels.get())
    }

    @Test
    fun runBridgeCallWithCancellation_cancelsImmediatelyWhenAlreadyStopped() = runBlocking {
        val cancels = AtomicInteger(0)
        var callInvoked = false
        val error = runCatching {
            runBridgeCallWithCancellation(
                onCancel = { cancels.incrementAndGet() },
                cancelledMessage = "Operation cancelled",
                shouldStop = { true },
                pollIntervalMs = 20L
            ) {
                callInvoked = true
                "done"
            }
        }.exceptionOrNull()

        assertFalse(callInvoked)
        assertTrue(cancels.get() >= 1)
        assertEquals("Operation cancelled", error?.message)
    }

    @Test
    fun runBridgeCallWithCancellation_invokesOnCancelWhenShouldStopTripsMidCall() = runBlocking {
        val stop = AtomicBoolean(false)
        val cancelObserved = CountDownLatch(1)
        val result = runBridgeCallWithCancellation(
            onCancel = { cancelObserved.countDown() },
            cancelledMessage = "Operation cancelled",
            shouldStop = { stop.get() },
            pollIntervalMs = 15L
        ) {
            stop.set(true)
            assertTrue(cancelObserved.await(2, TimeUnit.SECONDS))
            "returned"
        }

        assertEquals("returned", result)
    }

    @Test
    fun runBridgeCallWithCancellation_invokesOnCancelWhenParentCoroutineCancelled() = runBlocking {
        val entered = CountDownLatch(1)
        val releaseCall = CountDownLatch(1)
        val cancelObserved = CountDownLatch(1)

        val job = launch(Dispatchers.IO) {
            runBridgeCallWithCancellation(
                onCancel = {
                    cancelObserved.countDown()
                    releaseCall.countDown()
                },
                cancelledMessage = "Operation cancelled",
                shouldStop = { false },
                pollIntervalMs = 20L
            ) {
                entered.countDown()
                releaseCall.await(2, TimeUnit.SECONDS)
            }
        }

        assertTrue(entered.await(2, TimeUnit.SECONDS))
        job.cancel()
        assertTrue(cancelObserved.await(2, TimeUnit.SECONDS))
        job.join()
    }
}

package io.github.hddq.restoid.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.IInterface
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import io.github.hddq.restoid.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

internal fun defaultHasRoot(): Boolean =
    runCatching { Shell.getShell().isRoot }.getOrDefault(false)

internal fun defaultHasShizuku(): Boolean =
    runCatching {
        Shizuku.pingBinder() &&
            !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

/**
 * Shared dual-mode bridge client that prefers Root ([RootService]) when available
 * and falls back to a ref-counted Shizuku UserService when root binding fails before
 * the caller block starts or when root is unavailable.
 */
internal class DualModeBridgeClient<B : IInterface>(
    private val context: Context,
    private val rootServiceClass: Class<out RootService>,
    private val shizukuServiceClass: Class<*>,
    private val shizukuProcessSuffix: String,
    private val asInterface: (IBinder?) -> B?,
    private val shizukuSession: RefCountedShizukuSession<B>,
    private val hasRootProvider: () -> Boolean = ::defaultHasRoot,
    private val hasShizukuProvider: () -> Boolean = ::defaultHasShizuku,
    private val rootInvoker: (suspend (suspend (B) -> Any?) -> Any?)? = null,
    private val shizukuInvoker: (suspend (suspend (B) -> Any?) -> Any?)? = null,
    private val bindTimeoutMs: Long = DEFAULT_BIND_TIMEOUT_MS
) {
    fun isAvailable(): Boolean = hasRootProvider() || hasShizukuProvider()

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> withBridge(block: suspend (B) -> T): T {
        val runRoot: suspend (suspend (B) -> T) -> T = { b ->
            if (rootInvoker != null) {
                rootInvoker.invoke { bridge -> b(bridge) } as T
            } else {
                withRootBridge(b)
            }
        }
        val runShizuku: suspend (suspend (B) -> T) -> T = { b ->
            if (shizukuInvoker != null) {
                shizukuInvoker.invoke { bridge -> b(bridge) } as T
            } else {
                withShizukuBridge(b)
            }
        }

        return when {
            hasRootProvider() -> {
                var blockStarted = false
                try {
                    runRoot { bridge ->
                        blockStarted = true
                        block(bridge)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (!blockStarted && hasShizukuProvider()) {
                        runShizuku(block)
                    } else {
                        throw e
                    }
                }
            }
            hasShizukuProvider() -> runShizuku(block)
            else -> throw IllegalStateException("Root or Shizuku access is required")
        }
    }

    private suspend fun <T> withRootBridge(block: suspend (B) -> T): T {
        val serviceName = rootServiceClass.simpleName
        val connected = CompletableDeferred<B>()
        val connection = createBridgeServiceConnection(serviceName, connected, asInterface)
        val intent = Intent(context, rootServiceClass)
        var bindRequested = false
        return try {
            withContext(Dispatchers.Main) {
                bindRequested = true
                RootService.bind(intent, connection)
            }
            val bridge = withTimeoutOrNull(bindTimeoutMs) { connected.await() }
                ?: throw IllegalStateException("Timed out binding $serviceName")
            withContext(Dispatchers.IO) {
                block(bridge)
            }
        } finally {
            if (bindRequested) {
                withContext(Dispatchers.Main + NonCancellable) {
                    runCatching { RootService.unbind(connection) }
                }
            }
        }
    }

    private suspend fun <T> withShizukuBridge(block: suspend (B) -> T): T =
        shizukuSession.withSession(
            bind = { onDisconnect -> bindShizukuBridge(onDisconnect) },
            block = { bridge ->
                withContext(Dispatchers.IO) {
                    block(bridge)
                }
            }
        )

    private suspend fun bindShizukuBridge(onDisconnect: () -> Unit): ShizukuSessionHandle<B> {
        val serviceName = shizukuServiceClass.simpleName
        val connected = CompletableDeferred<B>()
        val connection = createBridgeServiceConnection(serviceName, connected, asInterface, onDisconnect)
        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, shizukuServiceClass.name)
        )
            .daemon(false)
            .processNameSuffix(shizukuProcessSuffix)
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)

        var bindRequested = false
        return try {
            withContext(Dispatchers.Main) {
                bindRequested = true
                Shizuku.bindUserService(args, connection)
            }
            val bridge = withTimeoutOrNull(bindTimeoutMs) { connected.await() }
                ?: throw IllegalStateException("Timed out binding $serviceName")
            ShizukuSessionHandle(
                bridge = bridge,
                isAlive = { bridge.asBinder()?.isBinderAlive == true },
                unbind = { unbindAndRemoveShizukuService(args, connection) }
            )
        } catch (t: Throwable) {
            if (bindRequested) {
                unbindAndRemoveShizukuService(args, connection)
            }
            throw t
        }
    }

    companion object {
        const val DEFAULT_BIND_TIMEOUT_MS = 15_000L
    }
}

internal fun <B> createBridgeServiceConnection(
    serviceName: String,
    connected: CompletableDeferred<B>,
    asInterface: (IBinder?) -> B?,
    onDisconnect: (() -> Unit)? = null
): ServiceConnection = object : ServiceConnection {
    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
        val bridge = asInterface(service)
        if (bridge != null) {
            connected.complete(bridge)
        } else {
            connected.completeExceptionally(
                IllegalStateException("Failed to bind $serviceName")
            )
        }
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        onDisconnect?.invoke()
        if (!connected.isCompleted) {
            connected.completeExceptionally(
                IllegalStateException("$serviceName disconnected before binding")
            )
        }
    }
}

internal suspend fun unbindAndRemoveShizukuService(
    args: Shizuku.UserServiceArgs,
    connection: ServiceConnection
) {
    withContext(Dispatchers.Main + NonCancellable) {
        runCatching { Shizuku.unbindUserService(args, connection, false) }
        runCatching { Shizuku.unbindUserService(args, connection, true) }
    }
}

internal class ShizukuSessionHandle<B>(
    val bridge: B,
    val isAlive: () -> Boolean,
    val unbind: suspend () -> Unit
)

/**
 * Process-wide ref-counted Shizuku UserService session.
 *
 * The mutex is held only during acquire (bind/reuse) and release (unbind when the last caller
 * finishes), never while [block] runs. This allows nested re-entrant and concurrent callers to
 * share the active UserService without deadlocking or prematurely tearing down another caller's
 * in-flight operation.
 */
internal class RefCountedShizukuSession<B> {
    private class ActiveSession<B>(
        val handle: ShizukuSessionHandle<B>,
        var refCount: Int = 0
    ) {
        @Volatile
        var disconnected: Boolean = false
    }

    private val mutex = Mutex()
    private var active: ActiveSession<B>? = null

    suspend fun <T> withSession(
        bind: suspend (onDisconnect: () -> Unit) -> ShizukuSessionHandle<B>,
        block: suspend (B) -> T
    ): T {
        val session = mutex.withLock {
            val current = active
            if (current != null && !current.disconnected && current.handle.isAlive()) {
                current.refCount++
                current
            } else {
                if (current != null) {
                    active = null
                }
                val disconnectedDuringBind = AtomicBoolean(false)
                val created = AtomicReference<ActiveSession<B>?>(null)
                val handle = bind {
                    disconnectedDuringBind.set(true)
                    created.get()?.disconnected = true
                }
                val newSession = ActiveSession(handle, refCount = 1)
                created.set(newSession)
                if (disconnectedDuringBind.get()) {
                    newSession.disconnected = true
                } else {
                    active = newSession
                }
                newSession
            }
        }

        return try {
            block(session.handle.bridge)
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    session.refCount--
                    if (session.refCount == 0) {
                        val isStillActive = active === session
                        if (isStillActive) {
                            active = null
                        }
                        if (isStillActive && !session.disconnected) {
                            runCatching { session.handle.unbind() }
                        }
                    }
                }
            }
        }
    }
}

internal inline fun safeCancel(cancel: () -> Unit) {
    try {
        cancel()
    } catch (_: Throwable) {
        // Best-effort cancellation.
    }
}

internal suspend fun <T> runBridgeCallWithCancellation(
    onCancel: () -> Unit,
    cancelledMessage: String,
    shouldStop: () -> Boolean,
    pollIntervalMs: Long = 150L,
    call: () -> T
): T = coroutineScope {
    val parentJob = coroutineContext.job
    val cancelWatcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
        try {
            while (isActive) {
                if (shouldStop()) {
                    safeCancel(onCancel)
                    break
                }
                delay(pollIntervalMs)
            }
            awaitCancellation()
        } finally {
            if (parentJob.isCancelled || shouldStop()) {
                safeCancel(onCancel)
            }
        }
    }
    try {
        if (shouldStop()) {
            safeCancel(onCancel)
            throw IllegalStateException(cancelledMessage)
        }
        call()
    } finally {
        cancelWatcher.cancel()
    }
}

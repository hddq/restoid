package io.github.hddq.restoid.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import io.github.hddq.restoid.BuildConfig
import io.github.hddq.restoid.privileged.IPrivilegedBridge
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
import kotlin.coroutines.coroutineContext
import kotlin.system.exitProcess

class PrivilegedRootService : RootService() {
    override fun onBind(intent: Intent): IBinder = PrivilegedBridgeImpl()
}

@Keep
class PrivilegedShizukuService : IPrivilegedBridge.Stub() {
    private val delegate = PrivilegedBridgeImpl()

    override fun destroy() {
        exitProcess(0)
    }

    override fun hasLineageSettings(): Boolean = delegate.hasLineageSettings()
    override fun exportSettings(requestJson: String): String = delegate.exportSettings(requestJson)
    override fun importSettings(payloadJson: String): String = delegate.importSettings(payloadJson)
    override fun exportWifiNetworks(): String = delegate.exportWifiNetworks()
    override fun importWifiNetworks(payloadJson: String): String = delegate.importWifiNetworks(payloadJson)
    override fun setSmsWriteAccess(userId: Int, packageName: String, allowed: Boolean): String = delegate.setSmsWriteAccess(userId, packageName, allowed)
    override fun cancelCurrentOperation() = delegate.cancelCurrentOperation()
    override fun allowRestrictedSettings(userId: Int, packageName: String): String = delegate.allowRestrictedSettings(userId, packageName)
    override fun installPackage(createCommands: Array<String>, apks: Array<ParcelFileDescriptor>): String = delegate.installPackage(createCommands, apks)
    override fun runCommand(command: String): String = delegate.runCommand(command)
}

interface PrivilegedBridgeClient {
    fun isAvailable(): Boolean
    suspend fun <T> withBridge(block: suspend (IPrivilegedBridge) -> T): T
}

/**
 * Shared privileged bridge client that prefers Root ([PrivilegedRootService]) when available
 * and falls back to Shizuku ([PrivilegedShizukuService]).
 */
class DefaultPrivilegedBridgeClient(
    private val context: Context
) : PrivilegedBridgeClient {

    private fun hasRoot(): Boolean =
        runCatching { Shell.getShell().isRoot }.getOrDefault(false)

    private fun hasShizuku(): Boolean =
        runCatching {
            Shizuku.pingBinder() &&
                !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    override fun isAvailable(): Boolean = hasRoot() || hasShizuku()

    override suspend fun <T> withBridge(block: suspend (IPrivilegedBridge) -> T): T {
        return when {
            hasRoot() -> {
                var blockStarted = false
                try {
                    withRootBridge { bridge ->
                        blockStarted = true
                        block(bridge)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (!blockStarted && hasShizuku()) {
                        withShizukuBridge(block)
                    } else {
                        throw e
                    }
                }
            }
            hasShizuku() -> withShizukuBridge(block)
            else -> throw IllegalStateException("Root or Shizuku access is required")
        }
    }

    private suspend fun <T> withRootBridge(block: suspend (IPrivilegedBridge) -> T): T {
        val connected = CompletableDeferred<IPrivilegedBridge>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val bridge = IPrivilegedBridge.Stub.asInterface(service)
                if (bridge != null) {
                    connected.complete(bridge)
                } else {
                    connected.completeExceptionally(
                        IllegalStateException("Failed to bind PrivilegedRootService")
                    )
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (!connected.isCompleted) {
                    connected.completeExceptionally(
                        IllegalStateException("PrivilegedRootService disconnected before binding")
                    )
                }
            }
        }

        val intent = Intent(context, PrivilegedRootService::class.java)
        var bindRequested = false
        return try {
            withContext(Dispatchers.Main) {
                bindRequested = true
                RootService.bind(intent, connection)
            }
            val bridge = withTimeoutOrNull(BIND_TIMEOUT_MS) { connected.await() }
                ?: throw IllegalStateException("Timed out binding PrivilegedRootService")
            withContext(Dispatchers.IO) {
                block(bridge)
            }
        } finally {
            if (bindRequested) {
                withContext(Dispatchers.Main + NonCancellable) {
                    try {
                        RootService.unbind(connection)
                    } catch (_: Throwable) {
                        // Ignore unbind errors on teardown.
                    }
                }
            }
        }
    }

    private suspend fun <T> withShizukuBridge(block: suspend (IPrivilegedBridge) -> T): T =
        shizukuSession.withSession(
            bind = { onDisconnect -> bindShizukuBridge(onDisconnect) },
            block = { bridge ->
                withContext(Dispatchers.IO) {
                    block(bridge)
                }
            }
        )

    private suspend fun bindShizukuBridge(
        onDisconnect: () -> Unit
    ): ShizukuSessionHandle<IPrivilegedBridge> {
        val connected = CompletableDeferred<IPrivilegedBridge>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val bridge = IPrivilegedBridge.Stub.asInterface(service)
                if (bridge != null) {
                    connected.complete(bridge)
                } else {
                    connected.completeExceptionally(
                        IllegalStateException("Failed to bind PrivilegedShizukuService")
                    )
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                onDisconnect()
                if (!connected.isCompleted) {
                    connected.completeExceptionally(
                        IllegalStateException("PrivilegedShizukuService disconnected before binding")
                    )
                }
            }
        }

        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, PrivilegedShizukuService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("privileged")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)

        var bindRequested = false
        return try {
            withContext(Dispatchers.Main) {
                bindRequested = true
                Shizuku.bindUserService(args, connection)
            }
            val bridge = withTimeoutOrNull(BIND_TIMEOUT_MS) { connected.await() }
                ?: throw IllegalStateException("Timed out binding PrivilegedShizukuService")
            ShizukuSessionHandle(
                bridge = bridge,
                isAlive = { bridge.asBinder()?.isBinderAlive == true },
                unbind = { remove ->
                    withContext(Dispatchers.Main + NonCancellable) {
                        try {
                            Shizuku.unbindUserService(args, connection, remove)
                        } catch (_: Throwable) {
                            // Ignore unbind errors on teardown.
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            if (bindRequested) {
                withContext(Dispatchers.Main + NonCancellable) {
                    runCatching { Shizuku.unbindUserService(args, connection, true) }
                }
            }
            throw t
        }
    }

    companion object {
        private const val BIND_TIMEOUT_MS = 15_000L
        private val shizukuSession = RefCountedShizukuSession<IPrivilegedBridge>()
    }
}

internal class ShizukuSessionHandle<B>(
    val bridge: B,
    val isAlive: () -> Boolean,
    val unbind: suspend (remove: Boolean) -> Unit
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
                var created: ActiveSession<B>? = null
                var disconnectedDuringBind = false
                val handle = bind {
                    disconnectedDuringBind = true
                    created?.disconnected = true
                }
                ActiveSession(handle, refCount = 1).also {
                    it.disconnected = disconnectedDuringBind
                    created = it
                    if (!disconnectedDuringBind) {
                        active = it
                    }
                }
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
                        val remove = isStillActive && !session.disconnected
                        try {
                            session.handle.unbind(remove)
                        } catch (_: Throwable) {
                            // Ignore unbind errors on teardown.
                        }
                    }
                }
            }
        }
    }
}

internal suspend fun <T> runPrivilegedBridgeCallWithCancellation(
    bridge: IPrivilegedBridge,
    shouldStop: () -> Boolean,
    call: () -> T
): T = coroutineScope {
    val parentJob = coroutineContext.job
    val cancelWatcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
        try {
            while (isActive) {
                if (shouldStop()) {
                    try {
                        bridge.cancelCurrentOperation()
                    } catch (_: Throwable) {
                        // Best-effort cancellation.
                    }
                    break
                }
                delay(150L)
            }
            awaitCancellation()
        } finally {
            if (parentJob.isCancelled || shouldStop()) {
                try {
                    bridge.cancelCurrentOperation()
                } catch (_: Throwable) {
                    // Best-effort cancellation.
                }
            }
        }
    }
    try {
        if (shouldStop()) {
            try {
                bridge.cancelCurrentOperation()
            } catch (_: Throwable) {
                // Best-effort cancellation.
            }
            throw IllegalStateException(PrivilegedBridgeImpl.ERR_CANCELLED)
        }
        call()
    } finally {
        cancelWatcher.cancel()
    }
}

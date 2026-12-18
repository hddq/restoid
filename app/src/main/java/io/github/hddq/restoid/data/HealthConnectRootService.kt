package io.github.hddq.restoid.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import androidx.annotation.Keep
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import io.github.hddq.restoid.BuildConfig
import io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlin.system.exitProcess

class HealthConnectRootService : RootService() {
    override fun onBind(intent: Intent): IBinder = HealthConnectBackupBridgeImpl()
}

@Keep
class HealthConnectShizukuService : IHealthConnectBackupBridge.Stub() {
    private val delegate = HealthConnectBackupBridgeImpl()

    override fun destroy() {
        exitProcess(0)
    }

    override fun isRootProcess(): Boolean = delegate.isRootProcess()
    override fun isSupported(userId: Int): Boolean = delegate.isSupported(userId)
    override fun exportToDirectory(outputDirPath: String, userId: Int): String =
        delegate.exportToDirectory(outputDirPath, userId)
    override fun exportToContentUri(contentUriString: String, userId: Int): String =
        delegate.exportToContentUri(contentUriString, userId)
    override fun importFromDirectory(inputDirPath: String, userId: Int): String =
        delegate.importFromDirectory(inputDirPath, userId)
    override fun importFromContentUri(contentUriString: String, userId: Int): String =
        delegate.importFromContentUri(contentUriString, userId)
    override fun cancelCurrentOperation() = delegate.cancelCurrentOperation()
}

/**
 * Abstraction for obtaining an [IHealthConnectBackupBridge] binder.
 */
interface HealthConnectBridgeClient {
    fun isAvailable(): Boolean
    suspend fun <T> withBridge(block: suspend (IHealthConnectBackupBridge) -> T): T
}

/**
 * Health Connect bridge client that prefers Root ([HealthConnectRootService]) when available
 * and falls back to Shizuku ([HealthConnectShizukuService]).
 */
class DefaultHealthConnectBridgeClient(
    private val context: Context,
    private val hasRootProvider: () -> Boolean = {
        runCatching { Shell.getShell().isRoot }.getOrDefault(false)
    },
    private val hasShizukuProvider: () -> Boolean = {
        runCatching {
            Shizuku.pingBinder() &&
                !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    },
    private val rootInvoker: (suspend (suspend (IHealthConnectBackupBridge) -> Any?) -> Any?)? = null,
    private val shizukuInvoker: (suspend (suspend (IHealthConnectBackupBridge) -> Any?) -> Any?)? = null
) : HealthConnectBridgeClient {

    override fun isAvailable(): Boolean = hasRootProvider() || hasShizukuProvider()

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T> withBridge(block: suspend (IHealthConnectBackupBridge) -> T): T {
        val runRoot: suspend (suspend (IHealthConnectBackupBridge) -> T) -> T = { b ->
            if (rootInvoker != null) {
                rootInvoker.invoke { bridge -> b(bridge) } as T
            } else {
                withRootBridge(b)
            }
        }
        val runShizuku: suspend (suspend (IHealthConnectBackupBridge) -> T) -> T = { b ->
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

    private suspend fun <T> withRootBridge(block: suspend (IHealthConnectBackupBridge) -> T): T {
        val connected = CompletableDeferred<IHealthConnectBackupBridge>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val bridge = IHealthConnectBackupBridge.Stub.asInterface(service)
                if (bridge != null) {
                    connected.complete(bridge)
                } else {
                    connected.completeExceptionally(
                        IllegalStateException("Failed to bind HealthConnectRootService")
                    )
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (!connected.isCompleted) {
                    connected.completeExceptionally(
                        IllegalStateException("HealthConnectRootService disconnected before binding")
                    )
                }
            }
        }

        val intent = Intent(context, HealthConnectRootService::class.java)
        var bindRequested = false
        return try {
            withContext(Dispatchers.Main) {
                bindRequested = true
                RootService.bind(intent, connection)
            }
            val bridge = withTimeoutOrNull(BIND_TIMEOUT_MS) { connected.await() }
                ?: throw IllegalStateException("Timed out binding HealthConnectRootService")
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

    private suspend fun <T> withShizukuBridge(block: suspend (IHealthConnectBackupBridge) -> T): T =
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
    ): ShizukuSessionHandle<IHealthConnectBackupBridge> {
        val connected = CompletableDeferred<IHealthConnectBackupBridge>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val bridge = IHealthConnectBackupBridge.Stub.asInterface(service)
                if (bridge != null) {
                    connected.complete(bridge)
                } else {
                    connected.completeExceptionally(
                        IllegalStateException("Failed to bind HealthConnectShizukuService")
                    )
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                onDisconnect()
                if (!connected.isCompleted) {
                    connected.completeExceptionally(
                        IllegalStateException("HealthConnectShizukuService disconnected before binding")
                    )
                }
            }
        }

        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, HealthConnectShizukuService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("healthconnect")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)

        var bindRequested = false
        return try {
            withContext(Dispatchers.Main) {
                bindRequested = true
                Shizuku.bindUserService(args, connection)
            }
            val bridge = withTimeoutOrNull(BIND_TIMEOUT_MS) { connected.await() }
                ?: throw IllegalStateException("Timed out binding HealthConnectShizukuService")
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
        private val shizukuSession = RefCountedShizukuSession<IHealthConnectBackupBridge>()
    }
}

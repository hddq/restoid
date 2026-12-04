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
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku

class PrivilegedRootService : RootService() {
    override fun onBind(intent: Intent): IBinder = PrivilegedBridgeImpl()
}

@Keep
class PrivilegedShizukuService : IPrivilegedBridge.Stub() {
    private val delegate = PrivilegedBridgeImpl()

    override fun hasLineageSettings(): Boolean = delegate.hasLineageSettings()
    override fun exportSettings(requestJson: String): String = delegate.exportSettings(requestJson)
    override fun importSettings(payloadJson: String): String = delegate.importSettings(payloadJson)
    override fun exportWifiNetworks(): String = delegate.exportWifiNetworks()
    override fun importWifiNetworks(payloadJson: String): String = delegate.importWifiNetworks(payloadJson)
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
            hasRoot() -> withRootBridge(block)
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
            val bridge = withTimeout(BIND_TIMEOUT_MS) { connected.await() }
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

    private suspend fun <T> withShizukuBridge(block: suspend (IPrivilegedBridge) -> T): T {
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
            val bridge = withTimeout(BIND_TIMEOUT_MS) { connected.await() }
            withContext(Dispatchers.IO) {
                block(bridge)
            }
        } finally {
            if (bindRequested) {
                withContext(Dispatchers.Main + NonCancellable) {
                    try {
                        Shizuku.unbindUserService(args, connection, true)
                    } catch (_: Throwable) {
                        // Ignore unbind errors on teardown.
                    }
                }
            }
        }
    }

    companion object {
        private const val BIND_TIMEOUT_MS = 15_000L
    }
}

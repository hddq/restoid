package io.github.hddq.restoid.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class HealthConnectRootService : RootService() {
    override fun onBind(intent: Intent): IBinder = HealthConnectBackupBridgeImpl()
}

/**
 * Abstraction for obtaining an [IHealthConnectBackupBridge] binder.
 * Currently backed by libsu [HealthConnectRootService]; Shizuku UserService support
 * can be added here later without changing any repository, runner, or UI code.
 */
interface HealthConnectBridgeClient {
    fun isAvailable(): Boolean
    suspend fun <T> withBridge(block: suspend (IHealthConnectBackupBridge) -> T): T
}

class RootHealthConnectBridgeClient(private val context: Context) : HealthConnectBridgeClient {

    override fun isAvailable(): Boolean =
        runCatching { Shell.getShell().isRoot }.getOrDefault(false)

    override suspend fun <T> withBridge(block: suspend (IHealthConnectBackupBridge) -> T): T {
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
            val bridge = withTimeout(BIND_TIMEOUT_MS) { connected.await() }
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

    companion object {
        private const val BIND_TIMEOUT_MS = 15_000L
    }
}

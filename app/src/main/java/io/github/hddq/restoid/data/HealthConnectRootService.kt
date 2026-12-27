package io.github.hddq.restoid.data

import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.annotation.Keep
import com.topjohnwu.superuser.ipc.RootService
import io.github.hddq.restoid.healthconnect.IHealthConnectBackupBridge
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
    context: Context,
    hasRootProvider: () -> Boolean = ::defaultHasRoot,
    hasShizukuProvider: () -> Boolean = ::defaultHasShizuku,
    rootInvoker: (suspend (suspend (IHealthConnectBackupBridge) -> Any?) -> Any?)? = null,
    shizukuInvoker: (suspend (suspend (IHealthConnectBackupBridge) -> Any?) -> Any?)? = null
) : HealthConnectBridgeClient {
    private val delegate = DualModeBridgeClient(
        context = context,
        rootServiceClass = HealthConnectRootService::class.java,
        shizukuServiceClass = HealthConnectShizukuService::class.java,
        shizukuProcessSuffix = "healthconnect",
        asInterface = IHealthConnectBackupBridge.Stub::asInterface,
        shizukuSession = shizukuSession,
        hasRootProvider = hasRootProvider,
        hasShizukuProvider = hasShizukuProvider,
        rootInvoker = rootInvoker,
        shizukuInvoker = shizukuInvoker
    )

    override fun isAvailable(): Boolean = delegate.isAvailable()

    override suspend fun <T> withBridge(block: suspend (IHealthConnectBackupBridge) -> T): T =
        delegate.withBridge(block)

    companion object {
        private val shizukuSession = RefCountedShizukuSession<IHealthConnectBackupBridge>()
    }
}

package io.github.hddq.restoid.data

import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import com.topjohnwu.superuser.ipc.RootService
import io.github.hddq.restoid.privileged.IPrivilegedBridge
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
    override fun exportNetworkPolicies(requestJson: String): String = delegate.exportNetworkPolicies(requestJson)
    override fun importNetworkPolicy(payloadJson: String): String = delegate.importNetworkPolicy(payloadJson)
    override fun installArchivedPackage(payloadJson: String): String = delegate.installArchivedPackage(payloadJson)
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
    context: Context
) : PrivilegedBridgeClient {
    private val delegate = DualModeBridgeClient(
        context = context,
        rootServiceClass = PrivilegedRootService::class.java,
        shizukuServiceClass = PrivilegedShizukuService::class.java,
        shizukuProcessSuffix = "privileged",
        asInterface = IPrivilegedBridge.Stub::asInterface,
        shizukuSession = shizukuSession
    )

    override fun isAvailable(): Boolean = delegate.isAvailable()

    override suspend fun <T> withBridge(block: suspend (IPrivilegedBridge) -> T): T =
        delegate.withBridge(block)

    companion object {
        private val shizukuSession = RefCountedShizukuSession<IPrivilegedBridge>()
    }
}

internal suspend fun <T> runPrivilegedBridgeCallWithCancellation(
    bridge: IPrivilegedBridge,
    shouldStop: () -> Boolean,
    call: () -> T
): T = runBridgeCallWithCancellation(
    onCancel = bridge::cancelCurrentOperation,
    cancelledMessage = PrivilegedBridgeImpl.ERR_CANCELLED,
    shouldStop = shouldStop,
    call = call
)

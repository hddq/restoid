package io.github.hddq.restoid.data

import android.content.Context
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.hddq.restoid.util.DeviceUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android 13+ blocks restricted permissions such as READ_SMS for apps installed from a local or
 * downloaded file until the user enables "Allow restricted settings" in App info. Apps can't read
 * that state (the app-op needs GET_APP_OPS_STATS), so only the install source is checked.
 */
class RestrictedSettingsManager(
    private val context: Context,
    private val bridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context)
) {

    fun isRestrictedInstall(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val source = runCatching {
            context.packageManager.getInstallSourceInfo(context.packageName).packageSource
        }.getOrNull()
        return source == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE || source == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE
    }

    /** Allows restricted settings through Root/Shizuku. Returns false when unavailable or failed. */
    suspend fun allowWithPrivilegedAccess(): Boolean = withContext(Dispatchers.IO) {
        bridgeClient.isAvailable() && runCatching {
            bridgeClient.withBridge {
                SmsRoleManager.parseBridgeOk(it.allowRestrictedSettings(DeviceUtils.currentUserId(), context.packageName))
            }
        }.getOrDefault(false)
    }
}

package io.github.hddq.restoid.data

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Process
import io.github.hddq.restoid.util.DeviceUtils

/**
 * Android 13+ blocks restricted permissions such as READ_SMS for sideloaded apps until the user
 * enables "Allow restricted settings" in App info, which flips the ACCESS_RESTRICTED_SETTINGS app-op.
 */
class RestrictedSettingsManager(
    private val context: Context,
    private val bridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context)
) {

    fun isBlocked(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val mode = runCatching {
            context.getSystemService(AppOpsManager::class.java)
                .unsafeCheckOpNoThrow(OP_ACCESS_RESTRICTED_SETTINGS, Process.myUid(), context.packageName)
        }.getOrNull() ?: return false
        if (mode == AppOpsManager.MODE_ALLOWED) return false
        val source = runCatching {
            context.packageManager.getInstallSourceInfo(context.packageName).packageSource
        }.getOrDefault(PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED)
        return source != PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED && source != PackageInstaller.PACKAGE_SOURCE_STORE
    }

    /** Allows restricted settings through Root/Shizuku. Returns false when unavailable or failed. */
    suspend fun allowWithPrivilegedAccess(): Boolean {
        if (!bridgeClient.isAvailable()) return false
        return runCatching {
            bridgeClient.withBridge {
                SmsRoleManager.parseBridgeOk(it.allowRestrictedSettings(DeviceUtils.currentUserId(), context.packageName))
            }
        }.getOrDefault(false) && !isBlocked()
    }

    private companion object {
        const val OP_ACCESS_RESTRICTED_SETTINGS = "android:access_restricted_settings"
    }
}

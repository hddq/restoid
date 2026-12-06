package io.github.hddq.restoid.data

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.provider.Telephony
import android.util.Log
import io.github.hddq.restoid.util.DeviceUtils
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class SmsRoleManager(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository = PreferencesRepository(context),
    private val bridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context),
    private val userIdProvider: () -> Int = DeviceUtils::currentUserId
) {

    fun isDefaultSmsApp(): Boolean {
        val roleManager = context.getSystemService(RoleManager::class.java)
        if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
            return roleManager.isRoleHeld(RoleManager.ROLE_SMS)
        }
        return Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
    }

    fun isRoleAvailable(): Boolean {
        val roleManager = context.getSystemService(RoleManager::class.java)
        return roleManager?.isRoleAvailable(RoleManager.ROLE_SMS) == true
    }

    fun canAutoSwapRole(): Boolean = bridgeClient.isAvailable()

    fun getCurrentDefaultSmsPackage(): String? =
        Telephony.Sms.getDefaultSmsPackage(context)?.takeIf { it.isNotBlank() }

    fun savePreviousDefaultSmsPackageIfNeeded(): String? {
        val current = getCurrentDefaultSmsPackage()
        if (!current.isNullOrBlank() && current != context.packageName) {
            preferencesRepository.savePreviousDefaultSmsPackage(current)
            return current
        }
        return preferencesRepository.loadPreviousDefaultSmsPackage()
    }

    fun getSavedPreviousDefaultSmsPackage(): String? =
        preferencesRepository.loadPreviousDefaultSmsPackage()
            ?.takeIf { it.isNotBlank() && it != context.packageName }

    fun getSavedPreviousDefaultSmsAppLabel(): String? {
        val pkg = getSavedPreviousDefaultSmsPackage() ?: return null
        return runCatching {
            val appInfo = context.packageManager.getApplicationInfo(pkg, 0)
            context.packageManager.getApplicationLabel(appInfo).toString().takeIf { it.isNotBlank() }
        }.getOrNull() ?: pkg
    }

    fun clearSavedPreviousDefaultSmsPackage() {
        preferencesRepository.savePreviousDefaultSmsPackage(null)
    }

    fun createRequestRoleIntent(): Intent? {
        val roleManager = context.getSystemService(RoleManager::class.java) ?: return null
        if (!roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) return null
        return roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
    }

    fun openDefaultAppsSettings(activityContext: Context = context): Boolean {
        val intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).apply {
            if (activityContext !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching {
            activityContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Runs [block] with write access to the SMS/MMS Telephony provider.
     * - If Restoid is already the default SMS app (non-privileged user switched beforehand),
     *   runs [block] directly and leaves role switching back to the user.
     * - Otherwise, uses Root/Shizuku (`cmd appops set WRITE_SMS allow`) to grant temporary
     *   write access without swapping `ROLE_SMS` (which would cause Android to kill Restoid
     *   when revoking role-granted runtime permissions on swap-back) and resets it in `finally`.
     */
    suspend fun <T> withTemporaryDefaultSmsRole(block: suspend () -> T): T {
        if (isDefaultSmsApp()) {
            return block()
        }
        if (!canAutoSwapRole()) {
            throw IllegalStateException("Restoid must be set as the default SMS app to restore messages.")
        }
        val userId = userIdProvider()
        val acquired = withContext(NonCancellable) {
            bridgeClient.withBridge { bridge ->
                parseBridgeOk(bridge.setSmsWriteAccess(userId, context.packageName, true))
            }
        }
        if (!acquired) {
            throw IllegalStateException("Failed to grant temporary SMS write access.")
        }
        return try {
            block()
        } finally {
            withContext(NonCancellable) {
                runCatching {
                    bridgeClient.withBridge { bridge ->
                        parseBridgeOk(bridge.setSmsWriteAccess(userId, context.packageName, false))
                    }
                }.onFailure { e ->
                    Log.w(TAG, "Failed to reset temporary WRITE_SMS app-op", e)
                }
            }
        }
    }

    /**
     * Runs [block] with Root/Shizuku-granted access to Android 17+ "restricted" SMS rows, which
     * are hidden from apps that are not the default SMS app. Falls back to plain access otherwise.
     */
    suspend fun <T> withRestrictedSmsReadAccess(block: suspend () -> T): T {
        if (isDefaultSmsApp() || !canAutoSwapRole()) return block()
        val userId = userIdProvider()
        setRestrictedSmsReadAccess(userId, true)
        return try {
            block()
        } finally {
            setRestrictedSmsReadAccess(userId, false)
        }
    }

    private suspend fun setRestrictedSmsReadAccess(userId: Int, allowed: Boolean) {
        withContext(NonCancellable) {
            runCatching {
                bridgeClient.withBridge { bridge ->
                    bridge.setRestrictedSmsReadAccess(userId, context.packageName, allowed)
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed to set READ_RESTRICTED_MESSAGES app-op (allowed=$allowed)", e)
            }
        }
    }

    companion object {
        private const val TAG = "SmsRoleManager"

        internal fun parseBridgeOk(rawJson: String): Boolean = runCatching {
            Json.parseToJsonElement(rawJson).jsonObject["ok"]?.jsonPrimitive?.booleanOrNull == true
        }.getOrDefault(false)
    }
}

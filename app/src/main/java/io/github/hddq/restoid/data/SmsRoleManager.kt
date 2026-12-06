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
import kotlinx.serialization.json.contentOrNull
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
     * Attempts to restore the saved previous default SMS app via Root/Shizuku.
     * Returns true if Restoid is no longer the default SMS app afterwards.
     */
    suspend fun restorePreviousDefaultSmsAppPrivileged(): Boolean {
        if (!isDefaultSmsApp()) {
            clearSavedPreviousDefaultSmsPackage()
            return true
        }
        val previousPkg = getSavedPreviousDefaultSmsPackage() ?: return false
        if (!canAutoSwapRole()) return false
        val userId = userIdProvider()
        val restored = runCatching {
            bridgeClient.withBridge { bridge ->
                parseBridgeOk(bridge.setDefaultSmsApp(userId, previousPkg))
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to restore previous default SMS app '$previousPkg' via privileged bridge", e)
        }.getOrDefault(false)
        if (restored && !isDefaultSmsApp()) {
            clearSavedPreviousDefaultSmsPackage()
            return true
        }
        return !isDefaultSmsApp()
    }

    /**
     * Runs [block] while Restoid holds [RoleManager.ROLE_SMS].
     * - If Restoid is already the default SMS app (non-privileged user switched beforehand),
     *   runs [block] directly and leaves role switching back to the user.
     * - Otherwise, uses Root/Shizuku (`cmd role`) to temporarily hold `ROLE_SMS` for the
     *   shortest possible window and automatically restores the previous holder in `finally`.
     */
    suspend fun <T> withTemporaryDefaultSmsRole(block: suspend () -> T): T {
        if (isDefaultSmsApp()) {
            return block()
        }
        if (!canAutoSwapRole()) {
            throw IllegalStateException("Restoid must be set as the default SMS app to restore messages.")
        }
        val userId = userIdProvider()
        val bridgeLookup = runCatching {
            bridgeClient.withBridge { bridge ->
                parseBridgeRoleLookup(bridge.getDefaultSmsApp(userId))
            }
        }.getOrNull()
        val previousPkg = bridgeLookup?.packageName?.takeIf { it != context.packageName }
            ?: getCurrentDefaultSmsPackage()?.takeIf { it != context.packageName }
        val hadNoPreviousHolder = bridgeLookup != null && bridgeLookup.packageName == null && previousPkg == null

        if (!previousPkg.isNullOrBlank()) {
            preferencesRepository.savePreviousDefaultSmsPackage(previousPkg)
        }

        return try {
            val acquired = withContext(NonCancellable) {
                bridgeClient.withBridge { bridge ->
                    parseBridgeOk(bridge.setDefaultSmsApp(userId, context.packageName))
                }
            }
            if (!acquired && !isDefaultSmsApp()) {
                throw IllegalStateException("Failed to temporarily set Restoid as default SMS app.")
            }
            block()
        } finally {
            withContext(NonCancellable) {
                if (!isDefaultSmsApp()) {
                    // User or system already switched to another default SMS app; preserve their selection.
                    clearSavedPreviousDefaultSmsPackage()
                } else {
                    val targetPkg = previousPkg ?: getSavedPreviousDefaultSmsPackage()
                    val swappedBack = when {
                        !targetPkg.isNullOrBlank() -> runCatching {
                            bridgeClient.withBridge { bridge ->
                                parseBridgeOk(bridge.setDefaultSmsApp(userId, targetPkg))
                            }
                        }.onFailure { e ->
                            Log.w(TAG, "Failed to swap default SMS app back to '$targetPkg'", e)
                        }.getOrDefault(false)
                        hadNoPreviousHolder -> runCatching {
                            bridgeClient.withBridge { bridge ->
                                parseBridgeOk(bridge.removeDefaultSmsApp(userId, context.packageName))
                            }
                        }.onFailure { e ->
                            Log.w(TAG, "Failed to remove temporary default SMS role", e)
                        }.getOrDefault(false)
                        else -> false
                    }
                    if (swappedBack && !isDefaultSmsApp()) {
                        clearSavedPreviousDefaultSmsPackage()
                    }
                }
            }
        }
    }

    internal data class BridgeRoleLookup(val packageName: String?)

    companion object {
        private const val TAG = "SmsRoleManager"

        internal fun parseBridgeOk(rawJson: String): Boolean = runCatching {
            Json.parseToJsonElement(rawJson).jsonObject["ok"]?.jsonPrimitive?.booleanOrNull == true
        }.getOrDefault(false)

        internal fun parseBridgeRoleLookup(rawJson: String): BridgeRoleLookup? = runCatching {
            val obj = Json.parseToJsonElement(rawJson).jsonObject
            if (obj["ok"]?.jsonPrimitive?.booleanOrNull != true) return@runCatching null
            val pkg = obj["packageName"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            BridgeRoleLookup(pkg)
        }.getOrNull()

        internal fun parseBridgePackage(rawJson: String): String? =
            parseBridgeRoleLookup(rawJson)?.packageName
    }
}

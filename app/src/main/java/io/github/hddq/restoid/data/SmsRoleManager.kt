package io.github.hddq.restoid.data

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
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
    private val bridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context),
    private val userIdProvider: () -> Int = DeviceUtils::currentUserId
) {

    fun isDefaultSmsApp(): Boolean =
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true

    fun canUsePrivilegedAccess(): Boolean = bridgeClient.isAvailable()

    fun createRequestRoleIntent(): Intent? {
        val roleManager = context.getSystemService(RoleManager::class.java) ?: return null
        if (!roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) return null
        return roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
    }

    /**
     * Runs [block] with write access to the SMS provider.
     * - Default SMS app (rootless flow, user switched beforehand): runs [block] directly.
     * - Otherwise grants the `WRITE_SMS` app-op through Root/Shizuku and resets it afterwards.
     */
    suspend fun <T> withSmsWriteAccess(block: suspend () -> T): T {
        if (isDefaultSmsApp()) return block()
        check(canUsePrivilegedAccess()) { "Restoid must be set as the default SMS app to restore messages." }
        val userId = userIdProvider()
        return try {
            val acquired = withContext(NonCancellable) {
                bridgeClient.withBridge { parseBridgeOk(it.setSmsWriteAccess(userId, context.packageName, true)) }
            }
            check(acquired) { "Failed to grant temporary SMS write access." }
            block()
        } finally {
            withContext(NonCancellable) {
                runCatching {
                    bridgeClient.withBridge { it.setSmsWriteAccess(userId, context.packageName, false) }
                }.onFailure { Log.w(TAG, "Failed to reset temporary WRITE_SMS app-op", it) }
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

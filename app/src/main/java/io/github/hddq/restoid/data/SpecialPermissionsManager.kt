package io.github.hddq.restoid.data

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.model.AppOpPermission
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.model.SpecialAccessMetadata
import io.github.hddq.restoid.util.shellQuote
import org.json.JSONObject

/**
 * Pure parsing and merging helpers for Android special app access and accessibility outputs.
 */
object SpecialPermissionsParser {
    val SPECIAL_ACCESS_APP_OPS = setOf(
        "MANAGE_EXTERNAL_STORAGE",
        "SYSTEM_ALERT_WINDOW",
        "WRITE_SETTINGS",
        "REQUEST_INSTALL_PACKAGES",
        "SCHEDULE_EXACT_ALARM",
        "GET_USAGE_STATS",
        "LOADER_USAGE_STATS",
        "MANAGE_MEDIA",
        "PICTURE_IN_PICTURE",
        "USE_FULL_SCREEN_INTENT",
        "TURN_SCREEN_ON",
        "ACCESS_RESTRICTED_SETTINGS",
        "RECEIVE_SENSITIVE_NOTIFICATIONS",
        "MANAGE_ONGOING_CALLS",
        "CHANGE_WIFI_STATE"
    )

    fun parseAppOpsOutput(lines: List<String>): List<AppOpPermission> {
        val parsed = linkedMapOf<String, AppOpPermission>()
        var inUidSection = false

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() ||
                trimmed.startsWith("No operations", ignoreCase = true) ||
                trimmed.startsWith("Default mode:", ignoreCase = true)
            ) {
                continue
            }

            val isUid: Boolean
            val content: String
            when {
                trimmed.equals("Uid mode:", ignoreCase = true) -> {
                    inUidSection = true
                    continue
                }
                trimmed.startsWith("Uid mode:", ignoreCase = true) -> {
                    isUid = true
                    content = trimmed.removePrefix("Uid mode:").trim()
                }
                else -> {
                    val indented = rawLine.firstOrNull()?.isWhitespace() == true
                    if (!indented) {
                        inUidSection = false
                    }
                    isUid = inUidSection && indented
                    content = trimmed
                }
            }

            val colonIndex = content.indexOf(':')
            if (colonIndex <= 0) continue

            val opName = content.substring(0, colonIndex).trim()
            if (opName !in SPECIAL_ACCESS_APP_OPS) continue

            val mode = content.substring(colonIndex + 1)
                .substringBefore(';')
                .trim()
                .lowercase()
            if (mode != "allow") continue

            val existing = parsed[opName]
            parsed[opName] = AppOpPermission(
                op = opName,
                isUidMode = isUid || existing?.isUidMode == true
            )
        }

        return parsed.values.sortedBy { it.op }
    }

    fun parseColonSeparatedSetting(rawOutput: String): List<String> {
        val trimmed = rawOutput.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return emptyList()
        return trimmed.split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    fun groupComponentsByPackage(components: List<String>): Map<String, List<String>> {
        val grouped = linkedMapOf<String, MutableList<String>>()
        for (component in components) {
            val slashIndex = component.indexOf('/')
            if (slashIndex <= 0 || slashIndex == component.lastIndex) continue
            val pkg = component.substring(0, slashIndex).trim()
            if (pkg.isEmpty()) continue
            val list = grouped.getOrPut(pkg) { mutableListOf() }
            if (component !in list) {
                list.add(component)
            }
        }
        return grouped
    }

    fun parseDeviceIdleWhitelist(lines: List<String>): Set<String> {
        val userPackages = linkedSetOf<String>()
        var inUserSection = false

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            if (trimmed.startsWith("user,", ignoreCase = true)) {
                val parts = trimmed.split(',')
                val pkg = parts.getOrNull(1)?.trim()
                if (!pkg.isNullOrEmpty()) userPackages.add(pkg)
                continue
            }

            if (trimmed.startsWith("Whitelist ", ignoreCase = true) && trimmed.endsWith(":")) {
                inUserSection = trimmed.equals("Whitelist user apps:", ignoreCase = true)
                continue
            }

            if (inUserSection && !trimmed.contains(',')) {
                userPackages.add(trimmed)
            }
        }

        return userPackages
    }

    fun normalizeComponentKey(component: String): String {
        val slashIndex = component.indexOf('/')
        if (slashIndex <= 0 || slashIndex == component.lastIndex) return component.trim()
        val pkg = component.substring(0, slashIndex).trim()
        val cls = component.substring(slashIndex + 1).trim()
        val fullClass = if (cls.startsWith(".")) "$pkg$cls" else cls
        return "$pkg/$fullClass"
    }

    fun componentBelongsToPackage(component: String, packageName: String): Boolean {
        val trimmed = component.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
        val slashIndex = trimmed.indexOf('/')
        if (slashIndex <= 0 || slashIndex == trimmed.lastIndex) return false
        val componentPackage = trimmed.substring(0, slashIndex)
        val componentClass = trimmed.substring(slashIndex + 1)
        if (componentClass.contains('/')) return false
        return componentPackage == packageName
    }

    fun partitionComponentsByPackage(
        components: List<String>,
        packageName: String
    ): Pair<List<String>, List<String>> {
        val matching = mutableListOf<String>()
        val mismatched = mutableListOf<String>()
        for (component in components) {
            if (componentBelongsToPackage(component, packageName)) {
                matching.add(component.trim())
            } else {
                mismatched.add(component)
            }
        }
        return matching to mismatched
    }

    fun mergeColonSeparatedComponents(existingRaw: String, componentsToAdd: List<String>): String {
        val merged = mutableListOf<String>()
        val seenKeys = hashSetOf<String>()

        for (entry in parseColonSeparatedSetting(existingRaw) + componentsToAdd) {
            val trimmed = entry.trim()
            if (trimmed.isEmpty()) continue
            val key = normalizeComponentKey(trimmed)
            if (seenKeys.add(key)) {
                merged.add(trimmed)
            }
        }

        return merged.joinToString(":")
    }
}

/**
 * Snapshot of system-wide per-user access lists collected once per backup run
 * to avoid repeating expensive global dumpsys/settings queries for every package.
 */
data class DeviceAccessSnapshot(
    val activeDeviceAdminsByPackage: Map<String, List<String>> = emptyMap(),
    val notificationListenersByPackage: Map<String, List<String>> = emptyMap(),
    val notificationPolicyPackages: Set<String> = emptySet(),
    val batteryUnrestrictedPackages: Set<String> = emptySet(),
    val accessibilityServicesByPackage: Map<String, List<String>> = emptyMap()
)

data class CommandResult(val code: Int, val out: List<String>, val err: List<String>) {
    val isSuccess get() = code == 0
}

/** Runs a shell command as root, or as shell through Shizuku ([bridgeCommandRunner]). */
fun interface CommandRunner {
    fun run(command: String): CommandResult
}

val rootCommandRunner = CommandRunner { command ->
    Shell.cmd(command).exec().let { CommandResult(it.code, it.out, it.err) }
}

fun bridgeCommandRunner(bridge: IPrivilegedBridge) = CommandRunner { command ->
    val json = JSONObject(bridge.runCommand(command))
    CommandResult(json.getInt("code"), json.getString("out").lines().filter { it.isNotEmpty() }, json.getString("err").lines().filter { it.isNotEmpty() })
}

class SpecialPermissionsManager(
    private val context: Context,
    private val commandRunner: CommandRunner = rootCommandRunner
) {

    fun captureDeviceAccessSnapshot(
        userId: Int,
        includeSpecialAccess: Boolean,
        includeAccessibility: Boolean
    ): DeviceAccessSnapshot {
        val adminsByPkg = if (includeSpecialAccess) queryActiveDeviceAdminsByPackage() else emptyMap()
        val listenersByPkg = if (includeSpecialAccess) {
            SpecialPermissionsParser.groupComponentsByPackage(
                queryColonSetting(userId, SETTING_NOTIFICATION_LISTENERS)
            )
        } else {
            emptyMap()
        }
        val dndPackages = if (includeSpecialAccess) {
            queryColonSetting(userId, SETTING_NOTIFICATION_POLICY_ACCESS).toSet()
        } else {
            emptySet()
        }
        val batteryPackages = if (includeSpecialAccess) {
            queryUserDeviceIdleWhitelist()
        } else {
            emptySet()
        }
        val accessibilityByPkg = if (includeAccessibility) {
            SpecialPermissionsParser.groupComponentsByPackage(
                queryColonSetting(userId, SETTING_ACCESSIBILITY_SERVICES)
            )
        } else {
            emptyMap()
        }

        return DeviceAccessSnapshot(
            activeDeviceAdminsByPackage = adminsByPkg,
            notificationListenersByPackage = listenersByPkg,
            notificationPolicyPackages = dndPackages,
            batteryUnrestrictedPackages = batteryPackages,
            accessibilityServicesByPackage = accessibilityByPkg
        )
    }

    fun collectSpecialAccess(
        packageName: String,
        userId: Int,
        snapshot: DeviceAccessSnapshot
    ): SpecialAccessMetadata? {
        val result = commandRunner.run("cmd appops get --user $userId ${shellQuote(packageName)}")
        if (!result.isSuccess) {
            throw IllegalStateException(
                formatShellFailure("Failed to query AppOps for $packageName (user $userId)", result)
            )
        }
        val appOps = SpecialPermissionsParser.parseAppOpsOutput(result.out)

        val metadata = SpecialAccessMetadata(
            allowedAppOps = appOps,
            activeDeviceAdmins = snapshot.activeDeviceAdminsByPackage[packageName].orEmpty(),
            enabledNotificationListeners = snapshot.notificationListenersByPackage[packageName].orEmpty(),
            notificationPolicyAccess = packageName in snapshot.notificationPolicyPackages,
            ignoringBatteryOptimizations = packageName in snapshot.batteryUnrestrictedPackages
        )

        return if (metadata.isEmpty()) null else metadata
    }

    fun restoreSpecialAccess(
        packageName: String,
        userId: Int,
        specialAccess: SpecialAccessMetadata
    ): List<String> {
        if (specialAccess.isEmpty()) return emptyList()
        val failures = mutableListOf<String>()
        val quotedPkg = shellQuote(packageName)

        // Ensure ACCESS_RESTRICTED_SETTINGS is restored before notification listeners / device admin
        // on Android 13+, in case the app was restored without Play Store installer metadata.
        val orderedOps = specialAccess.allowedAppOps.sortedByDescending {
            it.op == "ACCESS_RESTRICTED_SETTINGS"
        }
        for (appOp in orderedOps) {
            val quotedOp = shellQuote(appOp.op)
            val result = if (appOp.isUidMode) {
                val uidResult = commandRunner.run("cmd appops set --user $userId --uid $quotedPkg $quotedOp allow")
                if (uidResult.isSuccess) {
                    uidResult
                } else {
                    commandRunner.run("cmd appops set --user $userId $quotedPkg $quotedOp allow")
                }
            } else {
                commandRunner.run("cmd appops set --user $userId $quotedPkg $quotedOp allow")
            }
            if (!result.isSuccess) {
                val output = (result.err + result.out).joinToString(" ").trim()
                failures.add(if (output.isBlank()) appOp.op else "${appOp.op} ($output)")
            }
        }

        val (validListeners, mismatchedListeners) = SpecialPermissionsParser.partitionComponentsByPackage(
            specialAccess.enabledNotificationListeners,
            packageName
        )
        for (mismatched in mismatchedListeners) {
            failures.add("$mismatched (package mismatch)")
        }
        for (listener in validListeners) {
            val result = commandRunner.run("cmd notification allow_listener ${shellQuote(listener)} $userId")
            if (!result.isSuccess) {
                val output = (result.err + result.out).joinToString(" ").trim()
                failures.add(if (output.isBlank()) listener else "$listener ($output)")
            }
        }

        if (specialAccess.notificationPolicyAccess) {
            val result = commandRunner.run("cmd notification allow_dnd $quotedPkg $userId")
            if (!result.isSuccess) {
                val output = (result.err + result.out).joinToString(" ").trim()
                failures.add(if (output.isBlank()) "DND access" else "DND access ($output)")
            }
        }

        if (specialAccess.ignoringBatteryOptimizations) {
            val result = commandRunner.run("dumpsys deviceidle whitelist +$quotedPkg")
            if (!result.isSuccess) {
                val output = (result.err + result.out).joinToString(" ").trim()
                failures.add(if (output.isBlank()) "Battery unrestricted" else "Battery unrestricted ($output)")
            }
        }

        val (validAdmins, mismatchedAdmins) = SpecialPermissionsParser.partitionComponentsByPackage(
            specialAccess.activeDeviceAdmins,
            packageName
        )
        for (mismatched in mismatchedAdmins) {
            failures.add("$mismatched (package mismatch)")
        }
        for (adminComponent in validAdmins) {
            val result = commandRunner.run("dpm set-active-admin --user $userId ${shellQuote(adminComponent)}")
            if (!result.isSuccess) {
                val output = (result.err + result.out).joinToString(" ").trim()
                failures.add(if (output.isBlank()) adminComponent else "$adminComponent ($output)")
            }
        }

        return failures
    }

    fun restoreAccessibilityServices(
        packageName: String,
        userId: Int,
        services: List<String>
    ): List<String> {
        if (services.isEmpty()) return emptyList()
        val failures = mutableListOf<String>()

        val (validServices, mismatchedServices) = SpecialPermissionsParser.partitionComponentsByPackage(
            services,
            packageName
        )
        for (mismatched in mismatchedServices) {
            failures.add("$mismatched (package mismatch)")
        }
        if (validServices.isEmpty()) {
            return failures
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Unblock sideloaded accessibility services on Android 13+ when supported by the ROM.
            commandRunner.run("cmd appops set --user $userId ${shellQuote(packageName)} ACCESS_RESTRICTED_SETTINGS allow")
        }

        val currentResult = commandRunner.run("settings get --user $userId secure $SETTING_ACCESSIBILITY_SERVICES")
        if (!currentResult.isSuccess) {
            val output = (currentResult.err + currentResult.out).joinToString(" ").trim()
            failures.add(if (output.isBlank()) SETTING_ACCESSIBILITY_SERVICES else "$SETTING_ACCESSIBILITY_SERVICES ($output)")
            return failures
        }

        val currentRaw = currentResult.out.joinToString("\n").trim()
        val merged = SpecialPermissionsParser.mergeColonSeparatedComponents(currentRaw, validServices)
        if (merged.isEmpty()) return failures

        val putServicesResult = commandRunner.run(
            "settings put --user $userId secure $SETTING_ACCESSIBILITY_SERVICES ${shellQuote(merged)}"
        )
        if (!putServicesResult.isSuccess) {
            val output = (putServicesResult.err + putServicesResult.out).joinToString(" ").trim()
            failures.add(if (output.isBlank()) "enabled_accessibility_services" else "enabled_accessibility_services ($output)")
            return failures
        }

        val enableResult = commandRunner.run("settings put --user $userId secure accessibility_enabled 1")
        if (!enableResult.isSuccess) {
            val output = (enableResult.err + enableResult.out).joinToString(" ").trim()
            failures.add(if (output.isBlank()) "accessibility_enabled" else "accessibility_enabled ($output)")
        }

        return failures
    }

    private fun queryActiveDeviceAdminsByPackage(): Map<String, List<String>> {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
            ?: throw IllegalStateException("DevicePolicyManager unavailable while backing up special access")
        val admins = runCatching { dpm.activeAdmins }.getOrElse { error ->
            throw IllegalStateException("Failed to query active device admins: ${error.message ?: error}", error)
        }.orEmpty()
        if (admins.isEmpty()) return emptyMap()

        val grouped = linkedMapOf<String, MutableList<String>>()
        for (component in admins) {
            val pkg = component.packageName
            // Device Owner and Profile Owner apps cannot be re-provisioned via `dpm set-active-admin`
            // on an already set-up device; only track regular device admins.
            val isOwner = runCatching {
                dpm.isDeviceOwnerApp(pkg) || dpm.isProfileOwnerApp(pkg)
            }.getOrDefault(false)
            if (isOwner) continue

            val flattened = component.flattenToShortString()
            val list = grouped.getOrPut(pkg) { mutableListOf() }
            if (flattened !in list) {
                list.add(flattened)
            }
        }
        return grouped
    }

    private fun queryColonSetting(userId: Int, key: String): List<String> {
        val result = commandRunner.run("settings get --user $userId secure $key")
        if (!result.isSuccess) {
            throw IllegalStateException(
                formatShellFailure("Failed to query secure setting '$key' for user $userId", result)
            )
        }
        return SpecialPermissionsParser.parseColonSeparatedSetting(result.out.joinToString("\n"))
    }

    private fun queryUserDeviceIdleWhitelist(): Set<String> {
        val result = commandRunner.run("dumpsys deviceidle whitelist")
        if (!result.isSuccess) {
            throw IllegalStateException(
                formatShellFailure("Failed to query battery optimization whitelist", result)
            )
        }
        return SpecialPermissionsParser.parseDeviceIdleWhitelist(result.out)
    }

    private fun formatShellFailure(prefix: String, result: CommandResult): String {
        val output = (result.err + result.out).joinToString(" ").trim()
        return if (output.isBlank()) {
            "$prefix (exit code ${result.code})"
        } else {
            "$prefix (exit code ${result.code}): $output"
        }
    }

    private companion object {
        const val SETTING_NOTIFICATION_LISTENERS = "enabled_notification_listeners"
        const val SETTING_NOTIFICATION_POLICY_ACCESS = "enabled_notification_policy_access_packages"
        const val SETTING_ACCESSIBILITY_SERVICES = "enabled_accessibility_services"
    }
}

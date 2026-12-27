package io.github.hddq.restoid.data

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.topjohnwu.superuser.Shell
import io.github.hddq.restoid.model.AppOpPermission
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.model.SpecialAccessMetadata
import io.github.hddq.restoid.util.DeviceUtils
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

    private const val PER_USER_RANGE = 100_000
    private const val FIRST_APPLICATION_UID = 10_000
    private const val FIRST_APP_ZYGOTE_ISOLATED_UID = 90_000
    private const val FIRST_ISOLATED_UID = 99_000
    private val FORMATTED_UID_REGEX = Regex("^u(\\d+)(s|ai|a|i)(\\d+)$")

    /**
     * Parses a UID token formatted by Android's `UserHandle.formatUid` (e.g. `0`, `1000`, `u0a523`,
     * `u10s1001`, `u11a10534`, `u0i12`, `u0ai3`) into its numeric Android UID.
     */
    fun parseDumpsysUid(uidToken: String): Int? {
        val trimmed = uidToken.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.all(Char::isDigit)) {
            return trimmed.toIntOrNull()
        }
        val match = FORMATTED_UID_REGEX.matchEntire(trimmed) ?: return null
        val userId = match.groupValues[1].toIntOrNull() ?: return null
        val kind = match.groupValues[2]
        val offset = match.groupValues[3].toIntOrNull() ?: return null
        val appId = when (kind) {
            "s" -> offset
            "a" -> FIRST_APPLICATION_UID + offset
            "ai" -> FIRST_APP_ZYGOTE_ISOLATED_UID + offset
            "i" -> FIRST_ISOLATED_UID + offset
            else -> return null
        }
        return userId * PER_USER_RANGE + appId
    }

    /**
     * Parses `dumpsys appops` (or `dumpsys appops --mode allow`, optionally pre-filtered with `grep`)
     * into a per-user [PreloadedAppOps] index. Returns null if [lines] does not resemble valid
     * `dumpsys appops` output so callers can fall back cleanly to per-package queries.
     */
    fun parseDumpsysAppOps(lines: List<String>, userId: Int): PreloadedAppOps? {
        var sawServiceStateHeader = false
        var sawUidSection = false
        var currentUid: Int? = null
        var currentPackage: String? = null

        val uidModeOpsByUid = linkedMapOf<Int, MutableSet<String>>()
        val packageModeOpsByPackage = linkedMapOf<String, MutableSet<String>>()
        val uidByPackage = linkedMapOf<String, Int>()

        for (rawLine in lines) {
            if (rawLine.contains("DUMP TIMEOUT")) {
                return null
            }
            if (rawLine.startsWith("AppOps Service state:") ||
                rawLine.startsWith("Current AppOps Service state:")
            ) {
                sawServiceStateHeader = true
                continue
            }
            if (rawLine.startsWith("AppOps Uid Op State")) {
                sawUidSection = true
                continue
            }
            if (rawLine.startsWith("History:")) {
                break
            }

            if (rawLine.startsWith("  Uid ") && rawLine.endsWith(":")) {
                sawUidSection = true
                val token = rawLine.substring("  Uid ".length, rawLine.length - 1).trim()
                val parsedUid = parseDumpsysUid(token)
                currentUid = if (parsedUid != null && parsedUid / PER_USER_RANGE == userId) parsedUid else null
                currentPackage = null
                continue
            }

            val uid = currentUid ?: continue

            if (rawLine.startsWith("    Package ") && rawLine.endsWith(":")) {
                val pkg = rawLine.substring("    Package ".length, rawLine.length - 1).trim()
                currentPackage = pkg.takeIf { it.isNotEmpty() }
                if (currentPackage != null) {
                    uidByPackage[currentPackage] = uid
                }
                continue
            }

            if (!rawLine.startsWith("      ")) continue
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            val pkg = currentPackage
            if (pkg == null) {
                val colonIndex = trimmed.indexOf(':')
                if (colonIndex <= 0) continue
                val opName = trimmed.substring(0, colonIndex).trim()
                if (opName !in SPECIAL_ACCESS_APP_OPS) continue
                val modeToken = trimmed.substring(colonIndex + 1)
                    .substringAfter("mode=", "")
                    .substringBefore(' ')
                    .substringBefore(';')
                    .trim()
                    .lowercase()
                if (modeToken == "allow") {
                    uidModeOpsByUid.getOrPut(uid) { linkedSetOf() }.add(opName)
                }
            } else {
                val openParen = trimmed.indexOf('(')
                val closeParen = if (openParen > 0) trimmed.indexOf(')', openParen + 1) else -1
                if (openParen <= 0 || closeParen <= openParen) continue
                val opName = trimmed.substring(0, openParen).trim()
                if (opName !in SPECIAL_ACCESS_APP_OPS) continue
                val modeToken = trimmed.substring(openParen + 1, closeParen).trim().lowercase()
                if (modeToken == "allow") {
                    packageModeOpsByPackage.getOrPut(pkg) { linkedSetOf() }.add(opName)
                }
            }
        }

        if (!sawServiceStateHeader || !sawUidSection) return null

        return PreloadedAppOps(
            uidModeOpsByUid = uidModeOpsByUid,
            packageModeOpsByPackage = packageModeOpsByPackage,
            uidByPackage = uidByPackage
        )
    }

    fun resolveAllowedAppOps(
        packageName: String,
        packageUid: Int?,
        preloaded: PreloadedAppOps
    ): List<AppOpPermission> {
        val uidOps = packageUid?.let { preloaded.uidModeOpsByUid[it] }.orEmpty()
        val pkgOps = preloaded.packageModeOpsByPackage[packageName].orEmpty()
        if (uidOps.isEmpty() && pkgOps.isEmpty()) return emptyList()

        val merged = linkedMapOf<String, AppOpPermission>()
        for (op in pkgOps) {
            merged[op] = AppOpPermission(op = op, isUidMode = false)
        }
        for (op in uidOps) {
            merged[op] = AppOpPermission(op = op, isUidMode = true)
        }
        return merged.values.sortedBy { it.op }
    }
}

data class PreloadedAppOps(
    val uidModeOpsByUid: Map<Int, Set<String>> = emptyMap(),
    val packageModeOpsByPackage: Map<String, Set<String>> = emptyMap(),
    val uidByPackage: Map<String, Int> = emptyMap()
)

/**
 * Snapshot of system-wide per-user access lists collected once per backup run
 * to avoid repeating expensive global dumpsys/settings queries for every package.
 */
data class DeviceAccessSnapshot(
    val activeDeviceAdminsByPackage: Map<String, List<String>> = emptyMap(),
    val notificationListenersByPackage: Map<String, List<String>> = emptyMap(),
    val notificationPolicyPackages: Set<String> = emptySet(),
    val batteryUnrestrictedPackages: Set<String> = emptySet(),
    val accessibilityServicesByPackage: Map<String, List<String>> = emptyMap(),
    val preloadedAppOps: PreloadedAppOps? = null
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

        val preloadedAppOps = if (includeSpecialAccess) {
            preloadAppOps(userId, commandRunner)
        } else {
            null
        }

        return DeviceAccessSnapshot(
            activeDeviceAdminsByPackage = adminsByPkg,
            notificationListenersByPackage = listenersByPkg,
            notificationPolicyPackages = dndPackages,
            batteryUnrestrictedPackages = batteryPackages,
            accessibilityServicesByPackage = accessibilityByPkg,
            preloadedAppOps = preloadedAppOps
        )
    }

    fun collectSpecialAccess(
        packageName: String,
        userId: Int,
        snapshot: DeviceAccessSnapshot
    ): SpecialAccessMetadata? {
        val preloaded = snapshot.preloadedAppOps
        val appOps = if (preloaded != null) {
            val uid = preloaded.uidByPackage[packageName]
                ?: if (preloaded.uidModeOpsByUid.isNotEmpty()) resolvePackageUid(packageName, userId) else null
            SpecialPermissionsParser.resolveAllowedAppOps(packageName, uid, preloaded)
        } else {
            val result = commandRunner.run("cmd appops get --user $userId ${shellQuote(packageName)}")
            if (!result.isSuccess) {
                throw IllegalStateException(
                    formatShellFailure("Failed to query AppOps for $packageName (user $userId)", result)
                )
            }
            SpecialPermissionsParser.parseAppOpsOutput(result.out)
        }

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
        val quotedPkg = shellQuote(packageName)

        // Ensure ACCESS_RESTRICTED_SETTINGS is restored before notification listeners / device admin
        // on Android 13+, in case the app was restored without Play Store installer metadata.
        val orderedOps = specialAccess.allowedAppOps.sortedByDescending {
            it.op == "ACCESS_RESTRICTED_SETTINGS"
        }
        val (validListeners, mismatchedListeners) = SpecialPermissionsParser.partitionComponentsByPackage(
            specialAccess.enabledNotificationListeners,
            packageName
        )
        val (validAdmins, mismatchedAdmins) = SpecialPermissionsParser.partitionComponentsByPackage(
            specialAccess.activeDeviceAdmins,
            packageName
        )

        val steps = buildList {
            for (appOp in orderedOps) {
                val quotedOp = shellQuote(appOp.op)
                val pkgCmd = "cmd appops set --user $userId $quotedPkg $quotedOp allow"
                if (appOp.isUidMode) {
                    add(
                        BatchedRestoreCommand(
                            label = appOp.op,
                            primaryCommand = "cmd appops set --user $userId --uid $quotedPkg $quotedOp allow",
                            fallbackCommand = pkgCmd
                        )
                    )
                } else {
                    add(BatchedRestoreCommand(label = appOp.op, primaryCommand = pkgCmd))
                }
            }
            for (listener in validListeners) {
                add(
                    BatchedRestoreCommand(
                        label = listener,
                        primaryCommand = "cmd notification allow_listener ${shellQuote(listener)} $userId"
                    )
                )
            }
            if (specialAccess.notificationPolicyAccess) {
                add(
                    BatchedRestoreCommand(
                        label = "DND access",
                        primaryCommand = "cmd notification allow_dnd $quotedPkg $userId"
                    )
                )
            }
            if (specialAccess.ignoringBatteryOptimizations) {
                add(
                    BatchedRestoreCommand(
                        label = "Battery unrestricted",
                        primaryCommand = "dumpsys deviceidle whitelist +$quotedPkg"
                    )
                )
            }
            for (adminComponent in validAdmins) {
                add(
                    BatchedRestoreCommand(
                        label = adminComponent,
                        primaryCommand = "dpm set-active-admin --user $userId ${shellQuote(adminComponent)}"
                    )
                )
            }
        }

        val stepFailuresByIndex = executeBatchedRestoreCommands(steps, commandRunner)

        val failures = mutableListOf<String>()
        var idx = 0
        repeat(orderedOps.size) {
            stepFailuresByIndex[idx++]?.let(failures::add)
        }
        for (mismatched in mismatchedListeners) {
            failures.add("$mismatched (package mismatch)")
        }
        repeat(validListeners.size) {
            stepFailuresByIndex[idx++]?.let(failures::add)
        }
        if (specialAccess.notificationPolicyAccess) {
            stepFailuresByIndex[idx++]?.let(failures::add)
        }
        if (specialAccess.ignoringBatteryOptimizations) {
            stepFailuresByIndex[idx++]?.let(failures::add)
        }
        for (mismatched in mismatchedAdmins) {
            failures.add("$mismatched (package mismatch)")
        }
        repeat(validAdmins.size) {
            stepFailuresByIndex[idx++]?.let(failures::add)
        }

        return failures
    }

    fun restoreAccessibilityServices(
        packageName: String,
        userId: Int,
        services: List<String>,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): List<String> {
        if (services.isEmpty()) return emptyList()
        return restoreAccessibilityServicesBatch(
            userId = userId,
            servicesByPackage = mapOf(packageName to services),
            sdkInt = sdkInt
        )[packageName].orEmpty()
    }

    fun restoreAccessibilityServicesBatch(
        userId: Int,
        servicesByPackage: Map<String, List<String>>,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Map<String, List<String>> {
        if (servicesByPackage.isEmpty()) return emptyMap()
        val failuresByPackage = linkedMapOf<String, MutableList<String>>()
        val validPackages = linkedSetOf<String>()
        val allValidServices = mutableListOf<String>()

        for ((packageName, services) in servicesByPackage) {
            if (services.isEmpty()) continue
            val (validServices, mismatchedServices) = SpecialPermissionsParser.partitionComponentsByPackage(
                services,
                packageName
            )
            if (mismatchedServices.isNotEmpty()) {
                val pkgFailures = failuresByPackage.getOrPut(packageName) { mutableListOf() }
                for (mismatched in mismatchedServices) {
                    pkgFailures.add("$mismatched (package mismatch)")
                }
            }
            if (validServices.isNotEmpty()) {
                validPackages.add(packageName)
                allValidServices.addAll(validServices)
            }
        }

        if (allValidServices.isEmpty()) {
            return failuresByPackage
        }

        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            // Unblock sideloaded accessibility services on Android 13+ in bounded chunks so a slow
            // or timed-out AppOps batch never shares a deadline with the settings read below.
            for (chunk in validPackages.toList().chunked(ACCESSIBILITY_APPOPS_CHUNK_SIZE)) {
                val unblockChunkCmd = chunk.joinToString("; ") { pkg ->
                    "cmd appops set --user $userId ${shellQuote(pkg)} ACCESS_RESTRICTED_SETTINGS allow >/dev/null 2>&1"
                } + "; true"
                if (!commandRunner.run(unblockChunkCmd).isSuccess) {
                    for (pkg in chunk) {
                        commandRunner.run(
                            "cmd appops set --user $userId ${shellQuote(pkg)} ACCESS_RESTRICTED_SETTINGS allow >/dev/null 2>&1"
                        )
                    }
                }
            }
        }

        val currentResult = commandRunner.run(
            "settings get --user $userId secure $SETTING_ACCESSIBILITY_SERVICES"
        )
        if (!currentResult.isSuccess) {
            val output = (currentResult.err + currentResult.out).joinToString(" ").trim()
            val error = if (output.isBlank()) SETTING_ACCESSIBILITY_SERVICES else "$SETTING_ACCESSIBILITY_SERVICES ($output)"
            for (pkg in validPackages) {
                failuresByPackage.getOrPut(pkg) { mutableListOf() }.add(error)
            }
            return failuresByPackage
        }

        val currentRaw = currentResult.out.joinToString("\n").trim()
        val merged = SpecialPermissionsParser.mergeColonSeparatedComponents(currentRaw, allValidServices)
        if (merged.isEmpty()) return failuresByPackage

        val putServicesCmd = "settings put --user $userId secure $SETTING_ACCESSIBILITY_SERVICES ${shellQuote(merged)}"
        val enableCmd = "settings put --user $userId secure accessibility_enabled 1"
        val writeScript = buildString {
            append("out=$(").append(putServicesCmd).append(" 2>&1)\n")
            append("if [ \$? -ne 0 ]; then\n")
            append("  echo '").append(BATCH_FAIL_START_PREFIX).append("0'\n")
            append("  echo \"\$out\"\n")
            append("  echo '").append(BATCH_FAIL_END_MARKER).append("'\n")
            append("else\n")
            append("  out=$(").append(enableCmd).append(" 2>&1)\n")
            append("  if [ \$? -ne 0 ]; then\n")
            append("    echo '").append(BATCH_FAIL_START_PREFIX).append("1'\n")
            append("    echo \"\$out\"\n")
            append("    echo '").append(BATCH_FAIL_END_MARKER).append("'\n")
            append("  fi\n")
            append("fi\n")
            append("echo '").append(BATCH_DONE_MARKER).append('\'')
        }

        val writeFailure: String? = run {
            val batchResult = commandRunner.run(writeScript)
            if (batchResult.isSuccess && batchResult.out.any { it.trim() == BATCH_DONE_MARKER }) {
                val parsed = parseBatchedRestoreFailures(batchResult.out)
                when {
                    0 in parsed -> formatItemFailure("enabled_accessibility_services", parsed.getValue(0))
                    1 in parsed -> formatItemFailure("accessibility_enabled", parsed.getValue(1))
                    else -> null
                }
            } else {
                val putServicesResult = commandRunner.run(putServicesCmd)
                if (!putServicesResult.isSuccess) {
                    formatItemFailure(
                        "enabled_accessibility_services",
                        (putServicesResult.err + putServicesResult.out).joinToString(" ").trim()
                    )
                } else {
                    val enableResult = commandRunner.run(enableCmd)
                    if (!enableResult.isSuccess) {
                        formatItemFailure(
                            "accessibility_enabled",
                            (enableResult.err + enableResult.out).joinToString(" ").trim()
                        )
                    } else {
                        null
                    }
                }
            }
        }

        if (writeFailure != null) {
            for (pkg in validPackages) {
                failuresByPackage.getOrPut(pkg) { mutableListOf() }.add(writeFailure)
            }
        }

        return failuresByPackage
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

    private fun resolvePackageUid(packageName: String, userId: Int): Int? {
        if (userId != DeviceUtils.currentUserId()) return null
        val pm = context.packageManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                pm.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_ARCHIVED_PACKAGES)
                ).uid
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L)).uid
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0).uid
            }
        } catch (_: Exception) {
            null
        }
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
        const val ACCESSIBILITY_APPOPS_CHUNK_SIZE = 10
    }
}

internal fun preloadAppOps(userId: Int, commandRunner: CommandRunner): PreloadedAppOps? {
    // Filter dumpsys output inside the shell so Shizuku Binder IPC stays well below the 1 MiB limit.
    val grepFilter = "grep -F" +
        " -e 'AppOps Service state:'" +
        " -e 'Current AppOps Service state:'" +
        " -e 'AppOps Uid Op State'" +
        " -e '  Uid '" +
        " -e '    Package '" +
        " -e 'mode=allow'" +
        " -e '(allow)'" +
        " -e 'History:'" +
        " -e 'DUMP TIMEOUT'"
    val commands = listOf(
        "(set -o pipefail 2>/dev/null; dumpsys appops --mode allow | $grepFilter)",
        "(set -o pipefail 2>/dev/null; dumpsys appops | $grepFilter)"
    )
    for (command in commands) {
        val result = commandRunner.run(command)
        if (result.isSuccess && result.err.none { it.contains("DUMP TIMEOUT") }) {
            SpecialPermissionsParser.parseDumpsysAppOps(result.out, userId)?.let { return it }
        }
    }
    return null
}

internal const val BATCH_FAIL_START_PREFIX = "__RESTOID_FAIL_START__"
internal const val BATCH_FAIL_END_MARKER = "__RESTOID_FAIL_END__"
internal const val BATCH_DONE_MARKER = "__RESTOID_BATCH_DONE__"

internal data class BatchedRestoreCommand(
    val label: String,
    val primaryCommand: String,
    val fallbackCommand: String? = null
)

internal fun formatItemFailure(label: String, output: String): String =
    if (output.isBlank()) label else "$label ($output)"

internal fun buildBatchedRestoreScript(commands: List<BatchedRestoreCommand>): String {
    if (commands.isEmpty()) return ""
    return buildString {
        commands.forEachIndexed { idx, step ->
            append("out=$(").append(step.primaryCommand).append(" 2>&1)\n")
            if (step.fallbackCommand != null) {
                append("if [ \$? -ne 0 ]; then\n")
                append("  out=$(").append(step.fallbackCommand).append(" 2>&1)\n")
                append("  if [ \$? -ne 0 ]; then\n")
                append("    echo '").append(BATCH_FAIL_START_PREFIX).append(idx).append("'\n")
                append("    echo \"\$out\"\n")
                append("    echo '").append(BATCH_FAIL_END_MARKER).append("'\n")
                append("  fi\n")
                append("fi\n")
            } else {
                append("if [ \$? -ne 0 ]; then\n")
                append("  echo '").append(BATCH_FAIL_START_PREFIX).append(idx).append("'\n")
                append("  echo \"\$out\"\n")
                append("  echo '").append(BATCH_FAIL_END_MARKER).append("'\n")
                append("fi\n")
            }
        }
        append("echo '").append(BATCH_DONE_MARKER).append('\'')
    }
}

internal fun parseBatchedRestoreFailures(lines: List<String>): Map<Int, String> {
    val failures = linkedMapOf<Int, String>()
    var currentIdx: Int? = null
    val currentLines = mutableListOf<String>()

    for (rawLine in lines) {
        val trimmed = rawLine.trim()
        when {
            trimmed.startsWith(BATCH_FAIL_START_PREFIX) -> {
                currentIdx = trimmed.removePrefix(BATCH_FAIL_START_PREFIX).toIntOrNull()
                currentLines.clear()
            }
            trimmed == BATCH_FAIL_END_MARKER -> {
                val idx = currentIdx
                if (idx != null) {
                    failures[idx] = currentLines.joinToString(" ").trim()
                }
                currentIdx = null
                currentLines.clear()
            }
            currentIdx != null -> {
                if (trimmed.isNotEmpty()) {
                    currentLines.add(trimmed)
                }
            }
        }
    }
    return failures
}

internal fun executeBatchedRestoreCommands(
    commands: List<BatchedRestoreCommand>,
    commandRunner: CommandRunner,
    maxCommandsPerChunk: Int = 100
): Map<Int, String> {
    if (commands.isEmpty()) return emptyMap()
    val failures = linkedMapOf<Int, String>()
    var offset = 0
    while (offset < commands.size) {
        val chunk = commands.subList(offset, (offset + maxCommandsPerChunk).coerceAtMost(commands.size))
        val script = buildBatchedRestoreScript(chunk)
        val batchResult = commandRunner.run(script)
        if (batchResult.isSuccess && batchResult.out.any { it.trim() == BATCH_DONE_MARKER }) {
            val parsed = parseBatchedRestoreFailures(batchResult.out)
            for ((localIdx, output) in parsed) {
                val step = chunk.getOrNull(localIdx) ?: continue
                failures[offset + localIdx] = formatItemFailure(step.label, output)
            }
        } else {
            // Fall back cleanly to per-command execution if the batched shell invocation failed.
            chunk.forEachIndexed { localIdx, step ->
                val primaryResult = commandRunner.run(step.primaryCommand)
                val finalResult = if (!primaryResult.isSuccess && step.fallbackCommand != null) {
                    commandRunner.run(step.fallbackCommand)
                } else {
                    primaryResult
                }
                if (!finalResult.isSuccess) {
                    val output = (finalResult.err + finalResult.out).joinToString(" ").trim()
                    failures[offset + localIdx] = formatItemFailure(step.label, output)
                }
            }
        }
        offset += chunk.size
    }
    return failures
}

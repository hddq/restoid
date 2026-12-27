package io.github.hddq.restoid.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Modifier

data class DecodedNetworkPolicy(
    val bitmask: Int,
    val unsupportedFlags: List<String> = emptyList()
)

/**
 * Pure codec converting Android `NetworkPolicyManager` UID policy bitmasks to and from portable
 * symbolic flag names (supporting AOSP and custom ROM flags such as LineageOS/crDroid/CalyxOS).
 */
object NetworkPolicyCodec {

    private val RAW_HEX_PREFIX = "RAW_0x"

    private val FLAG_ALIASES: Map<String, List<String>> = mapOf(
        "POLICY_REJECT_ON_WLAN" to listOf("POLICY_REJECT_WIFI"),
        "POLICY_REJECT_WIFI" to listOf("POLICY_REJECT_ON_WLAN"),
        "POLICY_REJECT_ON_DATA" to listOf("POLICY_REJECT_CELLULAR"),
        "POLICY_REJECT_CELLULAR" to listOf("POLICY_REJECT_ON_DATA"),
        "POLICY_REJECT_ON_VPN" to listOf("POLICY_REJECT_VPN"),
        "POLICY_REJECT_VPN" to listOf("POLICY_REJECT_ON_VPN"),
        "POLICY_NETWORK_ISOLATED" to listOf("POLICY_REJECT_ALL"),
        "POLICY_REJECT_ALL" to listOf("POLICY_NETWORK_ISOLATED")
    )

    fun readDevicePolicyConstants(): Map<String, Int> {
        val result = linkedMapOf<String, Int>()
        try {
            val clazz = Class.forName("android.net.NetworkPolicyManager")
            for (field in clazz.fields) {
                val mods = field.modifiers
                if (!Modifier.isStatic(mods) || !Modifier.isFinal(mods) || field.type != Int::class.javaPrimitiveType) {
                    continue
                }
                if (!field.name.startsWith("POLICY_")) continue
                val value = field.getInt(null)
                if (value != 0 && (value and (value - 1)) == 0) {
                    result[field.name] = value
                }
            }
        } catch (_: Throwable) {
            // Class or field unavailable in non-Android unit test JVMs.
        }
        return result
    }

    fun encodePolicyMask(policyMask: Int, deviceConstants: Map<String, Int>): List<String> {
        if (policyMask == 0) return emptyList()

        // Prefer a deterministic single name per bit in case a ROM aliases two constants to one bit.
        val nameByBit = linkedMapOf<Int, String>()
        for ((name, bit) in deviceConstants.entries.sortedBy { it.key }) {
            if (bit != 0 && (bit and (bit - 1)) == 0) {
                nameByBit.putIfAbsent(bit, name)
            }
        }

        val flags = mutableListOf<String>()
        var remaining = policyMask
        for ((bit, name) in nameByBit.entries.sortedBy { it.key }) {
            if ((remaining and bit) != 0) {
                flags.add(name)
                remaining = remaining and bit.inv()
            }
        }

        // Preserve any unknown bits so backups never silently drop a ROM-specific flag.
        var bitIndex = 0
        while (remaining != 0 && bitIndex < 32) {
            val bit = 1 shl bitIndex
            if ((remaining and bit) != 0) {
                flags.add("$RAW_HEX_PREFIX${bit.toUInt().toString(16)}")
                remaining = remaining and bit.inv()
            }
            bitIndex++
        }
        return flags
    }

    fun decodePolicyFlags(flags: List<String>, deviceConstants: Map<String, Int>): DecodedNetworkPolicy {
        if (flags.isEmpty()) return DecodedNetworkPolicy(bitmask = 0)

        var bitmask = 0
        val unsupported = mutableListOf<String>()
        for (rawFlag in flags) {
            val flag = rawFlag.trim()
            if (flag.isEmpty()) continue

            val direct = deviceConstants[flag]
            if (direct != null) {
                bitmask = bitmask or direct
                continue
            }

            val aliased = FLAG_ALIASES[flag]?.firstNotNullOfOrNull { deviceConstants[it] }
            if (aliased != null) {
                bitmask = bitmask or aliased
                continue
            }

            unsupported.add(flag)
        }
        return DecodedNetworkPolicy(bitmask = bitmask, unsupportedFlags = unsupported)
    }
}

/**
 * Reads and restores per-app `NetworkPolicyManager` UID policies via [PrivilegedBridgeClient]
 * (works with both Root and Shizuku).
 */
class NetworkPolicyManagerHelper(
    private val context: Context,
    private val privilegedBridgeClient: PrivilegedBridgeClient = DefaultPrivilegedBridgeClient(context),
    private val existingBridge: IPrivilegedBridge? = null
) {

    private suspend fun <T> withBridge(block: suspend (IPrivilegedBridge) -> T): T =
        if (existingBridge != null) block(existingBridge) else privilegedBridgeClient.withBridge(block)

    suspend fun captureNetworkPolicies(packageNames: List<String>): Map<String, List<String>> {
        if (packageNames.isEmpty()) return emptyMap()

        val uidByPackage = resolvePackageUids(packageNames)
        if (uidByPackage.isEmpty()) return emptyMap()

        val distinctUids = uidByPackage.values.distinct()
        val requestJson = JSONObject().apply {
            put("uids", JSONArray(distinctUids))
        }.toString()

        val response = JSONObject(withBridge { it.exportNetworkPolicies(requestJson) })
        if (!response.optBoolean("ok", false)) {
            throw IllegalStateException(response.optString("error", "Failed to read network policies"))
        }

        val policiesObj = response.optJSONObject("policies") ?: JSONObject()
        val flagsByUid = linkedMapOf<Int, List<String>>()
        val uidKeys = policiesObj.keys()
        while (uidKeys.hasNext()) {
            val uidKey = uidKeys.next()
            val uid = uidKey.toIntOrNull() ?: continue
            val arr = policiesObj.optJSONArray(uidKey) ?: continue
            flagsByUid[uid] = List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        }

        return uidByPackage.mapValues { (_, uid) -> flagsByUid[uid].orEmpty() }
    }

    /**
     * Restores [flags] for [packageName]. Returns a list of failure descriptions (empty on full success),
     * matching [SpecialPermissionsManager]'s contract for `restoreMetadataGrant`.
     */
    suspend fun restoreNetworkPolicy(packageName: String, flags: List<String>): List<String> {
        val uid = resolvePackageUid(packageName) ?: return listOf("package UID not found")
        return try {
            withBridge { bridge -> applyNetworkPolicyOnBridge(bridge, uid, flags) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            listOf(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Restores network policies for multiple packages in a single bridge session using bulk UID
     * resolution when more than [BULK_UID_RESOLUTION_THRESHOLD] packages are requested.
     * Returns a map of `packageName -> failure descriptions` (empty list on full success).
     */
    suspend fun restoreNetworkPolicies(
        policiesByPackage: Map<String, List<String>>
    ): Map<String, List<String>> {
        if (policiesByPackage.isEmpty()) return emptyMap()

        val uidByPackage = resolvePackageUids(policiesByPackage.keys)
        val results = linkedMapOf<String, List<String>>()
        val toRestore = mutableListOf<Triple<String, Int, List<String>>>()

        for ((pkg, flags) in policiesByPackage) {
            val uid = uidByPackage[pkg]
            if (uid == null) {
                results[pkg] = listOf("package UID not found")
            } else {
                toRestore.add(Triple(pkg, uid, flags))
            }
        }

        if (toRestore.isEmpty()) return results

        val groupedByUid = linkedMapOf<Int, MutableList<Pair<String, List<String>>>>()
        for ((pkg, uid, flags) in toRestore) {
            groupedByUid.getOrPut(uid) { mutableListOf() }.add(pkg to flags)
        }

        val uidWrites = mutableListOf<Triple<Int, List<String>, List<String>>>()
        for ((uid, entries) in groupedByUid) {
            val distinctFlagSets = entries.map { it.second.toSet() }.distinct()
            if (distinctFlagSets.size > 1) {
                val conflictMsg = "conflicting network policies for shared UID $uid"
                for ((pkg, _) in entries) {
                    results[pkg] = listOf(conflictMsg)
                }
            } else {
                uidWrites.add(Triple(uid, entries.first().second, entries.map { it.first }))
            }
        }

        if (uidWrites.isEmpty()) return results

        try {
            withBridge { bridge ->
                for ((uid, flags, pkgs) in uidWrites) {
                    val outcome = try {
                        applyNetworkPolicyOnBridge(bridge, uid, flags)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        listOf(e.message ?: e.javaClass.simpleName)
                    }
                    for (pkg in pkgs) {
                        results[pkg] = outcome
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val err = e.message ?: e.javaClass.simpleName
            for ((_, _, pkgs) in uidWrites) {
                for (pkg in pkgs) {
                    results.putIfAbsent(pkg, listOf(err))
                }
            }
        }

        return results
    }

    private fun applyNetworkPolicyOnBridge(
        bridge: IPrivilegedBridge,
        uid: Int,
        flags: List<String>
    ): List<String> {
        val payloadJson = JSONObject().apply {
            put("uid", uid)
            put("flags", JSONArray(flags))
        }.toString()
        val responseRaw = bridge.importNetworkPolicy(payloadJson)
        return parseImportNetworkPolicyResponse(responseRaw)
    }

    internal fun resolvePackageUids(packageNames: Collection<String>): Map<String, Int> {
        if (packageNames.isEmpty()) return emptyMap()
        if (packageNames.size > BULK_UID_RESOLUTION_THRESHOLD) {
            val bulk = runCatching {
                val installed = getInstalledApplicationsCompat(context.packageManager)
                resolvePackageUidsFromInstalledApps(packageNames, installed)
            }.getOrNull()
            if (bulk != null) return bulk
        }
        val uidByPackage = linkedMapOf<String, Int>()
        for (pkg in packageNames) {
            val uid = resolvePackageUid(pkg) ?: continue
            uidByPackage[pkg] = uid
        }
        return uidByPackage
    }

    private fun resolvePackageUid(packageName: String): Int? = runCatching {
        val pm = context.packageManager
        val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            pm.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_ARCHIVED_PACKAGES)
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, 0)
        }
        appInfo.uid
    }.getOrNull()?.takeIf { it >= Process.FIRST_APPLICATION_UID }

    private fun getInstalledApplicationsCompat(pm: PackageManager): List<ApplicationInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            pm.getInstalledApplications(
                PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_ARCHIVED_PACKAGES)
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }

    companion object {
        internal const val BULK_UID_RESOLUTION_THRESHOLD = 5

        internal fun resolvePackageUidsFromInstalledApps(
            packageNames: Collection<String>,
            installedApps: List<ApplicationInfo>,
            firstApplicationUid: Int = Process.FIRST_APPLICATION_UID
        ): Map<String, Int> {
            val requested = packageNames.toSet()
            val uidMap = HashMap<String, Int>(requested.size)
            for (app in installedApps) {
                val pkg = app.packageName ?: continue
                if (pkg in requested && app.uid >= firstApplicationUid) {
                    uidMap[pkg] = app.uid
                }
            }
            val ordered = linkedMapOf<String, Int>()
            for (pkg in packageNames) {
                uidMap[pkg]?.let { ordered[pkg] = it }
            }
            return ordered
        }

        internal fun parseImportNetworkPolicyResponse(responseRaw: String): List<String> {
            val response = JSONObject(responseRaw)
            val failures = mutableListOf<String>()
            val unsupported = response.optJSONArray("unsupported")
            if (unsupported != null) {
                for (i in 0 until unsupported.length()) {
                    val flag = unsupported.optString(i)
                    if (flag.isNotBlank()) failures.add("unsupported flag $flag")
                }
            }
            if (!response.optBoolean("ok", false)) {
                val err = response.optString("error", "failed to apply network policy")
                if (err.isNotBlank() && failures.isEmpty()) failures.add(err)
            }
            return failures
        }
    }
}

package io.github.hddq.restoid.data

import android.content.AttributionSource
import android.content.ComponentName
import android.content.Intent
import android.content.IntentSender
import android.content.pm.ArchivedActivityInfo
import android.content.pm.ArchivedPackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.UserHandle
import android.util.Base64
import android.util.Log
import dalvik.system.PathClassLoader
import io.github.hddq.restoid.model.AppArchiveMetadata
import io.github.hddq.restoid.model.InstallArchivedPackagePayload
import io.github.hddq.restoid.privileged.IPrivilegedBridge
import io.github.hddq.restoid.util.shellQuote
import io.github.hddq.restoid.work.createInstallSession
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStreamReader
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.security.cert.CertificateFactory
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Shared privileged bridge implementation used by both [PrivilegedRootService] (libsu)
 * and [PrivilegedShizukuService] (Shizuku UserService).
 */
class PrivilegedBridgeImpl : IPrivilegedBridge.Stub() {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val cancelled = AtomicBoolean(false)
    private val activeProcess = AtomicReference<Process?>(null)

    @Volatile
    private var cachedHasLineage: Boolean? = null

    override fun destroy() {
        // No-op: RootService lifecycle is managed by libsu.
    }

    override fun cancelCurrentOperation() {
        cancelled.set(true)
        activeProcess.getAndSet(null)?.let(::terminateProcess)
    }

    override fun hasLineageSettings(): Boolean {
        cachedHasLineage?.let { return it }
        val result = runProcess(listOf("settings", "--lineage", "list", "system")).exitCode == 0
        cachedHasLineage = result
        return result
    }

    private data class NamespacePolicy(
        val allowedKeys: Set<String>,
        val validators: Map<String, Any>
    )

    private fun resolveSettingsProviderApk(): String? {
        val pmResult = runProcess(listOf("pm", "path", "com.android.providers.settings"))
        if (pmResult.exitCode == 0) {
            val resolved = pmResult.stdout.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.startsWith("package:") }
                ?.removePrefix("package:")
                ?.trim()
                ?.takeIf { it.isNotEmpty() && File(it).isFile }
            if (resolved != null) return resolved
        }
        return listOf(
            "/system/priv-app/SettingsProvider/SettingsProvider.apk",
            "/system_ext/priv-app/SettingsProvider/SettingsProvider.apk"
        ).firstOrNull { File(it).isFile }
    }

    private fun loadUnsafeAospValidators(loader: ClassLoader): Set<Any>? {
        val unsafe = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        return try {
            val clazz = loader.loadClass("android.provider.settings.validators.SettingsValidators")
            for (fieldName in AndroidSettingsExclusions.unsafeAospValidatorFieldNames) {
                try {
                    val value = clazz.getField(fieldName).get(null)
                    if (value != null) unsafe.add(value)
                } catch (_: Throwable) {
                    // Field may not exist on older/newer Android versions.
                }
            }
            if (unsafe.isEmpty()) {
                Log.w(TAG, "No unsafe AOSP validators resolved from SettingsValidators")
                null
            } else {
                unsafe
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to inspect SettingsValidators fields: ${t.message}")
            null
        }
    }

    private fun loadAospNamespacePolicy(
        loader: ClassLoader,
        ns: SettingsNamespace,
        unsafeValidators: Set<Any>
    ): NamespacePolicy? {
        val prefix = when (ns) {
            SettingsNamespace.SYSTEM -> "System"
            SettingsNamespace.SECURE -> "Secure"
            SettingsNamespace.GLOBAL -> "Global"
            else -> return null
        }
        return try {
            val backupClass = loader.loadClass("android.provider.settings.backup.${prefix}Settings")
            val rawKeys = backupClass.getField("SETTINGS_TO_BACKUP").get(null) as? Array<*> ?: return null

            val validatorClass = loader.loadClass("android.provider.settings.validators.${prefix}SettingsValidators")
            val rawMap = validatorClass.getField("VALIDATORS").get(null) as? Map<*, *> ?: return null
            val validators = buildMap<String, Any> {
                rawMap.forEach { (k, v) ->
                    if (k is String && v != null) put(k, v)
                }
            }

            val allowed = linkedSetOf<String>()
            for (item in rawKeys) {
                val key = item as? String ?: continue
                if (AndroidSettingsExclusions.isExcludedKey(ns, key)) continue
                val validator = validators[key] ?: continue
                if (validator in unsafeValidators) continue
                allowed.add(key)
            }
            NamespacePolicy(allowedKeys = allowed, validators = validators)
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to load ${prefix}Settings backup policy: ${t.message}")
            null
        }
    }

    private fun loadLineageSettingsClass(): Class<*>? {
        try {
            return Class.forName("lineageos.providers.LineageSettings")
        } catch (_: Throwable) {
            // Not on boot classpath; fall back to framework jars.
        }
        val jarPath = listOf(
            "/system/framework/org.lineageos.platform.jar",
            "/system_ext/framework/org.lineageos.platform.jar"
        ).firstOrNull { File(it).isFile } ?: return null

        return try {
            val loader = PathClassLoader(jarPath, ClassLoader.getSystemClassLoader())
            loader.loadClass("lineageos.providers.LineageSettings")
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to load LineageSettings from $jarPath: ${t.message}")
            null
        }
    }

    private fun loadLineageNamespacePolicies(): Map<SettingsNamespace, NamespacePolicy> {
        val baseClass = loadLineageSettingsClass() ?: return emptyMap()
        val loader = baseClass.classLoader ?: ClassLoader.getSystemClassLoader()
        val result = linkedMapOf<SettingsNamespace, NamespacePolicy>()
        val mapping = listOf(
            SettingsNamespace.LINEAGE_SYSTEM to "System",
            SettingsNamespace.LINEAGE_SECURE to "Secure",
            SettingsNamespace.LINEAGE_GLOBAL to "Global"
        )
        for ((ns, innerName) in mapping) {
            try {
                val innerClass = loader.loadClass("lineageos.providers.LineageSettings\$$innerName")
                val rawMap = innerClass.getField("VALIDATORS").get(null) as? Map<*, *> ?: continue
                val validators = linkedMapOf<String, Any>()
                val allowed = linkedSetOf<String>()
                rawMap.forEach { (k, v) ->
                    if (k is String && v != null && !AndroidSettingsExclusions.isExcludedKey(ns, k)) {
                        validators[k] = v
                        allowed.add(k)
                    }
                }
                result[ns] = NamespacePolicy(allowedKeys = allowed, validators = validators)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to load LineageSettings.$innerName.VALIDATORS: ${t.message}")
            }
        }
        return result
    }

    private fun loadRomSettingsPolicy(includeLineage: Boolean): Map<SettingsNamespace, NamespacePolicy>? {
        val apkPath = resolveSettingsProviderApk() ?: run {
            Log.w(TAG, "SettingsProvider.apk not found")
            return null
        }
        val aospPolicies = linkedMapOf<SettingsNamespace, NamespacePolicy>()
        try {
            val loader = PathClassLoader(apkPath, ClassLoader.getSystemClassLoader())
            val unsafeValidators = loadUnsafeAospValidators(loader) ?: return null
            for (ns in SettingsNamespace.aospEntries) {
                val policy = loadAospNamespacePolicy(loader, ns, unsafeValidators)
                if (policy != null) {
                    aospPolicies[ns] = policy
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load SettingsProvider.apk ($apkPath): ${t.message}")
            return null
        }

        if (aospPolicies.isEmpty()) {
            return null
        }

        val combined = linkedMapOf<SettingsNamespace, NamespacePolicy>()
        combined.putAll(aospPolicies)
        if (includeLineage) {
            combined.putAll(loadLineageNamespacePolicies())
        }
        return combined
    }

    override fun exportSettings(requestJson: String): String {
        cancelled.set(false)
        return try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                return errorJson("Android settings backup requires Android 11 or newer")
            }
            val req = JSONObject(requestJson)
            val userId = req.optInt("userId", 0)
            val lineageAvailable = hasLineageSettings()
            val policies = loadRomSettingsPolicy(includeLineage = lineageAvailable)
                ?: return errorJson("Android settings backup is unavailable on this ROM (could not read SettingsProvider backup policy)")

            val exportedEntries = mutableListOf<SettingEntry>()
            val skippedNamespaces = mutableListOf<String>()
            var listedNamespaces = 0
            var lastError: String? = null

            for ((ns, policy) in policies) {
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                if (policy.allowedKeys.isEmpty()) continue
                val proc = runProcess(buildSettingsListCommand(ns, userId))
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                if (proc.exitCode != 0) {
                    val reason = proc.stderr.trim().ifEmpty { "exit code ${proc.exitCode}" }
                    Log.w(TAG, "Failed to list ${ns.wireName} settings: $reason")
                    lastError = "Failed to read ${ns.wireName} settings: $reason"
                    skippedNamespaces.add(ns.wireName)
                    continue
                }
                listedNamespaces++
                val currentValues = parseSettingsListOutput(proc.stdout)
                for (key in policy.allowedKeys) {
                    val value = currentValues[key] ?: continue
                    exportedEntries.add(
                        SettingEntry(
                            namespace = ns.wireName,
                            key = key,
                            value = value
                        )
                    )
                }
            }

            if (listedNamespaces == 0) {
                return errorJson(lastError ?: "Failed to read Android settings")
            }

            if (cancelled.get()) return errorJson(ERR_CANCELLED)
            val lineageVersion = runProcess(listOf("getprop", "ro.lineage.version"))
                .stdout.trim().takeIf { it.isNotEmpty() }

            val payload = AndroidSettingsBackupPayload(
                sdkInt = Build.VERSION.SDK_INT,
                deviceModel = Build.MODEL.orEmpty(),
                lineageVersion = lineageVersion,
                entries = exportedEntries
            )

            JSONObject().apply {
                put("ok", true)
                put("payload", json.encodeToString(AndroidSettingsBackupPayload.serializer(), payload))
                if (skippedNamespaces.isNotEmpty()) {
                    put("skippedNamespaces", JSONArray(skippedNamespaces))
                }
            }.toString()
        } catch (t: Throwable) {
            Log.e(TAG, "exportSettings failed", t)
            errorJson(t.message ?: t.javaClass.simpleName)
        }
    }

    override fun importSettings(payloadJson: String): String {
        cancelled.set(false)
        return try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                return errorJson("Android settings restore requires Android 11 or newer")
            }
            val wrapper = JSONObject(payloadJson)
            val userId = wrapper.optInt("userId", 0)
            val rawPayload = wrapper.getString("payload")
            val payload = json.decodeFromString(AndroidSettingsBackupPayload.serializer(), rawPayload)

            val lineageAvailable = hasLineageSettings()
            val policies = loadRomSettingsPolicy(includeLineage = lineageAvailable)
                ?: return errorJson("Android settings restore is unavailable on this ROM (could not read SettingsProvider backup policy)")

            val namespacesInPayload = payload.entries
                .mapNotNull { SettingsNamespace.fromWireName(it.namespace) }
                .filterTo(linkedSetOf()) { it in policies }

            val currentByNamespace = mutableMapOf<SettingsNamespace, Map<String, String>>()
            for (ns in namespacesInPayload) {
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                val proc = runProcess(buildSettingsListCommand(ns, userId))
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                if (proc.exitCode == 0) {
                    currentByNamespace[ns] = parseSettingsListOutput(proc.stdout)
                } else {
                    Log.w(TAG, "Failed to pre-read ${ns.wireName} settings before restore: ${proc.stderr.trim()}")
                }
            }

            var restored = 0
            var skipped = 0
            var failed = 0
            val changedSettings = linkedMapOf<Pair<SettingsNamespace, String>, String>()
            val pendingWrites = mutableListOf<PendingSettingWrite>()

            for (entry in payload.entries) {
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                val ns = SettingsNamespace.fromWireName(entry.namespace)
                val policy = ns?.let { policies[it] }
                if (ns == null || policy == null || entry.key !in policy.allowedKeys) {
                    skipped++
                    continue
                }
                when (validateSettingValue(policy.validators[entry.key], entry.value)) {
                    ValidationResult.VALID -> Unit
                    ValidationResult.REJECTED -> {
                        skipped++
                        continue
                    }
                    ValidationResult.ERROR -> {
                        failed++
                        continue
                    }
                }
                val currentValue = currentByNamespace[ns]?.get(entry.key)
                if (currentValue != null && currentValue == entry.value) {
                    val nsKey = ns to entry.key
                    if (nsKey in SIDE_EFFECT_KEYS) {
                        changedSettings[nsKey] = entry.value
                    }
                    skipped++
                    continue
                }

                pendingWrites.add(
                    PendingSettingWrite(
                        namespace = ns,
                        wireNamespace = entry.namespace,
                        key = entry.key,
                        value = entry.value,
                        argv = buildSettingsPutCommand(ns, userId, entry.key, entry.value)
                    )
                )
            }

            for (chunk in pendingWrites.chunked(BATCH_CHUNK_SIZE)) {
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                val results = runBatchedCommands(
                    commands = chunk.map { it.argv },
                    timeoutSeconds = maxOf(30L, chunk.size * 2L)
                )
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                chunk.forEachIndexed { idx, write ->
                    val res = results[idx]
                    if (res != null && res.exitCode == 0) {
                        restored++
                        changedSettings[write.namespace to write.key] = write.value
                    } else {
                        val detail = res?.output?.trim().orEmpty().ifEmpty { "exit code ${res?.exitCode ?: -1}" }
                        Log.w(TAG, "Failed to restore ${write.wireNamespace}/${write.key}: $detail")
                        failed++
                    }
                }
            }

            if (changedSettings.isNotEmpty() && !cancelled.get()) {
                val currentNightModeCustomType = currentByNamespace[SettingsNamespace.SECURE]?.get("ui_night_mode_custom_type")
                failed += applySideEffectsForChangedSettings(userId, changedSettings, currentNightModeCustomType)
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
            }

            JSONObject().apply {
                put("ok", true)
                put("restoredCount", restored)
                put("skippedCount", skipped)
                put("failedCount", failed)
            }.toString()
        } catch (t: Throwable) {
            Log.e(TAG, "importSettings failed", t)
            errorJson(t.message ?: t.javaClass.simpleName)
        }
    }

    private fun applySideEffectsForChangedSettings(
        userId: Int,
        changed: Map<Pair<SettingsNamespace, String>, String>,
        currentNightModeCustomType: String? = null
    ): Int {
        var failed = 0
        val nightMode = changed[SettingsNamespace.SECURE to "ui_night_mode"]
        if (nightMode != null) {
            val customType = changed[SettingsNamespace.SECURE to "ui_night_mode_custom_type"]
                ?: currentNightModeCustomType
            val modeArg = resolveNightModeArg(nightMode, customType)
            if (modeArg != null) {
                val proc = runProcess(listOf("cmd", "uimode", "night", modeArg))
                if (proc.exitCode != 0 && !cancelled.get()) {
                    val detail = (proc.stderr.ifBlank { proc.stdout }).trim().ifEmpty { "exit code ${proc.exitCode}" }
                    Log.w(TAG, "Failed to apply night mode ($modeArg): $detail")
                    failed++
                }
            }
        }
        val navMode = changed[SettingsNamespace.SECURE to "navigation_mode"]
        if (navMode != null) {
            val overlay = when (navMode) {
                "0" -> "com.android.internal.systemui.navbar.threebutton"
                "1" -> "com.android.internal.systemui.navbar.twobutton"
                "2" -> "com.android.internal.systemui.navbar.gestural"
                else -> null
            }
            if (overlay != null) {
                val proc = runProcess(listOf("cmd", "overlay", "enable-exclusive", "--user", userId.toString(), "--category", overlay))
                if (proc.exitCode != 0 && !cancelled.get()) {
                    val detail = (proc.stderr.ifBlank { proc.stdout }).trim().ifEmpty { "exit code ${proc.exitCode}" }
                    Log.w(TAG, "Failed to apply navigation mode ($overlay): $detail")
                    failed++
                }
            }
        }
        return failed
    }

    override fun exportWifiNetworks(): String {
        cancelled.set(false)
        return try {
            if (cancelled.get()) return errorJson(ERR_CANCELLED)
            val (networks, skippedCount) = exportWifiViaService()
                ?: exportWifiFromStoreXml()
                ?: return errorJson("Unable to read saved Wi-Fi networks")

            val payload = WifiNetworksBackupPayload(
                sdkInt = Build.VERSION.SDK_INT,
                deviceModel = Build.MODEL.orEmpty(),
                networks = networks,
                skippedCount = skippedCount
            )
            JSONObject().apply {
                put("ok", true)
                put("payload", json.encodeToString(WifiNetworksBackupPayload.serializer(), payload))
            }.toString()
        } catch (t: Throwable) {
            Log.e(TAG, "exportWifiNetworks failed", t)
            errorJson(t.message ?: t.javaClass.simpleName)
        }
    }

    override fun importWifiNetworks(payloadJson: String): String {
        cancelled.set(false)
        return try {
            val payload = json.decodeFromString(WifiNetworksBackupPayload.serializer(), payloadJson)
            var restored = 0
            var skipped = 0
            var failed = 0
            val pendingNetworks = mutableListOf<Pair<WifiNetworkEntry, List<String>>>()

            for (network in payload.networks) {
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                if (network.ssid.isEmpty()) {
                    skipped++
                    continue
                }
                val cmd = buildWifiAddNetworkCommand(network)
                if (cmd == null) {
                    skipped++
                    continue
                }
                pendingNetworks.add(network to cmd)
            }

            for (chunk in pendingNetworks.chunked(BATCH_CHUNK_SIZE)) {
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                val results = runBatchedCommands(
                    commands = chunk.map { it.second },
                    timeoutSeconds = maxOf(30L, chunk.size * 5L)
                )
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                chunk.forEachIndexed { idx, (network, _) ->
                    val res = results[idx]
                    if (res != null && res.exitCode == 0 && !outputIndicatesWifiFailure(res.output, "")) {
                        restored++
                    } else {
                        val detail = res?.output?.trim().orEmpty().ifEmpty { "exit code ${res?.exitCode ?: -1}" }
                        Log.w(TAG, "Failed to restore Wi-Fi network '${network.ssid}': $detail")
                        failed++
                    }
                }
            }

            JSONObject().apply {
                put("ok", true)
                put("restoredCount", restored)
                put("skippedCount", skipped)
                put("failedCount", failed)
            }.toString()
        } catch (t: Throwable) {
            Log.e(TAG, "importWifiNetworks failed", t)
            errorJson(t.message ?: t.javaClass.simpleName)
        }
    }

    override fun setSmsWriteAccess(userId: Int, packageName: String, allowed: Boolean): String {
        val sanitized = packageName.trim()
        if (sanitized.isEmpty() || sanitized.any { it.isWhitespace() }) {
            return errorJson("Invalid package name")
        }
        return try {
            if (allowed) {
                // Best-effort grant READ_SMS so querying existing SMS for deduplication works
                // even on a fresh install; never revoked afterwards so Android won't kill the app.
                runProcess(
                    listOf("pm", "grant", "--user", userId.toString(), sanitized, "android.permission.READ_SMS")
                )
            }
            val mode = if (allowed) "allow" else "default"
            val proc = runProcess(
                listOf("cmd", "appops", "set", "--user", userId.toString(), sanitized, "WRITE_SMS", mode)
            )
            if (proc.exitCode != 0) {
                val detail = (proc.stderr.ifBlank { proc.stdout }).trim()
                Log.w(TAG, "Failed to set WRITE_SMS=$mode for '$sanitized': $detail")
                return errorJson(detail.ifEmpty { "exit code ${proc.exitCode}" })
            }
            JSONObject().apply {
                put("ok", true)
            }.toString()
        } catch (t: Throwable) {
            Log.e(TAG, "setSmsWriteAccess failed", t)
            errorJson(t.message ?: t.javaClass.simpleName)
        }
    }

    override fun allowRestrictedSettings(userId: Int, packageName: String): String {
        val sanitized = packageName.trim()
        if (sanitized.isEmpty() || sanitized.any { it.isWhitespace() }) {
            return errorJson("Invalid package name")
        }
        return try {
            val proc = runProcess(
                listOf("cmd", "appops", "set", "--user", userId.toString(), sanitized, "ACCESS_RESTRICTED_SETTINGS", "allow")
            )
            if (proc.exitCode != 0) {
                return errorJson((proc.stderr.ifBlank { proc.stdout }).trim().ifEmpty { "exit code ${proc.exitCode}" })
            }
            JSONObject().apply { put("ok", true) }.toString()
        } catch (t: Throwable) {
            Log.e(TAG, "allowRestrictedSettings failed", t)
            errorJson(t.message ?: t.javaClass.simpleName)
        }
    }

    override fun runCommand(command: String): String {
        val result = runProcess(listOf("sh", "-c", command))
        return JSONObject().apply {
            put("code", result.exitCode)
            put("out", result.stdout)
            put("err", result.stderr)
        }.toString()
    }

    override fun exportNetworkPolicies(requestJson: String): String {
        return try {
            val uidsArray = JSONObject(requestJson).optJSONArray("uids") ?: JSONArray()
            val netPolicyManager = getNetworkPolicyManagerService()
                ?: return errorJson("INetworkPolicyManager service unavailable")
            val getUidPolicy = netPolicyManager.javaClass.getMethod("getUidPolicy", Int::class.javaPrimitiveType)
            val constants = NetworkPolicyCodec.readDevicePolicyConstants()

            val policiesJson = JSONObject()
            for (i in 0 until uidsArray.length()) {
                val uid = uidsArray.optInt(i, -1)
                if (uid < 0) continue
                val policy = (getUidPolicy.invoke(netPolicyManager, uid) as? Int) ?: 0
                if (policy != 0) {
                    policiesJson.put(uid.toString(), JSONArray(NetworkPolicyCodec.encodePolicyMask(policy, constants)))
                }
            }

            JSONObject().apply {
                put("ok", true)
                put("policies", policiesJson)
            }.toString()
        } catch (t: Throwable) {
            val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
            Log.e(TAG, "exportNetworkPolicies failed", cause)
            errorJson(cause.message ?: cause.javaClass.simpleName)
        }
    }

    override fun importNetworkPolicy(payloadJson: String): String {
        return try {
            val req = JSONObject(payloadJson)
            val uid = req.optInt("uid", -1)
            if (uid < 0) return errorJson("Invalid UID")
            val flagsArray = req.optJSONArray("flags") ?: JSONArray()
            val flags = List(flagsArray.length()) { flagsArray.optString(it) }

            val decoded = NetworkPolicyCodec.decodePolicyFlags(flags, NetworkPolicyCodec.readDevicePolicyConstants())
            if (decoded.bitmask == 0 && decoded.unsupportedFlags.isNotEmpty()) {
                return JSONObject().apply {
                    put("ok", false)
                    put("unsupported", JSONArray(decoded.unsupportedFlags))
                }.toString()
            }

            val netPolicyManager = getNetworkPolicyManagerService()
                ?: return errorJson("INetworkPolicyManager service unavailable")
            val getUidPolicy = netPolicyManager.javaClass.getMethod("getUidPolicy", Int::class.javaPrimitiveType)
            val current = (getUidPolicy.invoke(netPolicyManager, uid) as? Int) ?: -1
            if (current != decoded.bitmask) {
                val setUidPolicy = netPolicyManager.javaClass.getMethod(
                    "setUidPolicy",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                )
                invokeSetUidPolicyWithRetry(setUidPolicy, netPolicyManager, uid, decoded.bitmask)
            }

            JSONObject().apply {
                put("ok", true)
                if (decoded.unsupportedFlags.isNotEmpty()) {
                    put("unsupported", JSONArray(decoded.unsupportedFlags))
                }
            }.toString()
        } catch (t: Throwable) {
            val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
            Log.e(TAG, "importNetworkPolicy failed", cause)
            errorJson(cause.message ?: cause.javaClass.simpleName)
        }
    }

    private fun invokeSetUidPolicyWithRetry(setUidPolicy: Method, service: Any, uid: Int, bitmask: Int) {
        var lastError: Throwable? = null
        for (attempt in 0 until 4) {
            try {
                setUidPolicy.invoke(service, uid, bitmask)
                return
            } catch (t: Throwable) {
                val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
                val isBroadcastRace = cause is IllegalStateException &&
                    cause.message?.contains("beginBroadcast") == true
                if (!isBroadcastRace || attempt == 3) throw cause
                lastError = cause
                Thread.sleep(150L * (attempt + 1))
            }
        }
        if (lastError != null) throw lastError
    }

    private fun getSystemServiceInterface(serviceName: String, stubClassName: String): Any? {
        val smClass = Class.forName("android.os.ServiceManager")
        val binder = smClass.getMethod("getService", String::class.java).invoke(null, serviceName) as? IBinder
            ?: return null
        val stubClass = Class.forName(stubClassName)
        return stubClass.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
    }

    private fun getNetworkPolicyManagerService(): Any? =
        getSystemServiceInterface("netpolicy", "android.net.INetworkPolicyManager\$Stub")

    // No cancellation reset here: a Stop may already be on its way. Each restore binds and then removes the Shizuku
    // service (unbindUserService with remove = true), so a cancellation never carries over to a later operation.
    override fun installPackage(createCommands: Array<String>, apks: Array<ParcelFileDescriptor>): String {
        var sessionId: String? = null
        var committed = false
        try {
            sessionId = createInstallSession(createCommands.toList(), "") { command ->
                runProcess(listOf("sh", "-c", command)).let { (it.exitCode == 0) to it.stdout.lines() }
            } ?: return errorJson("Failed to create install session")
            apks.forEachIndexed { index, apk ->
                val error = if (cancelled.get()) ERR_CANCELLED else writeInstallSplit(sessionId, index, apk)
                if (error != null || cancelled.get()) return errorJson(error ?: ERR_CANCELLED)
            }
            val commit = runProcess(listOf("pm", "install-commit", sessionId), timeoutSeconds = 300L)
            committed = commit.exitCode == 0 && commit.stdout.contains("Success")
            return if (committed) {
                JSONObject().apply { put("ok", true) }.toString()
            } else {
                errorJson(commit.stderr.ifBlank { commit.stdout }.trim())
            }
        } finally {
            // Also covers a commit that Stop prevented from running.
            if (sessionId != null && !committed) abandonInstallSession(sessionId)
            // Descriptors a split write did not consume would otherwise stay open after an early return.
            apks.forEach { runCatching { it.close() } }
        }
    }

    override fun installArchivedPackage(payloadJson: String): String {
        if (cancelled.get()) return errorJson(ERR_CANCELLED)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return errorJson("Installing archived packages requires Android 15 or newer")
        }
        return try {
            val req = json.decodeFromString(InstallArchivedPackagePayload.serializer(), payloadJson)
            val userId = req.userId
            val packageName = req.packageName.trim()
            val installerPackageName = req.installerPackageName.trim()
            val packageSource = req.packageSource ?: 0
            val versionCode = req.versionCode
            val archiveInfo = req.archiveInfo
            if (packageName.isEmpty()) return errorJson("Missing packageName")
            if (installerPackageName.isEmpty()) return errorJson("Missing installerPackageName")
            if (archiveInfo.apkContentsSigners.isEmpty()) {
                return errorJson("Missing signing certificates")
            }

            val certFactory = CertificateFactory.getInstance("X.509")
            val apkSigners = ArrayList<Signature>(archiveInfo.apkContentsSigners.size)
            val publicKeys = LinkedHashSet<java.security.PublicKey>(archiveInfo.apkContentsSigners.size)
            for (b64 in archiveInfo.apkContentsSigners) {
                val certBytes = Base64.decode(b64, Base64.DEFAULT)
                apkSigners.add(Signature(certBytes))
                val cert = certFactory.generateCertificate(ByteArrayInputStream(certBytes))
                publicKeys.add(cert.publicKey)
            }
            val history = archiveInfo.signingCertificateHistory.map { b64 ->
                Signature(Base64.decode(b64, Base64.DEFAULT))
            }
            val signingInfo = SigningInfo(
                archiveInfo.signingSchemeVersion,
                apkSigners,
                publicKeys,
                history.ifEmpty { null }
            )

            val activities = archiveInfo.launcherActivities.mapNotNull { activity ->
                ComponentName.unflattenFromString(activity.componentName)?.let { component ->
                    ArchivedActivityInfo(activity.label, component)
                }
            }
            val archivedPackageInfo = ArchivedPackageInfo(packageName, signingInfo, activities).apply {
                setVersionCode((versionCode and 0xFFFFFFFFL).toInt())
                setVersionCodeMajor((versionCode ushr 32).toInt())
                if (archiveInfo.targetSdkVersion > 0) {
                    setTargetSdkVersion(archiveInfo.targetSdkVersion)
                }
                archiveInfo.defaultToDeviceProtectedStorage?.let { setDefaultToDeviceProtectedStorage(it) }
                archiveInfo.requestLegacyExternalStorage?.let { setRequestLegacyExternalStorage(it) }
                archiveInfo.userDataFragile?.let { setUserDataFragile(it) }
            }

            val getParcel = ArchivedPackageInfo::class.java.getDeclaredMethod("getParcel").apply {
                isAccessible = true
            }
            val archivedParcel = getParcel.invoke(archivedPackageInfo)
                ?: return errorJson("Failed to build ArchivedPackageParcel")

            val sessionParams = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(packageName)
                setInstallerPackageName(installerPackageName)
                if (packageSource > 0) {
                    setPackageSource(packageSource)
                }
            }

            val ipm = getSystemServiceInterface("package", "android.content.pm.IPackageManager\$Stub")
                ?: return errorJson("IPackageManager unavailable")
            val packageInstaller = ipm.javaClass.getMethod("getPackageInstaller").invoke(ipm)
                ?: return errorJson("IPackageInstaller unavailable")

            val latch = CountDownLatch(1)
            val resultIntentRef = AtomicReference<Intent?>(null)
            val resultBinder = object : Binder() {
                override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                    if (code == FIRST_CALL_TRANSACTION) {
                        data.enforceInterface("android.content.IIntentSender")
                        data.readInt() // result code
                        val intent = if (data.readInt() != 0) Intent.CREATOR.createFromParcel(data) else null
                        resultIntentRef.set(intent)
                        latch.countDown()
                        return true
                    }
                    return super.onTransact(code, data, reply, flags)
                }
            }
            val intentSender = IntentSender::class.java
                .getConstructor(IBinder::class.java)
                .newInstance(resultBinder)
            val userHandle = UserHandle::class.java
                .getMethod("of", Int::class.javaPrimitiveType)
                .invoke(null, userId) as UserHandle

            val installArchivedMethod = packageInstaller.javaClass.getMethod(
                "installPackageArchived",
                archivedParcel.javaClass,
                PackageInstaller.SessionParams::class.java,
                IntentSender::class.java,
                String::class.java,
                UserHandle::class.java
            )
            if (cancelled.get()) return errorJson(ERR_CANCELLED)
            installArchivedMethod.invoke(
                packageInstaller,
                archivedParcel,
                sessionParams,
                intentSender,
                installerPackageName,
                userHandle
            )

            val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            while (!latch.await(250, TimeUnit.MILLISECONDS)) {
                if (cancelled.get()) return errorJson(ERR_CANCELLED)
                if (System.nanoTime() >= deadlineNanos) {
                    return errorJson("Timed out waiting for archived install result")
                }
            }
            val resultIntent = resultIntentRef.get()
                ?: return errorJson("Archived install returned no status")
            val status = resultIntent.getIntExtra(
                PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE
            )
            if (status == PackageInstaller.STATUS_SUCCESS) {
                JSONObject().apply { put("ok", true) }.toString()
            } else {
                val message = resultIntent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?.trim()
                    .orEmpty()
                errorJson(message.ifBlank { "Archived install failed with status $status" })
            }
        } catch (t: Throwable) {
            val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
            Log.e(TAG, "installArchivedPackage failed", cause)
            errorJson(cause.message ?: cause.javaClass.simpleName)
        }
    }

    /** Runs even after Stop: runProcess refuses to run once cancelled, but a staged session must not be left behind. */
    private fun abandonInstallSession(sessionId: String) {
        runCatching { ProcessBuilder("pm", "install-abandon", sessionId).start().waitFor(15, TimeUnit.SECONDS) }
    }

    private fun writeInstallSplit(sessionId: String, index: Int, apk: ParcelFileDescriptor): String? = try {
        val process = ProcessBuilder("pm", "install-write", "-S", apk.statSize.toString(), sessionId, "$index.apk", "-")
            .redirectErrorStream(true)
            .start()
        activeProcess.set(process)
        if (cancelled.get()) process.destroyForcibly()
        process.outputStream.use { output -> ParcelFileDescriptor.AutoCloseInputStream(apk).use { it.copyTo(output) } }
        val output = process.inputStream.bufferedReader().readText()
        if (process.waitFor() == 0) null else output.trim().ifEmpty { "pm install-write failed" }
    } catch (t: Throwable) {
        t.message ?: t.javaClass.simpleName
    } finally {
        activeProcess.set(null)
    }

    @Suppress("DEPRECATION")
    private fun exportWifiViaService(): Pair<List<WifiNetworkEntry>, Int>? {
        return runCatching {
            val wifiManager = getSystemServiceInterface("wifi", "android.net.wifi.IWifiManager\$Stub")
                ?: return null

            val callingPackage = if (android.os.Process.myUid() == 2000) "com.android.shell" else "android"
            val parceledList = invokeGetPrivilegedConfiguredNetworks(wifiManager, callingPackage)
                ?: return null

            val listMethod = parceledList.javaClass.getMethod("getList")
            @Suppress("UNCHECKED_CAST")
            val configs = listMethod.invoke(parceledList) as? List<WifiConfiguration> ?: emptyList()

            val networks = mutableListOf<WifiNetworkEntry>()
            var skipped = 0
            // Android 12+ lists a saved network once per security type (e.g. WPA2 plus its WPA3
            // auto-upgrade) under one networkId; the first copy carries the saved type. Entries without a valid
            // id (-1, the hidden INVALID_NETWORK_ID) each get a unique key, so they are never collapsed.
            for (config in configs.distinctBy { it.networkId.takeIf { id -> id >= 0 } ?: Any() }) {
                val entry = wifiConfigToEntry(config)
                if (entry != null) {
                    networks.add(entry)
                } else {
                    skipped++
                }
            }
            networks to skipped
        }.onFailure { e ->
            Log.w(TAG, "IWifiManager.getPrivilegedConfiguredNetworks failed: ${e.message}")
        }.getOrNull()
    }

    private fun invokeGetPrivilegedConfiguredNetworks(wifiManager: Any, callingPackage: String): Any? {
        val methods = wifiManager.javaClass.methods.filter { it.name == "getPrivilegedConfiguredNetworks" }
        val extras = Bundle().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val key = runCatching {
                    WifiManager::class.java.getField("EXTRA_PARAM_KEY_ATTRIBUTION_SOURCE").get(null) as? String
                }.getOrNull() ?: "EXTRA_PARAM_KEY_ATTRIBUTION_SOURCE"
                val attributionSource = AttributionSource.Builder(android.os.Process.myUid())
                    .setPackageName(callingPackage)
                    .build()
                putParcelable(key, attributionSource)
            }
        }
        for (method in methods) {
            val params = method.parameterTypes
            val result = runCatching {
                when (params.size) {
                    2 -> method.invoke(wifiManager, callingPackage, null)
                    3 -> {
                        val third = if (params[2] == Bundle::class.java) extras else null
                        method.invoke(wifiManager, callingPackage, null, third)
                    }
                    else -> null
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun wifiConfigToEntry(config: WifiConfiguration): WifiNetworkEntry? {
        val rawSsid = config.SSID ?: return null
        val ssid = unquoteWifiValue(rawSsid)
        if (ssid.isEmpty()) return null

        val keyMgmt = config.allowedKeyManagement
        // KeyMgmt constants: NONE=0, WPA_PSK=1, WPA_EAP=2, IEEE8021X=3, WPA2_PSK=4, SAE=8, OWE=9
        val isEnterprise = keyMgmt.get(2) || keyMgmt.get(3)
        if (isEnterprise) return null

        val psk = config.preSharedKey?.let { unquoteWifiValue(it) }?.takeIf { it.isNotEmpty() && it != "*" }
        val securityType = when {
            keyMgmt.get(8) -> "wpa3"
            keyMgmt.get(1) || keyMgmt.get(4) -> "wpa2"
            keyMgmt.get(9) -> "owe"
            keyMgmt.get(0) -> {
                val wepKey = config.wepKeys?.firstOrNull()?.let { unquoteWifiValue(it) }
                if (!wepKey.isNullOrEmpty() && wepKey != "*") "wep" else "open"
            }
            else -> return null
        }

        val secret = when (securityType) {
            "wpa2", "wpa3" -> psk ?: return null
            "wep" -> config.wepKeys?.firstOrNull()?.let { unquoteWifiValue(it) }?.takeIf { it.isNotEmpty() && it != "*" } ?: return null
            else -> null
        }

        val metered = runCatching {
            val field = WifiConfiguration::class.java.getField("meteredOverride")
            field.getInt(config) == 1
        }.getOrDefault(false)

        val autoJoin = runCatching {
            val field = WifiConfiguration::class.java.getField("allowAutojoin")
            field.getBoolean(config)
        }.getOrDefault(true)

        val shared = runCatching {
            val field = WifiConfiguration::class.java.getField("shared")
            field.getBoolean(config)
        }.getOrDefault(true)

        val macRand = runCatching {
            val field = WifiConfiguration::class.java.getField("macRandomizationSetting")
            when (field.getInt(config)) {
                0 -> "none"
                1 -> "persistent"
                2 -> "non_persistent"
                3 -> "auto"
                else -> null
            }
        }.getOrNull()

        return WifiNetworkEntry(
            ssid = ssid,
            securityType = securityType,
            preSharedKey = secret,
            hiddenSsid = config.hiddenSSID,
            metered = metered,
            autoJoin = autoJoin,
            shared = shared,
            macRandomization = macRand
        )
    }

    private fun exportWifiFromStoreXml(): Pair<List<WifiNetworkEntry>, Int>? {
        val userId = android.os.Binder.getCallingUid() / 100_000
        val sharedStore = listOf(
            File("/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml"),
            File("/data/misc/wifi/WifiConfigStore.xml")
        ).firstOrNull { it.isFile && it.canRead() }
        val userStore = listOf(
            File("/data/misc_ce/$userId/apexdata/com.android.wifi/WifiConfigStore.xml"),
            File("/data/misc_ce/$userId/wifi/WifiConfigStore.xml")
        ).firstOrNull { it.isFile && it.canRead() }

        if (sharedStore == null && userStore == null) return null

        val merged = linkedMapOf<Triple<String, String, Boolean>, WifiNetworkEntry>()
        var totalSkipped = 0
        sharedStore?.let { file ->
            val (nets, skipped) = parseWifiConfigStoreXml(file.readText(), defaultShared = true)
            totalSkipped += skipped
            nets.forEach { merged[Triple(it.ssid, it.securityType, it.shared)] = it }
        }
        userStore?.let { file ->
            val (nets, skipped) = parseWifiConfigStoreXml(file.readText(), defaultShared = false)
            totalSkipped += skipped
            nets.forEach { merged[Triple(it.ssid, it.securityType, it.shared)] = it }
        }
        return merged.values.toList() to totalSkipped
    }

    private fun errorJson(message: String): String =
        JSONObject().apply {
            put("ok", false)
            put("error", message)
        }.toString()

    private data class PendingSettingWrite(
        val namespace: SettingsNamespace,
        val wireNamespace: String,
        val key: String,
        val value: String,
        val argv: List<String>
    )

    internal data class ProcessResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String
    )

    private fun runBatchedCommands(
        commands: List<List<String>>,
        timeoutSeconds: Long
    ): Map<Int, BatchedCommandResult> = runBatchedCommandsLoop(
        commands = commands,
        isCancelled = { cancelled.get() },
        runBatch = { remaining, sentinel ->
            val script = buildBatchedShellScript(remaining, sentinel)
            runProcess(listOf("sh"), timeoutSeconds = timeoutSeconds, stdin = script)
        }
    )

    internal fun runProcess(
        command: List<String>,
        timeoutSeconds: Long = 15L,
        stdin: String? = null
    ): ProcessResult {
        var process: Process? = null
        return try {
            val started = ProcessBuilder(command).start()
            process = started
            activeProcess.set(started)
            if (cancelled.get()) {
                terminateProcess(started)
                return ProcessResult(-1, "", ERR_CANCELLED)
            }
            val stdout = StringBuilder()
            val stderr = StringBuilder()
            // Stop destroys the process, which makes these reads throw; an uncaught throw would kill the bridge process.
            val outThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(started.inputStream)).use { reader ->
                        reader.forEachLine { line -> stdout.appendLine(line) }
                    }
                }
            }
            val errThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(started.errorStream)).use { reader ->
                        reader.forEachLine { line -> stderr.appendLine(line) }
                    }
                }
            }
            val inThread = if (stdin != null) {
                Thread {
                    runCatching {
                        started.outputStream.use { out ->
                            out.write(stdin.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }
                }
            } else {
                null
            }
            outThread.start()
            errThread.start()
            inThread?.start()
            val finished = started.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                terminateProcess(started)
                inThread?.join(500)
                outThread.join(500)
                errThread.join(500)
                return ProcessResult(-1, stdout.toString(), "Command timed out: ${command.firstOrNull()}")
            }
            inThread?.join(1000)
            outThread.join(1000)
            errThread.join(1000)
            ProcessResult(started.exitValue(), stdout.toString(), stderr.toString())
        } catch (t: Throwable) {
            ProcessResult(-1, "", t.message ?: t.javaClass.simpleName)
        } finally {
            if (process != null) {
                activeProcess.compareAndSet(process, null)
            }
        }
    }

    private fun terminateProcess(proc: Process) {
        runCatching { proc.destroy() }
        if (proc.isAlive) {
            runCatching { proc.waitFor(100, TimeUnit.MILLISECONDS) }
        }
        if (proc.isAlive) {
            runCatching { proc.destroyForcibly() }
        }
    }

    internal data class BatchedCommandResult(
        val exitCode: Int,
        val output: String
    )

    internal enum class ValidationResult {
        VALID,
        REJECTED,
        ERROR
    }

    companion object {
        private const val TAG = "PrivilegedBridge"
        private const val BATCH_CHUNK_SIZE = 64
        const val ERR_CANCELLED = "Operation cancelled"

        private val VALID_MAC_RANDOMIZATION = setOf("auto", "none", "persistent", "non_persistent")

        private val WIFI_NETWORK_BLOCK_REGEX = Regex("<WifiConfiguration>(.*?)</WifiConfiguration>", RegexOption.DOT_MATCHES_ALL)
        private val WIFI_STRING_TAG_REGEX = Regex("<string name=\"([^\"]+)\">(.*?)</string>")
        private val WIFI_BOOL_TAG_REGEX = Regex("<boolean name=\"([^\"]+)\" value=\"(true|false)\"\\s*/>")
        private val WIFI_INT_TAG_REGEX = Regex("<int name=\"([^\"]+)\" value=\"(-?\\d+)\"\\s*/>")
        private val WIFI_BYTE_ARRAY_TAG_REGEX = Regex("<byte-array name=\"([^\"]+)\"[^>]*>([0-9a-fA-F]*)</byte-array>")
        private val WIFI_WEP_ARRAY_REGEX = Regex("<string-array name=\"WEPKeys\"[^>]*>(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL)
        private val WIFI_ITEM_VALUE_REGEX = Regex("<item\\s+value=\"([^\"]*)\"\\s*/>")

        internal fun runBatchedCommandsLoop(
            commands: List<List<String>>,
            isCancelled: () -> Boolean,
            runBatch: (List<List<String>>, String) -> ProcessResult
        ): Map<Int, BatchedCommandResult> {
            if (commands.isEmpty()) return emptyMap()
            val aggregated = HashMap<Int, BatchedCommandResult>(commands.size)
            var offset = 0
            while (offset < commands.size && !isCancelled()) {
                val remaining = commands.subList(offset, commands.size)
                val sentinel = "__RESTOID_BATCH_${UUID.randomUUID().toString().replace("-", "")}__"
                val proc = runBatch(remaining, sentinel)
                val partial = parseBatchedShellOutput(proc.stdout, remaining.size, sentinel)
                for ((localIdx, res) in partial) {
                    aggregated[offset + localIdx] = res
                }
                if (partial.size == remaining.size || isCancelled()) {
                    break
                }
                val firstMissing = (0 until remaining.size).firstOrNull { it !in partial } ?: break
                aggregated[offset + firstMissing] = BatchedCommandResult(
                    exitCode = -1,
                    output = proc.stderr.trim().ifEmpty { "Command timed out or exited abnormally" }
                )
                offset += firstMissing + 1
            }
            return aggregated
        }

        internal fun buildBatchedShellScript(
            commands: List<List<String>>,
            sentinel: String
        ): String = buildString(commands.size * 128) {
            append("_child_pid=''\n")
            append("trap '[ -n \"\$_child_pid\" ] && kill -TERM \"\$_child_pid\" 2>/dev/null; exit 143' TERM INT\n")
            commands.forEachIndexed { index, argv ->
                append("echo ").append(shellQuote("$sentinel:BEGIN:$index")).append('\n')
                append(argv.joinToString(" ") { shellQuote(it) }).append(" </dev/null 2>&1 &\n")
                append("_child_pid=\$!\n")
                append("wait \"\$_child_pid\"\n")
                append("_rc=\$?\n")
                append("_child_pid=''\n")
                append("echo ''\n")
                append("echo ").append(shellQuote("$sentinel:END:$index:")).append("\"\$_rc\"\n")
            }
        }

        internal fun parseBatchedShellOutput(
            stdout: String,
            commandCount: Int,
            sentinel: String
        ): Map<Int, BatchedCommandResult> {
            val beginPrefix = "$sentinel:BEGIN:"
            val endPrefix = "$sentinel:END:"
            val results = HashMap<Int, BatchedCommandResult>(commandCount)
            var activeIndex: Int? = null
            val buffer = StringBuilder()

            for (rawLine in stdout.lineSequence()) {
                val line = rawLine.trimEnd('\r')
                if (line.startsWith(beginPrefix)) {
                    val idx = line.removePrefix(beginPrefix).toIntOrNull()
                    if (idx != null && idx in 0 until commandCount) {
                        activeIndex = idx
                        buffer.setLength(0)
                        continue
                    }
                }
                if (activeIndex != null && line.startsWith(endPrefix)) {
                    val suffix = line.removePrefix(endPrefix)
                    val colon = suffix.indexOf(':')
                    if (colon > 0) {
                        val idx = suffix.substring(0, colon).toIntOrNull()
                        val rc = suffix.substring(colon + 1).toIntOrNull()
                        if (idx == activeIndex && rc != null) {
                            results[idx] = BatchedCommandResult(
                                exitCode = rc,
                                output = buffer.toString().trim()
                            )
                            activeIndex = null
                            buffer.setLength(0)
                            continue
                        }
                    }
                }
                if (activeIndex != null) {
                    if (buffer.isNotEmpty()) buffer.append('\n')
                    buffer.append(line)
                }
            }
            return results
        }

        private val SIDE_EFFECT_KEYS = setOf(
            SettingsNamespace.SECURE to "ui_night_mode",
            SettingsNamespace.SECURE to "ui_night_mode_custom_type",
            SettingsNamespace.SECURE to "navigation_mode"
        )

        internal fun resolveNightModeArg(
            nightMode: String,
            customType: String?,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): String? = when (nightMode) {
            "2" -> "yes"
            "1" -> "no"
            "0" -> "auto"
            "3" -> if (sdkInt < Build.VERSION_CODES.TIRAMISU) {
                "custom"
            } else {
                when (customType) {
                    "1" -> "custom_bedtime"
                    "0", null -> "custom_schedule"
                    else -> null
                }
            }
            else -> null
        }

        private fun isPublicType(type: Class<*>): Boolean {
            var current: Class<*>? = type
            while (current != null) {
                if (!Modifier.isPublic(current.modifiers)) return false
                current = current.declaringClass
            }
            return true
        }

        // ROM validators are often package-private or anonymous; invoke through their public Validator interface.
        internal fun resolveValidateMethod(validatorClass: Class<*>): Method? =
            generateSequence(validatorClass) { it.superclass }
                .flatMap { it.interfaces.asSequence() }
                .filter { isPublicType(it) }
                .firstNotNullOfOrNull { runCatching { it.getMethod("validate", String::class.java) }.getOrNull() }

        internal fun validateSettingValue(validator: Any?, value: String): ValidationResult {
            if (validator == null) return ValidationResult.REJECTED
            return try {
                val method = resolveValidateMethod(validator.javaClass)
                    ?: throw IllegalAccessException("No public validate(String) method on ${validator.javaClass.name}")
                if ((method.invoke(validator, value) as? Boolean) == true) {
                    ValidationResult.VALID
                } else {
                    ValidationResult.REJECTED
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Validator invocation failed (${validator.javaClass.name}): ${t.message}")
                ValidationResult.ERROR
            }
        }

        internal fun buildSettingsListCommand(ns: SettingsNamespace, userId: Int): List<String> =
            if (ns.isLineage) {
                listOf("settings", "--lineage", "--user", userId.toString(), "list", ns.cliNamespace)
            } else {
                listOf("settings", "--user", userId.toString(), "list", ns.cliNamespace)
            }

        internal fun buildSettingsPutCommand(ns: SettingsNamespace, userId: Int, key: String, value: String): List<String> =
            if (ns.isLineage) {
                listOf("settings", "--lineage", "--user", userId.toString(), "put", ns.cliNamespace, key, value)
            } else {
                listOf("settings", "--user", userId.toString(), "put", ns.cliNamespace, key, value)
            }

        private val SETTINGS_KEY_REGEX = Regex("^[A-Za-z0-9_.:-]+$")

        internal fun parseSettingsListOutput(output: String): Map<String, String> {
            val result = linkedMapOf<String, String>()
            var currentKey: String? = null
            var currentValue: StringBuilder? = null

            fun flush() {
                val k = currentKey ?: return
                val v = currentValue?.toString().orEmpty()
                if (v != "null") {
                    result[k] = v
                }
                currentKey = null
                currentValue = null
            }

            val normalized = output.removeSuffix("\n").removeSuffix("\r")
            for (rawLine in normalized.lineSequence()) {
                val line = rawLine.trimEnd('\r')
                val eq = line.indexOf('=')
                val candidateKey = if (eq > 0) line.substring(0, eq) else null
                if (candidateKey != null && SETTINGS_KEY_REGEX.matches(candidateKey)) {
                    flush()
                    currentKey = candidateKey
                    currentValue = StringBuilder(line.substring(eq + 1))
                } else if (currentValue != null) {
                    currentValue!!.append('\n').append(line)
                }
            }
            flush()
            return result
        }

        internal fun unquoteWifiValue(value: String): String {
            val trimmed = value.trim()
            return if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                trimmed.substring(1, trimmed.length - 1)
            } else {
                trimmed
            }
        }

        internal fun buildWifiAddNetworkCommand(network: WifiNetworkEntry): List<String>? {
            val cmd = mutableListOf("cmd", "wifi", "add-network", network.ssid, network.securityType)
            when (network.securityType) {
                "open", "owe" -> Unit
                "wpa2", "wpa3", "wep" -> {
                    val psk = network.preSharedKey?.takeIf { it.isNotEmpty() } ?: return null
                    cmd.add(psk)
                }
                else -> return null
            }
            if (network.metered) cmd.add("-m")
            if (!network.autoJoin) cmd.add("-d")
            if (network.hiddenSsid) cmd.add("-h")
            if (!network.shared) cmd.add("-p")
            network.macRandomization?.takeIf { it in VALID_MAC_RANDOMIZATION }?.let {
                cmd.add("-r")
                cmd.add(it)
            }
            return cmd
        }

        internal fun outputIndicatesWifiFailure(stdout: String, stderr: String): Boolean {
            val combined = "$stdout\n$stderr"
            return combined.contains("Save failed", ignoreCase = true) ||
                combined.contains("Failed", ignoreCase = true) ||
                combined.contains("Error", ignoreCase = true) ||
                combined.contains("Invalid", ignoreCase = true) ||
                combined.contains("Exception", ignoreCase = true)
        }

        internal fun parseWifiConfigStoreXml(
            xml: String,
            defaultShared: Boolean = true
        ): Pair<List<WifiNetworkEntry>, Int> {
            val networks = mutableListOf<WifiNetworkEntry>()
            var skipped = 0

            for (match in WIFI_NETWORK_BLOCK_REGEX.findAll(xml)) {
                val block = match.groupValues[1]
                val strings = WIFI_STRING_TAG_REGEX.findAll(block).associate { it.groupValues[1] to decodeXmlEntities(it.groupValues[2]) }
                val bools = WIFI_BOOL_TAG_REGEX.findAll(block).associate { it.groupValues[1] to (it.groupValues[2] == "true") }
                val ints = WIFI_INT_TAG_REGEX.findAll(block).associate { it.groupValues[1] to it.groupValues[2].toInt() }
                val bytes = WIFI_BYTE_ARRAY_TAG_REGEX.findAll(block).associate { it.groupValues[1] to it.groupValues[2] }

                val rawSsid = strings["SSID"] ?: continue
                val ssid = unquoteWifiValue(rawSsid)
                if (ssid.isEmpty()) continue

                val keyMgmtHex = bytes["AllowedKeyMgmt"].orEmpty()
                val keyMgmtBits = parseBitSetHex(keyMgmtHex)
                // Enterprise (WPA_EAP=2, IEEE8021X=3)
                if (2 in keyMgmtBits || 3 in keyMgmtBits) {
                    skipped++
                    continue
                }

                val wepKeys = WIFI_WEP_ARRAY_REGEX.find(block)?.groupValues?.get(1)?.let { arrayBody ->
                    WIFI_ITEM_VALUE_REGEX.findAll(arrayBody)
                        .map { decodeXmlEntities(it.groupValues[1]) }
                        .toList()
                }.orEmpty()
                val wepTxIndex = ints["WEPTxKeyIndex"] ?: 0
                val activeWepKey = wepKeys.getOrNull(wepTxIndex)
                    ?.let { unquoteWifiValue(it) }
                    ?.takeIf { it.isNotEmpty() && it != "*" }
                    ?: wepKeys.firstNotNullOfOrNull { unquoteWifiValue(it).takeIf { k -> k.isNotEmpty() && k != "*" } }
                val hasWepMarker = activeWepKey != null || wepKeys.any { it.isNotEmpty() }

                val psk = strings["PreSharedKey"]?.let { unquoteWifiValue(it) }?.takeIf { it.isNotEmpty() }
                val securityType = when {
                    8 in keyMgmtBits -> "wpa3"
                    1 in keyMgmtBits || 4 in keyMgmtBits -> "wpa2"
                    9 in keyMgmtBits -> "owe"
                    0 in keyMgmtBits && hasWepMarker -> "wep"
                    0 in keyMgmtBits -> "open"
                    else -> {
                        skipped++
                        continue
                    }
                }
                val secret = when (securityType) {
                    "wpa2", "wpa3" -> psk ?: run {
                        skipped++
                        continue
                    }
                    "wep" -> activeWepKey ?: run {
                        skipped++
                        continue
                    }
                    else -> null
                }

                val macRand = when (ints["MacRandomizationSetting"]) {
                    0 -> "none"
                    1 -> "persistent"
                    2 -> "non_persistent"
                    3 -> "auto"
                    else -> null
                }

                networks.add(
                    WifiNetworkEntry(
                        ssid = ssid,
                        securityType = securityType,
                        preSharedKey = secret,
                        hiddenSsid = bools["HiddenSSID"] ?: false,
                        metered = ints["MeteredOverride"] == 1,
                        autoJoin = bools["AutoJoinEnabled"] ?: true,
                        shared = bools["Shared"] ?: defaultShared,
                        macRandomization = macRand
                    )
                )
            }
            return networks to skipped
        }

        private fun parseBitSetHex(hex: String): Set<Int> {
            if (hex.length < 2) return emptySet()
            val bits = mutableSetOf<Int>()
            for (byteIdx in 0 until hex.length / 2) {
                val byteVal = hex.substring(byteIdx * 2, byteIdx * 2 + 2).toIntOrNull(16) ?: continue
                for (bit in 0 until 8) {
                    if ((byteVal and (1 shl bit)) != 0) {
                        bits.add(byteIdx * 8 + bit)
                    }
                }
            }
            return bits
        }

        private fun decodeXmlEntities(value: String): String = value
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }
}

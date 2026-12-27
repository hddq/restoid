package io.github.hddq.restoid.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.content.pm.ResolveInfo
import android.content.pm.SigningInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.util.Base64
import io.github.hddq.restoid.model.AppArchiveMetadata
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.ArchivedActivityMetadata
import io.github.hddq.restoid.util.LenientJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * A repository for fetching information about installed applications.
 * It uses a two-layer cache: an in-memory cache for speed and a persistent
 * lightweight metadata JSON cache paired with per-package PNG files under `cacheDir/app_icons/`.
 */
class AppInfoRepository(private val context: Context) {

    // Hot cache: In-memory for fully inflated AppInfo objects with Drawables.
    private val appInfoCache = mutableMapOf<String, AppInfo>()
    // Warm cache: In-memory representation of the lightweight metadata JSON on disk.
    private val diskCache = mutableMapOf<String, CachedAppInfo>()

    private val cacheFile = File(context.filesDir, APP_INFO_CACHE_FILE)
    private val iconCacheDir = File(context.cacheDir, APP_ICONS_CACHE_DIR)
    private val cacheMutex = Mutex()
    private var isDiskCacheLoaded = false
    private val dangerousPermissionCache = ConcurrentHashMap<String, Boolean>()

    private suspend fun ensureDiskCacheLoaded() = cacheMutex.withLock {
        if (isDiskCacheLoaded) return@withLock
        isDiskCacheLoaded = true
        cleanupLegacyAppInfoCache(context.filesDir)
        if (!cacheFile.exists()) return@withLock
        try {
            val content = cacheFile.readText()
            if (content.isNotBlank()) {
                val cachedItems = LenientJson.decodeFromString<Map<String, CachedAppInfo>>(content)
                diskCache.putAll(cachedItems)
            }
        } catch (_: Exception) {
            // Error reading or parsing cache, it might be corrupted or empty.
            cacheFile.delete()
        }
    }

    private suspend fun saveCacheToDisk() = cacheMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val content = LenientJson.encodeToString(diskCache)
                val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                tmp.writeText(content)
                if (!tmp.renameTo(cacheFile)) {
                    cacheFile.writeText(content)
                    tmp.delete()
                }
            } catch (_: Exception) {
                // Handle serialization/write error.
            }
        }
    }

    /**
     * Fetches AppInfo for a list of package names, utilizing caching.
     * When [includeIcons] is false (e.g. during backup preparation), skips loading/decoding app
     * icons and launcher queries, returning a lightweight placeholder drawable without polluting
     * the UI caches.
     */
    suspend fun getAppInfoForPackages(
        packageNames: List<String>,
        launchablePackages: Set<String>? = null,
        includeIcons: Boolean = true
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        if (packageNames.isEmpty()) return@withContext emptyList()
        val pm = context.packageManager
        val resolvedLaunchablePackages = if (includeIcons) {
            launchablePackages ?: getLaunchablePackageNames()
        } else {
            launchablePackages
        }

        val foundPackages = ArrayList<PackageInfo>(packageNames.size)
        val missingPackageNames = mutableListOf<String>()
        if (packageNames.size > BULK_PACKAGE_INFO_THRESHOLD) {
            val installedByName = runCatching {
                pm.getInstalledPackagesCompat(includeArchived = true).associateBy { it.packageName }
            }.getOrNull()
            if (installedByName != null) {
                for (packageName in packageNames) {
                    val pkgInfo = installedByName[packageName]
                    if (pkgInfo != null) {
                        foundPackages.add(pkgInfo)
                    } else {
                        missingPackageNames.add(packageName)
                    }
                }
            } else {
                resolvePackageInfosIndividually(pm, packageNames, foundPackages, missingPackageNames)
            }
        } else {
            resolvePackageInfosIndividually(pm, packageNames, foundPackages, missingPackageNames)
        }

        resolveAppInfoBatch(
            packages = foundPackages,
            missingPackageNames = missingPackageNames,
            launchablePackages = resolvedLaunchablePackages,
            includeIcons = includeIcons
        )
    }

    private fun resolvePackageInfosIndividually(
        pm: PackageManager,
        packageNames: List<String>,
        foundPackages: MutableList<PackageInfo>,
        missingPackageNames: MutableList<String>
    ) {
        for (packageName in packageNames) {
            try {
                foundPackages.add(pm.getPackageInfoCompat(packageName, includeArchived = true))
            } catch (_: PackageManager.NameNotFoundException) {
                missingPackageNames.add(packageName)
            }
        }
    }

    /**
     * Gets all user-installed applications, leveraging the cache.
     * Uses a single bulk [PackageManager.getInstalledPackages] IPC instead of N+1 per-package calls.
     */
    suspend fun getInstalledUserApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val userPackages = pm.getInstalledPackagesCompat(includeArchived = true)
            .filter { pkg ->
                val app = pkg.applicationInfo ?: return@filter false
                (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0 &&
                    pkg.packageName != context.packageName // Exclude self
            }
        val launchablePackages = getLaunchablePackageNames()
        resolveAppInfoBatch(
            packages = userPackages,
            missingPackageNames = emptyList(),
            launchablePackages = launchablePackages,
            includeIcons = true
        ).sortedBy { it.name.lowercase() }
    }

    /**
     * Gets installed system applications, leveraging the cache.
     * When [launchableOnly] is true, only system apps with a launcher activity (plus any
     * [includePackageNames]) are returned.
     */
    suspend fun getInstalledSystemApps(
        launchableOnly: Boolean = true,
        includePackageNames: Set<String> = emptySet()
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val launchablePackages = getLaunchablePackageNames()
        val systemPackages = pm.getInstalledPackagesCompat(includeArchived = false)
            .filter { pkg ->
                val app = pkg.applicationInfo ?: return@filter false
                (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    pkg.packageName != context.packageName &&
                    (!launchableOnly || pkg.packageName in launchablePackages || pkg.packageName in includePackageNames)
            }
        resolveAppInfoBatch(
            packages = systemPackages,
            missingPackageNames = emptyList(),
            launchablePackages = launchablePackages,
            includeIcons = true
        ).sortedBy { it.name.lowercase() }
    }

    /** Package names of user-installed applications (including archived apps on Android 15+), without loading their info. */
    fun getInstalledUserPackageNames(): List<String> {
        val pm = context.packageManager
        return pm.getInstalledApplicationsCompat(includeArchived = true)
            .filter { app ->
                (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0 &&
                    app.packageName != context.packageName // Exclude self
            }
            .map { it.packageName }
    }

    /** Package names of installed system applications, without loading their info. */
    fun getInstalledSystemPackageNames(
        launchableOnly: Boolean = false,
        includePackageNames: Set<String> = emptySet(),
        launchablePackages: Set<String>? = null
    ): List<String> {
        val pm = context.packageManager
        val installedApps = pm.getInstalledApplicationsCompat(includeArchived = false)
        val resolvedLaunchable = if (launchableOnly) {
            launchablePackages ?: getLaunchablePackageNames()
        } else {
            null
        }
        return installedApps
            .filter { app ->
                (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    app.packageName != context.packageName &&
                    (!launchableOnly || app.packageName in resolvedLaunchable!! || app.packageName in includePackageNames)
            }
            .map { it.packageName }
    }

    private fun getLaunchablePackageNames(): Set<String> {
        val pm = context.packageManager
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            // Home launchers (e.g. com.android.launcher3, POCO Launcher) expose CATEGORY_HOME instead of CATEGORY_LAUNCHER.
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        )
        return buildSet {
            intents.forEach { intent ->
                pm.queryIntentActivitiesCompat(intent)
                    .mapNotNullTo(this) { it.activityInfo?.packageName }
            }
        }
    }

    /**
     * Resolves a batch of [PackageInfo]s against the hot and warm caches with a single
     * [cacheMutex] snapshot before the loop and a single commit afterward.
     */
    private suspend fun resolveAppInfoBatch(
        packages: List<PackageInfo>,
        missingPackageNames: List<String>,
        launchablePackages: Set<String>?,
        includeIcons: Boolean
    ): List<AppInfo> {
        if (includeIcons) {
            ensureDiskCacheLoaded()
        }
        val pm = context.packageManager
        val (hotSnapshot, warmSnapshot) = cacheMutex.withLock {
            HashMap(appInfoCache) to HashMap(diskCache)
        }

        val hotUpdates = mutableMapOf<String, AppInfo>()
        val warmUpdates = mutableMapOf<String, CachedAppInfo>()
        val stagedIcons = mutableMapOf<String, File>()
        val removedPackages = mutableSetOf<String>()

        for (missingPkg in missingPackageNames) {
            if (missingPkg in hotSnapshot || missingPkg in warmSnapshot) {
                removedPackages.add(missingPkg)
            }
            deleteCachedAppIcon(iconCacheDir, missingPkg)
        }

        val results = ArrayList<AppInfo>(packages.size)
        for (currentPackageInfo in packages) {
            val packageName = currentPackageInfo.packageName
            val currentVersionCode = currentPackageInfo.longVersionCode
            val currentAppInfo = currentPackageInfo.applicationInfo
            val currentSourceDir = currentAppInfo?.sourceDir?.takeIf { it.isNotEmpty() }
            val currentFirstInstallTime = currentPackageInfo.firstInstallTime
            val currentIsSystemApp = ((currentAppInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0
            val currentIsLaunchable = launchablePackages?.contains(packageName)
            val currentIsArchived = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                currentAppInfo?.isArchived == true
            } else {
                false
            }

            // 1. Check hot in-memory cache.
            val hotCached = hotUpdates[packageName] ?: hotSnapshot[packageName]
            if (
                hotCached != null &&
                hotCached.versionCode == currentVersionCode &&
                hotCached.firstInstallTime == currentFirstInstallTime &&
                hotCached.isArchived == currentIsArchived &&
                matchesCachedApkState(hotCached.apkPaths, currentSourceDir)
            ) {
                val resolvedLaunchable = currentIsLaunchable ?: hotCached.isLaunchable
                val resolved = if (
                    hotCached.isSystemApp != currentIsSystemApp ||
                    hotCached.isLaunchable != resolvedLaunchable
                ) {
                    hotCached.copy(isSystemApp = currentIsSystemApp, isLaunchable = resolvedLaunchable)
                        .also { hotUpdates[packageName] = it }
                } else {
                    hotCached
                }
                results.add(resolved)
                continue
            }

            // 2. Check warm disk-backed metadata cache + per-package PNG icon cache.
            val warmCached = warmUpdates[packageName] ?: warmSnapshot[packageName]
            if (
                warmCached != null &&
                warmCached.versionCode == currentVersionCode &&
                warmCached.firstInstallTime == currentFirstInstallTime &&
                warmCached.isArchived == currentIsArchived &&
                matchesCachedApkState(warmCached.apkPaths, currentSourceDir)
            ) {
                if (!includeIcons) {
                    results.add(
                        warmCached.toAppInfo(icon = ColorDrawable(Color.TRANSPARENT)).copy(
                            isSystemApp = currentIsSystemApp,
                            isLaunchable = currentIsLaunchable ?: warmCached.isLaunchable
                        )
                    )
                    continue
                }
                val cachedIcon = loadCachedAppIcon(context, iconCacheDir, packageName)
                    ?: currentAppInfo?.let { app ->
                        runCatching { app.loadIcon(pm) }.getOrNull()?.also { freshIcon ->
                            saveCachedAppIcon(iconCacheDir, packageName, freshIcon)
                        }
                    }
                if (cachedIcon != null) {
                    val preservedSelection = hotSnapshot[packageName]?.isSelected ?: true
                    val promoted = warmCached.toAppInfo(icon = cachedIcon).copy(
                        isSelected = preservedSelection,
                        isSystemApp = currentIsSystemApp,
                        isLaunchable = currentIsLaunchable ?: warmCached.isLaunchable
                    )
                    hotUpdates[packageName] = promoted
                    results.add(promoted)
                    continue
                }
            }

            // 3. Not in any cache or cache is stale: build fresh AppInfo from the already-fetched PackageInfo.
            val freshInfo = try {
                currentAppInfo?.let { app ->
                    val apkPaths = mutableListOf<String>()
                    app.sourceDir?.takeIf { it.isNotEmpty() }?.let { apkPaths.add(it) }
                    app.splitSourceDirs?.let { apkPaths.addAll(it) }

                    val preservedSelection = hotSnapshot[packageName]?.isSelected ?: true
                    val icon = if (includeIcons) app.loadIcon(pm) else ColorDrawable(Color.TRANSPARENT)
                    val info = AppInfo(
                        name = app.loadLabel(pm).toString(),
                        packageName = app.packageName,
                        versionName = currentPackageInfo.versionName ?: "N/A",
                        versionCode = currentVersionCode,
                        icon = icon,
                        apkPaths = apkPaths.distinct(),
                        isSelected = preservedSelection,
                        firstInstallTime = currentFirstInstallTime,
                        isSystemApp = currentIsSystemApp,
                        isLaunchable = currentIsLaunchable ?: true,
                        isArchived = currentIsArchived
                    )

                    if (includeIcons) {
                        hotUpdates[packageName] = info
                        val stagedIcon = stageCachedAppIcon(iconCacheDir, packageName, icon)
                        if (stagedIcon != null) {
                            stagedIcons.put(packageName, stagedIcon)?.delete()
                            warmUpdates[packageName] = info.toCachedAppInfo()
                        }
                    }
                    info
                }
            } catch (_: Exception) {
                null
            }
            if (freshInfo != null) {
                results.add(freshInfo)
            }
        }

        var shouldSaveDiskCache = false
        try {
            if (hotUpdates.isNotEmpty() || warmUpdates.isNotEmpty() || removedPackages.isNotEmpty()) {
                cacheMutex.withLock {
                    var diskCacheDirty = false
                    for (pkg in removedPackages) {
                        if (appInfoCache.remove(pkg) != null) diskCacheDirty = true
                        if (diskCache.remove(pkg) != null) diskCacheDirty = true
                    }
                    for ((pkg, updated) in hotUpdates) {
                        val existingSelected = appInfoCache[pkg]?.isSelected
                        appInfoCache[pkg] = if (existingSelected != null) {
                            updated.copy(isSelected = existingSelected)
                        } else {
                            updated
                        }
                    }
                    for ((pkg, updatedWarm) in warmUpdates) {
                        val staged = stagedIcons.remove(pkg) ?: continue
                        val existing = diskCache[pkg]
                        val isStaleUpdate = existing != null && (
                            updatedWarm.versionCode < existing.versionCode ||
                                (updatedWarm.versionCode == existing.versionCode &&
                                    updatedWarm.firstInstallTime < existing.firstInstallTime)
                            )
                        if (isStaleUpdate) {
                            staged.delete()
                            continue
                        }
                        if (commitStagedAppIcon(staged, iconCacheDir, pkg)) {
                            diskCache[pkg] = updatedWarm
                            diskCacheDirty = true
                        }
                    }
                    shouldSaveDiskCache = diskCacheDirty && isDiskCacheLoaded
                }
            }
        } finally {
            stagedIcons.values.forEach { it.delete() }
        }
        if (shouldSaveDiskCache) {
            saveCacheToDisk()
        }
        return results
    }

    /**
     * Returns currently granted dangerous/runtime permissions for a package.
     * These permissions can be restored later using `pm grant`.
     */
    suspend fun getGrantedRuntimePermissions(packageName: String): List<String> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val packageInfo = try {
            pm.getPackageInfoCompat(
                packageName = packageName,
                flags = PackageManager.GET_PERMISSIONS.toLong(),
                includeArchived = true
            )
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        filterGrantedDangerousPermissions(
            requestedPermissions = packageInfo.requestedPermissions,
            requestedPermissionFlags = packageInfo.requestedPermissionsFlags,
            dangerousPermissionCache = dangerousPermissionCache
        ) { permission ->
            try {
                pm.getPermissionInfo(permission, 0).protection == PermissionInfo.PROTECTION_DANGEROUS
            } catch (_: PackageManager.NameNotFoundException) {
                false
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Returns the recorded install source for a package (installer package name and,
     * on Android 13+, the PackageInstaller packageSource constant).
     */
    suspend fun getInstallSource(packageName: String): AppInstallSource = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val info = pm.getInstallSourceInfo(packageName)
                val installer = info.installingPackageName?.takeIf { it.isNotBlank() }
                val source = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    info.packageSource.takeIf { it != PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED }
                } else {
                    null
                }
                AppInstallSource(installerPackageName = installer, packageSource = source)
            } else {
                @Suppress("DEPRECATION")
                val installer = pm.getInstallerPackageName(packageName)?.takeIf { it.isNotBlank() }
                AppInstallSource(installerPackageName = installer, packageSource = null)
            }
        } catch (_: Exception) {
            AppInstallSource()
        }
    }

    /**
     * Captures the signing, target SDK, and launcher activity metadata needed on Android 15+
     * to install this package as an archived stub without APKs.
     */
    suspend fun getAppArchiveMetadata(packageName: String): AppArchiveMetadata? = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                pm.getArchivedPackage(packageName)?.let { archived ->
                    val signers = extractArchiveMetadataFromSigningInfo(archived.signingInfo) ?: return@let null
                    val activities = archived.launcherActivities.map { activity ->
                        ArchivedActivityMetadata(
                            componentName = activity.componentName.flattenToString(),
                            label = activity.label.toString()
                        )
                    }
                    return@withContext AppArchiveMetadata(
                        signingSchemeVersion = signers.schemeVersion,
                        apkContentsSigners = signers.apkContentsSigners,
                        signingCertificateHistory = signers.signingCertificateHistory,
                        targetSdkVersion = archived.targetSdkVersion,
                        launcherActivities = activities,
                        defaultToDeviceProtectedStorage = archived.defaultToDeviceProtectedStorage,
                        requestLegacyExternalStorage = archived.requestLegacyExternalStorage,
                        userDataFragile = archived.userDataFragile
                    )
                }
            }

            val packageInfo = pm.getPackageInfoCompat(
                packageName = packageName,
                flags = PackageManager.GET_SIGNING_CERTIFICATES.toLong(),
                includeArchived = true
            )

            val signers = packageInfo.signingInfo?.let(::extractArchiveMetadataFromSigningInfo) ?: return@withContext null
            val targetSdk = packageInfo.applicationInfo?.targetSdkVersion ?: return@withContext null
            val launcherIntent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(packageName)
            val resolvedActivities = pm.queryIntentActivitiesCompat(launcherIntent)
            val activities = resolvedActivities.mapNotNull { resolveInfo ->
                val activityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
                val component = ComponentName(activityInfo.packageName, activityInfo.name)
                val label = resolveInfo.loadLabel(pm).toString().takeIf { it.isNotBlank() }
                    ?: packageInfo.applicationInfo?.loadLabel(pm)?.toString()
                    ?: packageName
                ArchivedActivityMetadata(
                    componentName = component.flattenToString(),
                    label = label
                )
            }.distinctBy { it.componentName }

            AppArchiveMetadata(
                signingSchemeVersion = signers.schemeVersion,
                apkContentsSigners = signers.apkContentsSigners,
                signingCertificateHistory = signers.signingCertificateHistory,
                targetSdkVersion = targetSdk,
                launcherActivities = activities
            )
        } catch (_: Exception) {
            null
        }
    }

    private data class EncodedSigningMetadata(
        val schemeVersion: Int,
        val apkContentsSigners: List<String>,
        val signingCertificateHistory: List<String>
    )

    private fun extractArchiveMetadataFromSigningInfo(signingInfo: SigningInfo): EncodedSigningMetadata? {
        val apkSigners = signingInfo.apkContentsSigners
            ?.map { Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP) }
            .orEmpty()
        if (apkSigners.isEmpty()) return null
        val history = if (signingInfo.hasPastSigningCertificates()) {
            signingInfo.signingCertificateHistory
                ?.map { Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP) }
                .orEmpty()
        } else {
            emptyList()
        }
        val schemeVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            signingInfo.schemeVersion.takeIf { it > 0 }
        } else {
            null
        } ?: if (history.isNotEmpty()) 3 else 2
        return EncodedSigningMetadata(
            schemeVersion = schemeVersion,
            apkContentsSigners = apkSigners,
            signingCertificateHistory = history
        )
    }

    private companion object {
        const val BULK_PACKAGE_INFO_THRESHOLD = 5
    }
}

private fun PackageManager.getInstalledApplicationsCompat(
    flags: Long = 0L,
    includeArchived: Boolean = false
): List<ApplicationInfo> {
    val effectiveFlags = if (includeArchived && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        flags or PackageManager.MATCH_ARCHIVED_PACKAGES
    } else {
        flags
    }
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getInstalledApplications(PackageManager.ApplicationInfoFlags.of(effectiveFlags))
    } else {
        @Suppress("DEPRECATION")
        getInstalledApplications(effectiveFlags.toInt())
    }
}

private fun PackageManager.getInstalledPackagesCompat(
    flags: Long = 0L,
    includeArchived: Boolean = false
): List<PackageInfo> {
    val effectiveFlags = if (includeArchived && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        flags or PackageManager.MATCH_ARCHIVED_PACKAGES
    } else {
        flags
    }
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getInstalledPackages(PackageManager.PackageInfoFlags.of(effectiveFlags))
    } else {
        @Suppress("DEPRECATION")
        getInstalledPackages(effectiveFlags.toInt())
    }
}

private fun PackageManager.getPackageInfoCompat(
    packageName: String,
    flags: Long = 0L,
    includeArchived: Boolean = false
): PackageInfo {
    val effectiveFlags = if (includeArchived && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        flags or PackageManager.MATCH_ARCHIVED_PACKAGES
    } else {
        flags
    }
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(effectiveFlags))
    } else {
        @Suppress("DEPRECATION")
        getPackageInfo(packageName, effectiveFlags.toInt())
    }
}

private fun PackageManager.queryIntentActivitiesCompat(
    intent: Intent,
    flags: Long = 0L
): List<ResolveInfo> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags))
    } else {
        @Suppress("DEPRECATION")
        queryIntentActivities(intent, flags.toInt())
    }
}

data class AppInstallSource(
    val installerPackageName: String? = null,
    val packageSource: Int? = null
)

internal fun matchesCachedApkState(cachedApkPaths: List<String>, currentSourceDir: String?): Boolean =
    if (currentSourceDir != null) {
        cachedApkPaths.contains(currentSourceDir)
    } else {
        cachedApkPaths.isEmpty()
    }

internal fun filterGrantedDangerousPermissions(
    requestedPermissions: Array<String>?,
    requestedPermissionFlags: IntArray?,
    dangerousPermissionCache: MutableMap<String, Boolean>,
    lookupIsDangerous: (String) -> Boolean?
): List<String> {
    if (requestedPermissions == null) return emptyList()
    val flagsArray = requestedPermissionFlags ?: IntArray(0)
    return requestedPermissions.mapIndexedNotNull { index, permission ->
        val flags = flagsArray.getOrElse(index) { 0 }
        val isGranted = (flags and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
        if (!isGranted) return@mapIndexedNotNull null

        val isDangerous = dangerousPermissionCache[permission] ?: lookupIsDangerous(permission)?.also {
            dangerousPermissionCache[permission] = it
        } ?: false
        if (isDangerous) permission else null
    }.distinct().sorted()
}

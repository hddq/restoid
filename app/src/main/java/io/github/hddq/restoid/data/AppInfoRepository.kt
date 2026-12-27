package io.github.hddq.restoid.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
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
 * JSON file cache on disk to survive app restarts.
 */
class AppInfoRepository(private val context: Context) {

    // Hot cache: In-memory for fully inflated AppInfo objects with Drawables.
    private val appInfoCache = mutableMapOf<String, AppInfo>()
    // Warm cache: In-memory representation of the JSON on disk.
    private val diskCache = mutableMapOf<String, CachedAppInfo>()

    private val cacheFile = File(context.filesDir, "app_info_cache.json")
    private val cacheMutex = Mutex()
    private var isDiskCacheLoaded = false
    private val dangerousPermissionCache = ConcurrentHashMap<String, Boolean>()

    private suspend fun ensureDiskCacheLoaded() = cacheMutex.withLock {
        if (isDiskCacheLoaded) return@withLock
        isDiskCacheLoaded = true
        if (!cacheFile.exists()) return@withLock
        try {
            val content = cacheFile.readText()
            if (content.isNotBlank()) {
                val cachedItems = LenientJson.decodeFromString<Map<String, CachedAppInfo>>(content)
                diskCache.putAll(cachedItems)
            }
        } catch (e: Exception) {
            // Error reading or parsing cache, it might be corrupted or empty.
            cacheFile.delete()
        }
    }

    private suspend fun saveCacheToDisk() = cacheMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val content = LenientJson.encodeToString(diskCache)
                cacheFile.writeText(content)
            } catch (e: Exception) {
                // Handle serialization/write error, e.g., log it.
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
    ): List<AppInfo> {
        return withContext(Dispatchers.IO) {
            if (includeIcons) {
                ensureDiskCacheLoaded()
            }
            val resolvedLaunchablePackages = if (includeIcons) {
                launchablePackages ?: getLaunchablePackageNames()
            } else {
                launchablePackages
            }
            var diskCacheDirty = false
            val results = packageNames.mapNotNull { packageName ->
                getAppInfo(
                    packageName = packageName,
                    launchablePackages = resolvedLaunchablePackages,
                    includeIcon = includeIcons
                ) { diskCacheDirty = true }
            }
            if (diskCacheDirty) {
                saveCacheToDisk()
            }
            results
        }
    }

    /**
     * Gets all user-installed applications, leveraging the cache.
     * It refreshes the list from the package manager and fetches info for any new apps.
     */
    suspend fun getInstalledUserApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        // This will fetch from cache if available, or from system for new apps.
        val appInfos = getAppInfoForPackages(getInstalledUserPackageNames())
        return@withContext appInfos.sortedBy { it.name.lowercase() }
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
        val launchablePackages = getLaunchablePackageNames()
        val packageNames = getInstalledSystemPackageNames(
            launchableOnly = launchableOnly,
            includePackageNames = includePackageNames,
            launchablePackages = launchablePackages
        )
        val appInfos = getAppInfoForPackages(packageNames, launchablePackages = launchablePackages)
        return@withContext appInfos.sortedBy { it.name.lowercase() }
    }

    /** Package names of user-installed applications (including archived apps on Android 15+), without loading their info. */
    fun getInstalledUserPackageNames(): List<String> {
        val pm = context.packageManager
        val installedApps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_ARCHIVED_PACKAGES))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }
        return installedApps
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
        val installedApps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }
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
                val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(intent, 0)
                }
                resolved.mapNotNullTo(this) { it.activityInfo?.packageName }
            }
        }
    }


    /**
     * Fetches information for a single application.
     * 1. Checks hot (in-memory) cache.
     * 2. Checks warm (disk-backed) cache.
     * 3. Fetches from the system if not found in any cache.
     * It now includes version and first install time checks to invalidate stale cache entries.
     */
    private suspend fun getAppInfo(
        packageName: String,
        launchablePackages: Set<String>?,
        includeIcon: Boolean,
        onDiskCacheModified: () -> Unit
    ): AppInfo? {
        val pm = context.packageManager
        val currentPackageInfo: PackageInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.MATCH_ARCHIVED_PACKAGES)
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
        } catch (e: PackageManager.NameNotFoundException) {
            // App isn't installed. Clean up cache if it exists.
            var wasCached = false
            cacheMutex.withLock {
                if (appInfoCache.remove(packageName) != null) wasCached = true
                if (diskCache.remove(packageName) != null) wasCached = true
            }
            if (wasCached) onDiskCacheModified()
            return null
        }

        val currentVersionCode =
            currentPackageInfo.longVersionCode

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
        val hotCached = cacheMutex.withLock { appInfoCache[packageName] }
        if (
            hotCached != null &&
            hotCached.versionCode == currentVersionCode &&
            hotCached.firstInstallTime == currentFirstInstallTime &&
            hotCached.isArchived == currentIsArchived &&
            matchesCachedApkState(hotCached.apkPaths, currentSourceDir)
        ) {
            val resolvedLaunchable = currentIsLaunchable ?: hotCached.isLaunchable
            return if (hotCached.isSystemApp != currentIsSystemApp || hotCached.isLaunchable != resolvedLaunchable) {
                val updated = hotCached.copy(isSystemApp = currentIsSystemApp, isLaunchable = resolvedLaunchable)
                cacheMutex.withLock { appInfoCache[packageName] = updated }
                updated
            } else {
                hotCached
            }
        }

        // 2. Check warm disk-backed cache.
        val warmCached = cacheMutex.withLock { diskCache[packageName] }
        if (
            warmCached != null &&
            warmCached.versionCode == currentVersionCode &&
            warmCached.firstInstallTime == currentFirstInstallTime &&
            warmCached.isArchived == currentIsArchived &&
            matchesCachedApkState(warmCached.apkPaths, currentSourceDir)
        ) {
            if (!includeIcon) {
                return AppInfo(
                    name = warmCached.name,
                    packageName = warmCached.packageName,
                    versionName = warmCached.versionName,
                    versionCode = warmCached.versionCode,
                    icon = ColorDrawable(Color.TRANSPARENT),
                    apkPaths = warmCached.apkPaths,
                    firstInstallTime = warmCached.firstInstallTime,
                    isSystemApp = currentIsSystemApp,
                    isLaunchable = currentIsLaunchable ?: warmCached.isLaunchable,
                    isArchived = warmCached.isArchived
                )
            }
            val appInfo = warmCached.toAppInfo(context).copy(
                isSystemApp = currentIsSystemApp,
                isLaunchable = currentIsLaunchable ?: warmCached.isLaunchable
            )
            return cacheMutex.withLock {
                val finalInfo = appInfoCache[packageName]?.isSelected?.let { isSelected ->
                    appInfo.copy(isSelected = isSelected)
                } ?: appInfo
                appInfoCache[packageName] = finalInfo // Promote to hot cache.
                finalInfo
            }
        }

        // 3. Not in any cache or cache is stale, so fetch fresh info.
        // We can use the PackageInfo we already retrieved. This is faster and doesn't need root.
        return try {
            currentAppInfo?.let { app ->
                val apkPaths = mutableListOf<String>()
                app.sourceDir?.takeIf { it.isNotEmpty() }?.let { apkPaths.add(it) }
                app.splitSourceDirs?.let { apkPaths.addAll(it) }

                val preservedSelection = cacheMutex.withLock { appInfoCache[packageName]?.isSelected } ?: true
                val info = AppInfo(
                    name = app.loadLabel(pm).toString(),
                    packageName = app.packageName,
                    versionName = currentPackageInfo.versionName ?: "N/A",
                    versionCode = currentVersionCode,
                    icon = if (includeIcon) app.loadIcon(pm) else ColorDrawable(Color.TRANSPARENT),
                    apkPaths = apkPaths.distinct(),
                    // Preserve selection state if it was in the hot cache before being found stale
                    isSelected = preservedSelection,
                    firstInstallTime = currentFirstInstallTime,
                    isSystemApp = currentIsSystemApp,
                    isLaunchable = currentIsLaunchable ?: true,
                    isArchived = currentIsArchived
                )

                if (includeIcon) {
                    // Update caches and mark disk cache as dirty for batch save.
                    cacheMutex.withLock {
                        appInfoCache[packageName] = info
                        diskCache[packageName] = info.toCachedAppInfo()
                    }
                    onDiskCacheModified()
                }
                info
            }
        } catch (e: Exception) {
            // Something went wrong while building AppInfo.
            null
        }
    }

    /**
     * Returns currently granted dangerous/runtime permissions for a package.
     * These permissions can be restored later using `pm grant`.
     */
    suspend fun getGrantedRuntimePermissions(packageName: String): List<String> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val packageInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(
                        PackageManager.GET_PERMISSIONS.toLong() or PackageManager.MATCH_ARCHIVED_PACKAGES
                    )
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            }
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

            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(
                        PackageManager.GET_SIGNING_CERTIFICATES.toLong() or PackageManager.MATCH_ARCHIVED_PACKAGES
                    )
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }

            val signers = packageInfo.signingInfo?.let(::extractArchiveMetadataFromSigningInfo) ?: return@withContext null
            val targetSdk = packageInfo.applicationInfo?.targetSdkVersion ?: return@withContext null
            val launcherIntent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(packageName)
            val resolvedActivities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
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

package io.github.hddq.restoid.ui.shared

import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupDetail

enum class AppSortOrder {
    NAME_ASCENDING,
    NAME_DESCENDING,
    SIZE_ASCENDING,
    SIZE_DESCENDING,
    FIRST_INSTALL_TIME_ASCENDING,
    FIRST_INSTALL_TIME_DESCENDING
}

private val DETAIL_BY_NAME_ASC: Comparator<BackupDetail> =
    compareBy<BackupDetail, String>(String.CASE_INSENSITIVE_ORDER) { it.appInfo.name }
        .thenBy { it.appInfo.packageName }

private val DETAIL_BY_NAME_DESC: Comparator<BackupDetail> =
    compareByDescending<BackupDetail, String>(String.CASE_INSENSITIVE_ORDER) { it.appInfo.name }
        .thenBy { it.appInfo.packageName }

private val DETAIL_BY_SIZE_ASC: Comparator<BackupDetail> =
    compareBy<BackupDetail> { it.backupSize ?: 0L }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.appInfo.name }

private val DETAIL_BY_SIZE_DESC: Comparator<BackupDetail> =
    compareByDescending<BackupDetail> { it.backupSize ?: 0L }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.appInfo.name }

private val DETAIL_BY_INSTALL_ASC: Comparator<BackupDetail> =
    compareBy<BackupDetail> { it.appInfo.firstInstallTime }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.appInfo.name }

private val DETAIL_BY_INSTALL_DESC: Comparator<BackupDetail> =
    compareByDescending<BackupDetail> { it.appInfo.firstInstallTime }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.appInfo.name }

private val APP_BY_NAME_ASC: Comparator<AppInfo> =
    compareBy<AppInfo, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        .thenBy { it.packageName }

private val APP_BY_NAME_DESC: Comparator<AppInfo> =
    compareByDescending<AppInfo, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        .thenBy { it.packageName }

private val APP_BY_INSTALL_ASC: Comparator<AppInfo> =
    compareBy<AppInfo> { it.firstInstallTime }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

private val APP_BY_INSTALL_DESC: Comparator<AppInfo> =
    compareByDescending<AppInfo> { it.firstInstallTime }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

fun sortBackupDetails(
    details: List<BackupDetail>,
    order: AppSortOrder
): List<BackupDetail> = when (order) {
    AppSortOrder.NAME_ASCENDING -> details.sortedWith(DETAIL_BY_NAME_ASC)
    AppSortOrder.NAME_DESCENDING -> details.sortedWith(DETAIL_BY_NAME_DESC)
    AppSortOrder.SIZE_ASCENDING -> details.sortedWith(DETAIL_BY_SIZE_ASC)
    AppSortOrder.SIZE_DESCENDING -> details.sortedWith(DETAIL_BY_SIZE_DESC)
    AppSortOrder.FIRST_INSTALL_TIME_ASCENDING -> details.sortedWith(DETAIL_BY_INSTALL_ASC)
    AppSortOrder.FIRST_INSTALL_TIME_DESCENDING -> details.sortedWith(DETAIL_BY_INSTALL_DESC)
}

fun sortApps(
    apps: List<AppInfo>,
    order: AppSortOrder
): List<AppInfo> = when (order) {
    AppSortOrder.NAME_ASCENDING -> apps.sortedWith(APP_BY_NAME_ASC)
    AppSortOrder.NAME_DESCENDING -> apps.sortedWith(APP_BY_NAME_DESC)
    AppSortOrder.FIRST_INSTALL_TIME_ASCENDING -> apps.sortedWith(APP_BY_INSTALL_ASC)
    AppSortOrder.FIRST_INSTALL_TIME_DESCENDING -> apps.sortedWith(APP_BY_INSTALL_DESC)
    // Backup configuration has no size data, so keep a deterministic fallback.
    AppSortOrder.SIZE_ASCENDING,
    AppSortOrder.SIZE_DESCENDING -> apps.sortedWith(APP_BY_NAME_ASC)
}

fun filterAppsByQuery(
    apps: List<AppInfo>,
    query: String
): List<AppInfo> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return apps
    return apps.filter { it.matchesQuery(trimmed) }
}

fun filterBackupDetailsByQuery(
    details: List<BackupDetail>,
    query: String
): List<BackupDetail> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return details
    return details.filter { it.appInfo.matchesQuery(trimmed) }
}

private fun AppInfo.matchesQuery(query: String): Boolean =
    name.contains(query, ignoreCase = true) || packageName.contains(query, ignoreCase = true)

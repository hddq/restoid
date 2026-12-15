package io.github.hddq.restoid.updater

import android.content.Context
import kotlinx.coroutines.flow.StateFlow

data class UpdateInfo(
    val tagName: String,
    val versionName: String,
    val isPrerelease: Boolean,
    val highlights: List<String>,
    val fullChangelog: String = "",
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val sha256Url: String?,
    val releaseUrl: String
)

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data object UpToDate : UpdateCheckState
    data class UpdateAvailable(val update: UpdateInfo) : UpdateCheckState
    data class Downloading(
        val update: UpdateInfo,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : UpdateCheckState
    data class Verifying(val update: UpdateInfo) : UpdateCheckState
    data class ReadyToInstall(
        val update: UpdateInfo,
        val apkFilePath: String
    ) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

interface AppUpdateManager {
    val isSupported: Boolean
    val state: StateFlow<UpdateCheckState>
    val showDialog: StateFlow<Boolean>
    val autoCheckEnabled: StateFlow<Boolean>
    val includePrereleases: StateFlow<Boolean>

    fun setAutoCheckEnabled(enabled: Boolean)
    fun setIncludePrereleases(enabled: Boolean)
    fun checkForUpdates(manual: Boolean = true)
    suspend fun checkForUpdatesInBackgroundIfDue()
    fun openUpdateDialogFromNotification()
    fun dismissUpdateDialog(rememberDismissedVersion: Boolean = true)
    fun startDownloadAndInstall(update: UpdateInfo)
    fun cancelDownload()
    fun launchInstaller(context: Context): Boolean
    fun clearError()

    companion object {
        const val EXTRA_OPEN_APP_UPDATE = "extra_open_app_update"
    }
}

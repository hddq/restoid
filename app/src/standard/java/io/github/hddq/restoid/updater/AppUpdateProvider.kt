package io.github.hddq.restoid.updater

import android.content.Context
import androidx.compose.runtime.Composable
import io.github.hddq.restoid.data.PreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object AppUpdateProvider {
    fun createManager(
        context: Context,
        preferencesRepository: PreferencesRepository,
        scope: CoroutineScope
    ): AppUpdateManager = NoOpAppUpdateManager

    @Composable
    fun UpdateSettingsSection(updateManager: AppUpdateManager) = Unit

    @Composable
    fun UpdateDialogHost(
        updateManager: AppUpdateManager,
        allowShowing: Boolean
    ) = Unit
}

private object NoOpAppUpdateManager : AppUpdateManager {
    override val isSupported: Boolean = false
    override val state: StateFlow<UpdateCheckState> = MutableStateFlow(UpdateCheckState.Idle)
    override val showDialog: StateFlow<Boolean> = MutableStateFlow(false)
    override val autoCheckEnabled: StateFlow<Boolean> = MutableStateFlow(false)
    override val includePrereleases: StateFlow<Boolean> = MutableStateFlow(false)

    override fun setAutoCheckEnabled(enabled: Boolean) = Unit
    override fun setIncludePrereleases(enabled: Boolean) = Unit
    override fun checkForUpdates(manual: Boolean) = Unit
    override suspend fun checkForUpdatesInBackgroundIfDue() = Unit
    override fun openUpdateDialogFromNotification() = Unit
    override fun dismissUpdateDialog(rememberDismissedVersion: Boolean) = Unit
    override fun startDownloadAndInstall(update: UpdateInfo) = Unit
    override fun cancelDownload() = Unit
    override fun launchInstaller(context: Context): Boolean = false
    override fun clearError() = Unit
}

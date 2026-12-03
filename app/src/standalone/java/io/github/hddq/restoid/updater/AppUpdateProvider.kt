package io.github.hddq.restoid.updater

import android.content.Context
import androidx.compose.runtime.Composable
import io.github.hddq.restoid.data.PreferencesRepository
import kotlinx.coroutines.CoroutineScope

object AppUpdateProvider {
    fun createManager(
        context: Context,
        preferencesRepository: PreferencesRepository,
        scope: CoroutineScope
    ): AppUpdateManager = StandaloneAppUpdateManager(
        context = context,
        preferencesRepository = preferencesRepository,
        scope = scope
    )

    @Composable
    fun UpdateSettingsSection(updateManager: AppUpdateManager) {
        UpdateSettingsSectionContent(updateManager = updateManager)
    }

    @Composable
    fun UpdateDialogHost(
        updateManager: AppUpdateManager,
        allowShowing: Boolean
    ) {
        UpdateDialogHostContent(
            updateManager = updateManager,
            allowShowing = allowShowing
        )
    }
}

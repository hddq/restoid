package io.github.hddq.restoid.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.hddq.restoid.data.NotificationRepository
import io.github.hddq.restoid.data.PreferencesRepository
import io.github.hddq.restoid.data.RepositoriesRepository
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticRepository
import io.github.hddq.restoid.data.RootRepository
import io.github.hddq.restoid.data.ScheduleRepository
import io.github.hddq.restoid.data.ShizukuRepository
import io.github.hddq.restoid.data.StoragePermissionRepository
import io.github.hddq.restoid.data.LocalNetworkPermissionRepository

class SettingsViewModelFactory(
    private val context: Context,
    private val rootRepository: RootRepository,
    private val shizukuRepository: ShizukuRepository,
    private val resticBinaryManager: ResticBinaryManager, // New dependency
    private val resticRepository: ResticRepository,
    private val repositoriesRepository: RepositoriesRepository,
    private val scheduleRepository: ScheduleRepository,
    private val notificationRepository: NotificationRepository,
    private val preferencesRepository: PreferencesRepository,
    private val storagePermissionRepository: StoragePermissionRepository,
    private val localNetworkPermissionRepository: LocalNetworkPermissionRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(
                context,
                rootRepository,
                shizukuRepository,
                resticBinaryManager,
                resticRepository,
                repositoriesRepository,
                scheduleRepository,
                notificationRepository,
                preferencesRepository,
                storagePermissionRepository,
                localNetworkPermissionRepository
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

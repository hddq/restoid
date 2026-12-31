package io.github.hddq.restoid

import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.hddq.restoid.ui.presets.PresetsViewModel
import io.github.hddq.restoid.ui.restore.RestoreViewModel
import io.github.hddq.restoid.ui.runtasks.RunTasksViewModel
import io.github.hddq.restoid.ui.schedules.SchedulesViewModel
import io.github.hddq.restoid.ui.settings.SettingsViewModel

internal fun RestoidApplication.settingsViewModelFactory() = viewModelFactory {
    initializer {
        SettingsViewModel(
            this@settingsViewModelFactory,
            rootRepository,
            shizukuRepository,
            resticBinaryManager,
            resticRepository,
            repositoriesRepository,
            scheduleRepository,
            notificationRepository,
            preferencesRepository,
            storagePermissionRepository,
            localNetworkPermissionRepository,
            operationLogRepository,
            configBackupManager
        )
    }
}

internal fun RestoidApplication.presetsViewModelFactory() = viewModelFactory {
    initializer {
        PresetsViewModel(
            application = this@presetsViewModelFactory,
            taskPresetRepository = taskPresetRepository,
            scheduleRepository = scheduleRepository,
            repositoriesRepository = repositoriesRepository,
            appInfoRepository = appInfoRepository,
            rootRepository = rootRepository,
            resticBinaryManager = resticBinaryManager,
            resticRepository = resticRepository,
            preferencesRepository = preferencesRepository,
            operationWorkRepository = operationWorkRepository,
            tagRepository = tagRepository
        )
    }
}

internal fun RestoidApplication.schedulesViewModelFactory() = viewModelFactory {
    initializer {
        SchedulesViewModel(
            application = this@schedulesViewModelFactory,
            scheduleRepository = scheduleRepository,
            taskPresetRepository = taskPresetRepository,
            repositoriesRepository = repositoriesRepository,
            rootRepository = rootRepository,
            operationWorkRepository = operationWorkRepository
        )
    }
}

internal fun RestoidApplication.runTasksViewModelFactory() = viewModelFactory {
    initializer {
        RunTasksViewModel(
            application = this@runTasksViewModelFactory,
            rootRepository = rootRepository,
            repositoriesRepository = repositoriesRepository,
            resticBinaryManager = resticBinaryManager,
            resticRepository = resticRepository,
            appInfoRepository = appInfoRepository,
            preferencesRepository = preferencesRepository,
            operationWorkRepository = operationWorkRepository,
            taskPresetRepository = taskPresetRepository,
            tagRepository = tagRepository
        )
    }
}

internal fun RestoidApplication.restoreViewModelFactory(snapshotId: String) = viewModelFactory {
    initializer {
        RestoreViewModel(
            this@restoreViewModelFactory,
            repositoriesRepository,
            rootRepository,
            resticBinaryManager,
            resticRepository,
            appInfoRepository,
            metadataRepository,
            preferencesRepository,
            operationWorkRepository,
            snapshotId
        )
    }
}

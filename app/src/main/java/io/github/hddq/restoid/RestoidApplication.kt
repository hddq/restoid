package io.github.hddq.restoid

import android.app.Application
import android.content.Context
import io.github.hddq.restoid.data.*
import io.github.hddq.restoid.updater.AppUpdateManager
import io.github.hddq.restoid.updater.AppUpdateProvider
import io.github.hddq.restoid.work.OperationRequestStore
import io.github.hddq.restoid.work.OperationWorkRepository
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

class RestoidApplication : Application() {

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    lateinit var rootRepository: RootRepository
        private set
    lateinit var shizukuRepository: ShizukuRepository
        private set
    lateinit var storagePermissionRepository: io.github.hddq.restoid.data.StoragePermissionRepository
    lateinit var localNetworkPermissionRepository: LocalNetworkPermissionRepository
        private set
    lateinit var resticBinaryManager: ResticBinaryManager
        private set
    lateinit var resticExecutor: ResticExecutor
        private set
    lateinit var resticRepository: ResticRepository
        private set
    lateinit var repositoriesRepository: RepositoriesRepository
        private set
    lateinit var notificationRepository: NotificationRepository
        private set
    lateinit var appInfoRepository: AppInfoRepository
        private set
    lateinit var passwordManager: PasswordManager
        private set
    lateinit var metadataRepository: MetadataRepository
        private set
    lateinit var scheduleRepository: ScheduleRepository
        private set
    lateinit var taskPresetRepository: TaskPresetRepository
        private set
    lateinit var tagRepository: TagRepository
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var operationLockManager: OperationLockManager
        private set
    lateinit var operationRequestStore: OperationRequestStore
        private set
    lateinit var operationRuntimeRepository: OperationRuntimeRepository
        private set
    lateinit var operationLogRepository: OperationLogRepository
        private set
    lateinit var operationWorkRepository: OperationWorkRepository
        private set
    lateinit var appUpdateManager: AppUpdateManager
        private set
    lateinit var configBackupManager: ConfigBackupManager
        private set

    override fun onCreate() {
        super.onCreate()

        Shell.enableVerboseLogging = BuildConfig.DEBUG
        
        com.topjohnwu.superuser.Shell.setDefaultBuilder(
            com.topjohnwu.superuser.Shell.Builder.create()
                .setFlags(com.topjohnwu.superuser.Shell.FLAG_MOUNT_MASTER)
                .setInitializers(RootStateShellInitializer::class.java)
        )

        // Initialize specialized components
        storagePermissionRepository = StoragePermissionRepository(applicationContext)
        localNetworkPermissionRepository = LocalNetworkPermissionRepository(applicationContext)
        resticBinaryManager = ResticBinaryManager(applicationContext)
        resticExecutor = ResticExecutor(applicationContext, resticBinaryManager)
        resticRepository = ResticRepository(applicationContext, resticExecutor)

        operationLogRepository = OperationLogRepository(applicationContext)
        passwordManager = PasswordManager(applicationContext)
        // RepositoriesRepository now needs BinaryManager to check installation status
        repositoriesRepository = RepositoriesRepository(
            applicationContext,
            passwordManager,
            resticBinaryManager,
            operationLogRepository
        )

        notificationRepository = NotificationRepository(applicationContext)
        appInfoRepository = AppInfoRepository(applicationContext)
        metadataRepository = MetadataRepository(applicationContext)
        preferencesRepository = PreferencesRepository(applicationContext)
        operationLockManager = OperationLockManager(applicationContext)
        operationRequestStore = OperationRequestStore(applicationContext)
        operationRuntimeRepository = OperationRuntimeRepository(applicationContext)
        val shellOperationMutex = Mutex()
        rootRepository = RootRepository(
            loadPersistedHasRoot = preferencesRepository::loadHasRoot,
            savePersistedHasRoot = preferencesRepository::saveHasRoot,
            isShellBusy = { operationRuntimeRepository.state.value.isRunning },
            checkMutex = shellOperationMutex
        )
        shizukuRepository = ShizukuRepository()
        operationWorkRepository = OperationWorkRepository(
            applicationContext,
            operationRequestStore,
            operationRuntimeRepository,
            enqueueMutex = shellOperationMutex
        )
        scheduleRepository = ScheduleRepository(
            context = applicationContext,
            metadataRepository = metadataRepository,
            repositoriesRepository = repositoriesRepository,
            operationWorkRepository = operationWorkRepository
        )
        taskPresetRepository = TaskPresetRepository(
            metadataRepository = metadataRepository,
            scheduleRepository = scheduleRepository,
            operationWorkRepository = operationWorkRepository
        )
        tagRepository = TagRepository(
            metadataRepository = metadataRepository,
            taskPresetRepository = taskPresetRepository
        )
        appUpdateManager = AppUpdateProvider.createManager(
            context = applicationContext,
            preferencesRepository = preferencesRepository,
            scope = applicationScope
        )
        configBackupManager = ConfigBackupManager(
            context = applicationContext,
            repositoriesRepository = repositoriesRepository,
            preferencesRepository = preferencesRepository,
            appUpdateManager = appUpdateManager
        )

        passwordManager.clearTemporaryPasswords()
        notificationRepository.createNotificationChannels()

        applicationScope.launch {
            resticBinaryManager.checkResticStatus() // New manager handles checks
            repositoriesRepository.loadRepositories()
            scheduleRepository.reconcileAllSchedules()
            notificationRepository.checkPermissionStatus()
            storagePermissionRepository.checkPermissionStatus()
            localNetworkPermissionRepository.checkPermissionStatus()
        }

        applicationScope.launch(Dispatchers.IO) {
            operationWorkRepository.reconcileStateWithWorkManager()
        }
    }

    internal fun onShellCreated(isRoot: Boolean) {
        if (::rootRepository.isInitialized) rootRepository.onShellCreated(isRoot)
    }
}

/** Instantiated by libsu for every new shell; keeps [RootRepository.hasRoot] in sync without extra su requests. */
class RootStateShellInitializer : Shell.Initializer() {
    override fun onInit(context: Context, shell: Shell): Boolean {
        (context.applicationContext as? RestoidApplication)?.onShellCreated(shell.isRoot)
        shellPid = shell.newJob().add("echo \$\$").to(ArrayList()).exec().out.lastOrNull()?.trim()
        if (!shell.isRoot) {
            // A non-root shell starts in "/", where toybox `find -exec` fails silently for the app's SELinux domain.
            shell.newJob().add("cd ${io.github.hddq.restoid.util.shellQuote(context.filesDir.absolutePath)}").exec()
        }
        return true
    }

    companion object {
        /** Process id of the latest default (cached) shell, used to kill its running command before closing it. */
        @Volatile
        var shellPid: String? = null
            private set
    }
}

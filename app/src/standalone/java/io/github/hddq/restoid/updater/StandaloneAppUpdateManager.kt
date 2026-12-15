package io.github.hddq.restoid.updater

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import io.github.hddq.restoid.BuildConfig
import io.github.hddq.restoid.MainActivity
import io.github.hddq.restoid.R
import io.github.hddq.restoid.data.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

internal class StandaloneAppUpdateManager(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val scope: CoroutineScope
) : AppUpdateManager {

    override val isSupported: Boolean = true

    private val _state = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    override val state: StateFlow<UpdateCheckState> = _state.asStateFlow()

    private val _showDialog = MutableStateFlow(false)
    override val showDialog: StateFlow<Boolean> = _showDialog.asStateFlow()

    private val _autoCheckEnabled = MutableStateFlow(preferencesRepository.loadAutoCheckUpdates())
    override val autoCheckEnabled: StateFlow<Boolean> = _autoCheckEnabled.asStateFlow()

    private val _includePrereleases = MutableStateFlow(preferencesRepository.loadIncludePrereleaseUpdates())
    override val includePrereleases: StateFlow<Boolean> = _includePrereleases.asStateFlow()

    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    init {
        createUpdateNotificationChannel()
    }

    override fun setAutoCheckEnabled(enabled: Boolean) {
        preferencesRepository.saveAutoCheckUpdates(enabled)
        _autoCheckEnabled.value = enabled
    }

    override fun setIncludePrereleases(enabled: Boolean) {
        preferencesRepository.saveIncludePrereleaseUpdates(enabled)
        _includePrereleases.value = enabled
        preferencesRepository.saveDismissedUpdateTag(null)
    }

    override fun checkForUpdates(manual: Boolean) {
        val current = _state.value
        if (!manual && !isAutoCheckDue()) {
            val pendingUpdate = when (current) {
                is UpdateCheckState.UpdateAvailable -> current.update
                is UpdateCheckState.ReadyToInstall ->
                    current.update.takeIf { File(current.apkFilePath).exists() }
                else -> null
            }
            if (_autoCheckEnabled.value &&
                pendingUpdate != null &&
                (!pendingUpdate.isPrerelease || _includePrereleases.value)
            ) {
                val dismissedTag = preferencesRepository.loadDismissedUpdateTag()
                if (dismissedTag != pendingUpdate.tagName) {
                    _showDialog.value = true
                }
            }
            return
        }

        if (isActiveDownloadOrInstall(current)) {
            if (manual) _showDialog.value = true
            return
        }
        if (checkJob?.isActive == true) return

        checkJob = scope.launch {
            if (manual) {
                _state.value = UpdateCheckState.Checking
            }
            val result = runCatching {
                GitHubReleaseClient.fetchLatestUpdate(
                    currentVersionName = BuildConfig.VERSION_NAME,
                    includePrereleases = _includePrereleases.value,
                    supportedAbis = Build.SUPPORTED_ABIS.toList()
                )
            }
            result.onSuccess { update ->
                preferencesRepository.saveLastUpdateCheckMs(System.currentTimeMillis())
                val liveState = _state.value
                if (isActiveDownloadOrInstall(liveState)) return@onSuccess
                if (update == null) {
                    if (manual || liveState is UpdateCheckState.UpdateAvailable || liveState is UpdateCheckState.ReadyToInstall) {
                        _state.value = UpdateCheckState.UpToDate
                    }
                } else {
                    val keepDownloaded = liveState is UpdateCheckState.ReadyToInstall &&
                        liveState.update.tagName == update.tagName &&
                        File(liveState.apkFilePath).exists()
                    if (!keepDownloaded) {
                        _state.value = UpdateCheckState.UpdateAvailable(update)
                    }
                    val dismissedTag = preferencesRepository.loadDismissedUpdateTag()
                    if (manual || dismissedTag != update.tagName) {
                        _showDialog.value = true
                    }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (manual && !isActiveDownloadOrInstall(_state.value)) {
                    val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
                    _state.value = UpdateCheckState.Error(
                        context.getString(R.string.updates_error_check_failed, detail)
                    )
                }
            }
        }
    }

    override suspend fun checkForUpdatesInBackgroundIfDue() {
        if (!isAutoCheckDue()) return
        if (!canPostUpdateNotification()) return
        if (isActiveDownloadOrInstall(_state.value)) return

        val result = withTimeoutOrNull(BACKGROUND_CHECK_TIMEOUT_MS) {
            runCatching {
                GitHubReleaseClient.fetchLatestUpdate(
                    currentVersionName = BuildConfig.VERSION_NAME,
                    includePrereleases = _includePrereleases.value,
                    supportedAbis = Build.SUPPORTED_ABIS.toList()
                )
            }
        } ?: return

        val update = result.getOrNull()
        if (result.isFailure) return

        preferencesRepository.saveLastUpdateCheckMs(System.currentTimeMillis())
        if (update == null) return

        val liveState = _state.value
        if (!isActiveDownloadOrInstall(liveState)) {
            val keepDownloaded = liveState is UpdateCheckState.ReadyToInstall &&
                liveState.update.tagName == update.tagName &&
                File(liveState.apkFilePath).exists()
            if (!keepDownloaded) {
                _state.value = UpdateCheckState.UpdateAvailable(update)
            }
        }

        val notifiedTag = preferencesRepository.loadNotifiedUpdateTag()
        val dismissedTag = preferencesRepository.loadDismissedUpdateTag()
        if (notifiedTag != update.tagName && dismissedTag != update.tagName) {
            if (showUpdateAvailableNotification(update)) {
                preferencesRepository.saveNotifiedUpdateTag(update.tagName)
            }
        }
    }

    override fun openUpdateDialogFromNotification() {
        NotificationManagerCompat.from(context).cancel(UPDATE_NOTIFICATION_ID)
        when (_state.value) {
            is UpdateCheckState.UpdateAvailable,
            is UpdateCheckState.Downloading,
            is UpdateCheckState.Verifying,
            is UpdateCheckState.ReadyToInstall -> {
                _showDialog.value = true
            }
            else -> {
                checkForUpdates(manual = true)
            }
        }
    }

    override fun dismissUpdateDialog(rememberDismissedVersion: Boolean) {
        val current = _state.value
        if (rememberDismissedVersion) {
            val tag = when (current) {
                is UpdateCheckState.UpdateAvailable -> current.update.tagName
                is UpdateCheckState.ReadyToInstall -> current.update.tagName
                else -> null
            }
            if (tag != null) {
                preferencesRepository.saveDismissedUpdateTag(tag)
            }
        }
        _showDialog.value = false
    }

    override fun startDownloadAndInstall(update: UpdateInfo) {
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            val updatesDir = File(context.cacheDir, UPDATES_CACHE_DIR).apply { mkdirs() }
            cleanupOldApks(updatesDir)
            val destination = File(updatesDir, update.apkName)

            _state.value = UpdateCheckState.Downloading(
                update = update,
                bytesDownloaded = 0L,
                totalBytes = update.apkSizeBytes
            )

            try {
                GitHubReleaseClient.downloadFile(
                    url = update.apkUrl,
                    destination = destination
                ) { downloaded, total ->
                    val effectiveTotal = if (total > 0L) total else update.apkSizeBytes
                    _state.value = UpdateCheckState.Downloading(
                        update = update,
                        bytesDownloaded = downloaded,
                        totalBytes = effectiveTotal
                    )
                }

                val sha256Url = update.sha256Url
                if (sha256Url == null) {
                    destination.delete()
                    _state.value = UpdateCheckState.Error(
                        context.getString(R.string.updates_error_verification_failed)
                    )
                    _showDialog.value = true
                    return@launch
                }

                _state.value = UpdateCheckState.Verifying(update)
                val verified = GitHubReleaseClient.verifySha256(
                    apkFile = destination,
                    apkName = update.apkName,
                    sha256Url = sha256Url
                )
                if (!verified) {
                    destination.delete()
                    _state.value = UpdateCheckState.Error(
                        context.getString(R.string.updates_error_verification_failed)
                    )
                    _showDialog.value = true
                    return@launch
                }

                _state.value = UpdateCheckState.ReadyToInstall(
                    update = update,
                    apkFilePath = destination.absolutePath
                )
                if (context.packageManager.canRequestPackageInstalls()) {
                    launchInstaller(context)
                } else {
                    _showDialog.value = true
                }
            } catch (e: CancellationException) {
                destination.delete()
                _state.value = UpdateCheckState.UpdateAvailable(update)
                throw e
            } catch (e: Exception) {
                destination.delete()
                val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                _state.value = UpdateCheckState.Error(
                    context.getString(R.string.updates_error_download_failed, detail)
                )
                _showDialog.value = true
            }
        }
    }

    override fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    override fun launchInstaller(context: Context): Boolean {
        val ready = _state.value as? UpdateCheckState.ReadyToInstall ?: return false
        val apkFile = File(ready.apkFilePath)
        if (!apkFile.exists()) {
            _state.value = UpdateCheckState.UpdateAvailable(ready.update)
            return false
        }

        if (!context.packageManager.canRequestPackageInstalls()) {
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(permissionIntent)
            } catch (_: Exception) {
            }
            return false
        }

        return runCatching {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.updateprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            true
        }.getOrElse {
            _state.value = UpdateCheckState.Error(
                this.context.getString(R.string.updates_error_install_failed)
            )
            false
        }
    }

    override fun clearError() {
        if (_state.value is UpdateCheckState.Error) {
            _state.value = UpdateCheckState.Idle
        }
    }

    private fun isActiveDownloadOrInstall(state: UpdateCheckState): Boolean =
        state is UpdateCheckState.Downloading ||
            state is UpdateCheckState.Verifying ||
            (state is UpdateCheckState.ReadyToInstall && _showDialog.value)

    private fun isAutoCheckDue(): Boolean {
        if (!_autoCheckEnabled.value) return false
        val lastCheck = preferencesRepository.loadLastUpdateCheckMs()
        return System.currentTimeMillis() - lastCheck >= AUTO_CHECK_INTERVAL_MS
    }

    private fun cleanupOldApks(updatesDir: File) {
        updatesDir.listFiles()?.forEach { file ->
            if (file.isFile) file.delete()
        }
    }

    private fun createUpdateNotificationChannel() {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            UPDATE_CHANNEL_ID,
            context.getString(R.string.updates_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.updates_channel_description)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun canPostUpdateNotification(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val notificationManagerCompat = NotificationManagerCompat.from(context)
        if (!notificationManagerCompat.areNotificationsEnabled()) return false
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = notificationManager.getNotificationChannel(UPDATE_CHANNEL_ID)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun showUpdateAvailableNotification(update: UpdateInfo): Boolean {
        if (!canPostUpdateNotification()) return false

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AppUpdateManager.EXTRA_OPEN_APP_UPDATE, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            UPDATE_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.updates_notification_title, update.versionName))
            .setContentText(context.getString(R.string.updates_notification_text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
        return true
    }

    private companion object {
        const val AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L
        const val BACKGROUND_CHECK_TIMEOUT_MS = 12_000L
        const val UPDATES_CACHE_DIR = "updates"
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        const val UPDATE_CHANNEL_ID = "app_updates_channel"
        const val UPDATE_NOTIFICATION_ID = 1001
    }
}

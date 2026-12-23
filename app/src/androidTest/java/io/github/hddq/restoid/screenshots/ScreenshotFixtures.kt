package io.github.hddq.restoid.screenshots

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt
import io.github.hddq.restoid.data.BatteryConditionStatus
import io.github.hddq.restoid.data.ChargingState
import io.github.hddq.restoid.data.LocalRepository
import io.github.hddq.restoid.data.NetworkConditionStatus
import io.github.hddq.restoid.data.NetworkTransport
import io.github.hddq.restoid.data.RepositoryBackendType
import io.github.hddq.restoid.data.ResticBinaryManager
import io.github.hddq.restoid.data.ResticState
import io.github.hddq.restoid.data.SnapshotInfo
import io.github.hddq.restoid.data.TriggerConditionStatusSnapshot
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.AppMetadata
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.BackupTag
import io.github.hddq.restoid.model.CalendarBackupMetadata
import io.github.hddq.restoid.model.CallLogsBackupMetadata
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.model.CustomDirectory
import io.github.hddq.restoid.model.CustomDirectoryMetadata
import io.github.hddq.restoid.model.DeviceDataMetadata
import io.github.hddq.restoid.model.MaintenanceConfig
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.model.Schedule
import io.github.hddq.restoid.model.TaskPreset
import io.github.hddq.restoid.model.TriggerConditions
import io.github.hddq.restoid.R
import io.github.hddq.restoid.test.R as TestR
import io.github.hddq.restoid.ui.home.HomeUiState
import io.github.hddq.restoid.ui.home.SnapshotWithMetadata
import io.github.hddq.restoid.ui.presets.PresetsUiState
import io.github.hddq.restoid.ui.runtasks.RunTasksUiState
import io.github.hddq.restoid.ui.schedules.AddEditScheduleUiState
import io.github.hddq.restoid.ui.settings.AddRepoUiState
import io.github.hddq.restoid.ui.shared.AppSortOrder
import io.github.hddq.restoid.ui.shared.BackupTypes
import io.github.hddq.restoid.ui.shared.OperationProgress
import io.github.hddq.restoid.ui.shared.TaskConfigEditorState
import io.github.hddq.restoid.ui.shared.sortBackupDetails
import io.github.hddq.restoid.work.BackupTypeSelection
import io.github.hddq.restoid.work.DeviceDataBackupSelection
import io.github.hddq.restoid.work.RunTasksConfig
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.temporal.ChronoUnit

internal object ScreenshotFixtures {

    const val HOSTNAME = "Pixel 8"
    const val PRIMARY_REPO_KEY = "sftp:backup@nas.home:/backups/restoid"

    private const val MB = 1024L * 1024L
    private const val KB = 1024L

    private val referenceNow: Instant by lazy { Instant.now() }
    private val referenceNowMillis: Long
        get() = referenceNow.toEpochMilli()

    val tags: List<BackupTag> = listOf(
        BackupTag(name = "daily", colorArgb = 0xFF00ACC1.toInt()),
        BackupTag(name = "photos", colorArgb = 0xFF43A047.toInt()),
        BackupTag(name = "manual", colorArgb = 0xFFFB8C00.toInt())
    )

    val tagsByName: Map<String, BackupTag> = tags.associateBy { it.name }

    val repositories: List<LocalRepository> = listOf(
        LocalRepository(
            path = PRIMARY_REPO_KEY,
            backendType = RepositoryBackendType.SFTP,
            name = "Home NAS",
            id = "7f50df75aef74c82b91e04a3d12c9f8b"
        ),
        LocalRepository(
            path = "rclone:nextcloud:Backups/Restoid",
            backendType = RepositoryBackendType.RCLONE,
            name = "Nextcloud",
            id = "3c81a9e42b105f7d6e43a01b89d2c4f6"
        )
    )

    fun bundledBinaryStates(targetContext: Context): Pair<ResticState.Installed, ResticState.Installed> {
        val manager = ResticBinaryManager(targetContext)
        runBlocking { manager.checkResticStatus() }
        val restic = manager.resticState.value as? ResticState.Installed
            ?: error("Bundled restic binary unavailable for screenshots: ${manager.resticState.value}")
        val rclone = manager.rcloneState.value as? ResticState.Installed
            ?: error("Bundled rclone binary unavailable for screenshots: ${manager.rcloneState.value}")
        require(restic.fullVersionOutput.isNotBlank()) { "Bundled restic version output was blank" }
        require(rclone.fullVersionOutput.isNotBlank()) { "Bundled rclone version output was blank" }
        return restic to rclone
    }

    private fun circularIcon(
        testContext: Context,
        resId: Int,
        backgroundColor: Int? = null,
        scale: Float = 1f
    ): Drawable {
        val source = ContextCompat.getDrawable(testContext, resId) ?: return ColorDrawable(Color.DKGRAY)
        val size = 256
        val contentBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(contentBitmap).apply {
            if (backgroundColor != null) {
                drawColor(backgroundColor)
            }
            val scaledSize = (size * scale).roundToInt()
            val offset = (size - scaledSize) / 2
            source.setBounds(offset, offset, offset + scaledSize, offset + scaledSize)
            source.draw(this)
        }

        val outputBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
            shader = BitmapShader(contentBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        Canvas(outputBitmap).drawCircle(size / 2f, size / 2f, size / 2f, paint)
        contentBitmap.recycle()

        return BitmapDrawable(testContext.resources, outputBitmap)
    }

    fun sampleApps(testContext: Context): List<AppInfo> {
        fun icon(
            resId: Int,
            backgroundColor: Int? = null,
            scale: Float = 1f
        ): Drawable = circularIcon(testContext, resId, backgroundColor, scale)

        return listOf(
            AppInfo("Aegis", "com.beemdevelopment.aegis", "3.4.3", 82, icon(TestR.drawable.ic_sample_aegis), listOf("/data/app/com.beemdevelopment.aegis/base.apk"), true, 1700000001000L),
            AppInfo("AntennaPod", "de.danoeh.antennapod", "3.13.0", 3130095, icon(TestR.drawable.ic_sample_antennapod), listOf("/data/app/de.danoeh.antennapod/base.apk"), true, 1700000002000L),
            AppInfo("BasicSync", "com.chiller3.basicsync", "3.29", 204034, icon(TestR.drawable.ic_sample_basicsync), listOf("/data/app/com.chiller3.basicsync/base.apk"), true, 1700000003000L),
            AppInfo("Breezy Weather", "org.breezyweather", "6.2.2_freenet", 60202, icon(TestR.drawable.ic_sample_breezy_weather), listOf("/data/app/org.breezyweather/base.apk"), true, 1700000004000L),
            AppInfo("F-Droid", "org.fdroid.fdroid", "2.0.3", 2000053, icon(TestR.drawable.ic_sample_fdroid, backgroundColor = Color.WHITE, scale = 0.70f), listOf("/data/app/org.fdroid.fdroid/base.apk"), false, 1700000005000L),
            AppInfo("Gadgetbridge", "nodomain.freeyourgadget.gadgetbridge", "2026.11.1", 257, icon(TestR.drawable.ic_sample_gadgetbridge, scale = 1.10f), listOf("/data/app/nodomain.freeyourgadget.gadgetbridge/base.apk"), true, 1700000006000L),
            AppInfo("Immich", "app.alextran.immich", "3.4.2", 3040299, icon(TestR.drawable.ic_sample_immich, backgroundColor = Color.WHITE, scale = 0.72f), listOf("/data/app/app.alextran.immich/base.apk"), true, 1700000007000L),
            AppInfo("KeePassDX", "com.kunzisoft.keepass.libre", "4.5.8", 45800, icon(TestR.drawable.ic_sample_keepassdx), listOf("/data/app/com.kunzisoft.keepass.libre/base.apk"), true, 1700000008000L),
            AppInfo("Navic", "paige.navic", "v1.0.0-beta02", 61, icon(TestR.drawable.ic_sample_navic, scale = 1.50f), listOf("/data/app/paige.navic/base.apk"), true, 1700000009000L),
            AppInfo("Obtainium", "dev.imranr.obtainium.fdroid", "1.7.4", 23623, icon(TestR.drawable.ic_sample_obtainium, backgroundColor = Color.WHITE, scale = 1.46f), listOf("/data/app/dev.imranr.obtainium.fdroid/base.apk"), true, 1700000010000L),
            AppInfo("Organic Maps", "app.organicmaps", "2026.11.11-39-FDroid", 26111139, icon(TestR.drawable.ic_sample_organic_maps), listOf("/data/app/app.organicmaps/base.apk"), true, 1700000011000L),
            AppInfo("Thunderbird", "net.thunderbird.android", "25.0", 34, icon(TestR.drawable.ic_sample_thunderbird, backgroundColor = Color.WHITE, scale = 0.84f), listOf("/data/app/net.thunderbird.android/base.apk"), false, 1700000012000L)
        )
    }

    private data class SampleAppBackupSpec(
        val packageName: String,
        val apkSize: Long,
        val dataSize: Long,
        val userDeSize: Long
    ) {
        val totalSize: Long
            get() = apkSize + dataSize + userDeSize

        val detailedSizes: Map<String, Long>
            get() = mapOf(
                "apk" to apkSize,
                "data" to dataSize,
                "user_de" to userDeSize
            )
    }

    private val snap1AppSpecs: List<SampleAppBackupSpec> = listOf(
        SampleAppBackupSpec("paige.navic", apkSize = 38 * MB, dataSize = 7 * MB, userDeSize = 1 * MB),
        SampleAppBackupSpec("app.organicmaps", apkSize = 31 * MB, dataSize = 6 * MB, userDeSize = 1 * MB),
        SampleAppBackupSpec("app.alextran.immich", apkSize = 25 * MB, dataSize = 6 * MB, userDeSize = 1 * MB),
        SampleAppBackupSpec("com.kunzisoft.keepass.libre", apkSize = 20 * MB, dataSize = 3 * MB, userDeSize = 1 * MB),
        SampleAppBackupSpec("de.danoeh.antennapod", apkSize = 14 * MB, dataSize = 4 * MB, userDeSize = 1 * MB),
        SampleAppBackupSpec("org.breezyweather", apkSize = 12 * MB, dataSize = 3 * MB, userDeSize = 1 * MB),
        SampleAppBackupSpec("nodomain.freeyourgadget.gadgetbridge", apkSize = 10 * MB, dataSize = 3 * MB, userDeSize = 1 * MB),
        SampleAppBackupSpec("com.chiller3.basicsync", apkSize = 8 * MB, dataSize = 2 * MB, userDeSize = 1 * MB),
        SampleAppBackupSpec("dev.imranr.obtainium.fdroid", apkSize = 6 * MB, dataSize = 1536 * KB, userDeSize = 512 * KB),
        SampleAppBackupSpec("com.beemdevelopment.aegis", apkSize = 4 * MB, dataSize = 540 * KB, userDeSize = 180 * KB)
    )

    private val snap1CustomDirectories: Map<String, CustomDirectoryMetadata> = mapOf(
        "/storage/emulated/0/Documents" to CustomDirectoryMetadata(size = 148 * MB, isDirectory = true),
        "/storage/emulated/0/backups/gadgetbridge" to CustomDirectoryMetadata(size = 64 * MB, isDirectory = true)
    )

    private val snap1DeviceData: DeviceDataMetadata = DeviceDataMetadata(
        contacts = ContactsBackupMetadata(count = 248, size = 1840 * KB, path = "device_data/contacts.vcf"),
        callLogs = CallLogsBackupMetadata(count = 412, size = 320 * KB, path = "device_data/call_logs.json"),
        calendar = CalendarBackupMetadata(count = 86, size = 512 * KB, path = "device_data/calendars.ics", calendarCount = 3)
    )

    private val snap1TotalBytes: Long =
        snap1AppSpecs.sumOf { it.totalSize } +
            snap1CustomDirectories.values.sumOf { it.size } +
            (snap1DeviceData.contacts?.size ?: 0L) +
            (snap1DeviceData.callLogs?.size ?: 0L) +
            (snap1DeviceData.calendar?.size ?: 0L)

    fun homeUiState(testContext: Context, resticState: ResticState): HomeUiState {
        val apps = sampleApps(testContext)
        val now = referenceNow
        val (snap1Info, snap1Metadata, snap1Details) = snapshotDetailsData(testContext)

        val snap1Id = snap1Info.id
        val snap2Id = "dc648eda9b3102f8c7a4e5b1903d4f8a21c7e9045a1b6d3c8e2f4a7b9c0d1e2f"
        val snap3Id = "8f3b19c04e72a6d51b8c9f0e2a4d6c8b1e3f5a7c9d0b2e4f6a8c1d3e5f7a9b0c"

        val snap1Apps = snap1Details.map { it.appInfo }

        // Older incremental "daily" snapshots retained under the Tasks forget policy
        // (keep last 5, daily 7, weekly 4, monthly 6).
        val olderDailySnapshots = listOf(
            "a4e91c7b3d820f6e1c5a9b4d7e2f8a0c3b6d9e1f4a7c2b5d8e0f3a6c9b1d4e7f" to 1L,
            "f7b204d9c1e83a5b6d0f2e4a8c1b3d5e7f9a0c2b4d6e8f1a3c5b7d9e0f2a4c6b" to 2L,
            "c3d85e16a7b94f2c0e1d3a5b7c9e2f4a6b8d0e1c3f5a7b9d2e4c6f8a0b1d3e5f" to 3L,
            "5b91a4e2d6c83f0a1b7e9d2c4f6a8b0d3e5c7f9a1b2d4e6c8f0a3b5d7e9c1f2a" to 4L,
            "9e4c72b1f3a85d0e6c2b4a7f9d1e3c5b8a0f2d4e6c8b1a3f5d7e9c0b2a4f6d8e" to 5L,
            "1d6f83a5c9e24b7d0a3f5c8e1b4d6f9a2c5e7b0d3f6a8c1e4b7d9f0a2c5e8b1d" to 6L,
            "7c2a95e4b1d86f3a0c5e7b9d2f4a6c8e1b3d5f7a9c0e2b4d6f8a1c3e5b7d9f0a" to 13L,
            "4a8e19d7f2c53b6e0a4d8f1c3b5e7a9d2c4f6b8e0a1d3c5f7b9e2a4d6c8f0b1e" to 20L,
            "e6b340c8a9f12d7e5b0c3a6f8d1e4b7c9a2f5d8e0b3c6a9f1d4e7b0c2a5f8d1e" to 27L,
            "3f7d28a1e5c94b6f0d2a5e8c1b4f7d9a3c6e0b2f5d8a1c4e7b9f0d3a6c8e1b4f" to 35L,
            "b8c561e9d2a47f3b0e6c8d1a4f7b9e2c5d8a0f3b6e9c1d4a7f0b2e5c8d1a4f7b" to 65L
        ).map { (id, daysAgo) ->
            SnapshotWithMetadata(
                snapshotInfo = snap1Info.copy(
                    id = id,
                    time = now.minus(daysAgo, ChronoUnit.DAYS).minus(12, ChronoUnit.MINUTES).toString()
                ),
                metadata = snap1Metadata
            )
        }

        val snap3Apps = listOf(
            apps.first { it.packageName == "paige.navic" },
            apps.first { it.packageName == "com.beemdevelopment.aegis" },
            apps.first { it.packageName == "com.kunzisoft.keepass.libre" },
            apps.first { it.packageName == "net.thunderbird.android" },
            apps.first { it.packageName == "org.fdroid.fdroid" }
        )

        val snap1 = SnapshotWithMetadata(
            snapshotInfo = snap1Info,
            metadata = snap1Metadata
        )

        val snap2 = SnapshotWithMetadata(
            snapshotInfo = SnapshotInfo(
                id = snap2Id,
                time = now.minus(1, ChronoUnit.DAYS).minus(2, ChronoUnit.HOURS).toString(),
                paths = listOf("/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Pictures/Screenshots"),
                tags = listOf("restoid", "photos"),
                hostname = HOSTNAME
            ),
            metadata = RestoidMetadata(
                apps = emptyMap(),
                customDirectories = mapOf(
                    "/storage/emulated/0/DCIM/Camera" to CustomDirectoryMetadata(size = 4280 * MB, isDirectory = true),
                    "/storage/emulated/0/Pictures/Screenshots" to CustomDirectoryMetadata(size = 312 * MB, isDirectory = true)
                )
            )
        )

        val snap3 = SnapshotWithMetadata(
            snapshotInfo = SnapshotInfo(
                id = snap3Id,
                time = now.minus(3, ChronoUnit.DAYS).toString(),
                paths = listOf("/data/user/0", "/storage/emulated/0/Documents"),
                tags = listOf("restoid", "manual"),
                hostname = HOSTNAME
            ),
            metadata = RestoidMetadata(
                apps = snap3Apps.associate { app ->
                    app.packageName to AppMetadata(
                        size = 12 * MB,
                        types = listOf("apk", "data", "permissions"),
                        versionCode = app.versionCode,
                        versionName = app.versionName,
                        appName = app.name
                    )
                },
                customDirectories = mapOf(
                    "/storage/emulated/0/Documents" to CustomDirectoryMetadata(size = 142 * MB, isDirectory = true)
                ),
                deviceData = DeviceDataMetadata(
                    contacts = ContactsBackupMetadata(count = 245, size = 1810 * KB, path = "device_data/contacts.vcf")
                )
            )
        )

        val snapshots = listOf(snap1, snap2, snap3) + olderDailySnapshots

        return HomeUiState(
            snapshotsWithMetadata = snapshots,
            appInfoMap = buildMap {
                put(snap1Id, snap1Apps)
                olderDailySnapshots.forEach { put(it.snapshotInfo.id, snap1Apps) }
                put(snap2Id, emptyList())
                put(snap3Id, snap3Apps)
            },
            selectedRepo = PRIMARY_REPO_KEY,
            resticState = resticState,
            isRepoReady = true,
            repoTagsByName = tagsByName
        )
    }

    fun snapshotDetailsData(testContext: Context): Triple<SnapshotInfo, RestoidMetadata, List<BackupDetail>> {
        val appsByPackage = sampleApps(testContext).associateBy { it.packageName }

        val snapshot = SnapshotInfo(
            id = "21aac4a1c455944fdf902abbe174ccb61377b798a28c7c85b70febf1c94d1368",
            time = referenceNow.minus(12, ChronoUnit.MINUTES).toString(),
            paths = listOf(
                "/data/user/0",
                "/storage/emulated/0/Documents",
                "/storage/emulated/0/backups/gadgetbridge"
            ),
            tags = listOf("restoid", "daily"),
            hostname = HOSTNAME
        )

        val backupDetails = sortBackupDetails(
            details = snap1AppSpecs.map { spec ->
                val app = appsByPackage.getValue(spec.packageName)
                BackupDetail(
                    appInfo = app,
                    backedUpItems = listOf("APK", "Data", "Device Protected Data", "Permissions"),
                    versionName = app.versionName,
                    versionCode = app.versionCode,
                    backupSize = spec.totalSize,
                    isDowngrade = false,
                    isInstalled = true,
                    detailedSizes = spec.detailedSizes
                )
            },
            order = AppSortOrder.SIZE_DESCENDING
        )

        val metadata = RestoidMetadata(
            apps = backupDetails.associate { detail ->
                detail.appInfo.packageName to AppMetadata(
                    size = detail.backupSize ?: 0L,
                    types = listOf("apk", "data", "user_de", "permissions"),
                    versionCode = detail.versionCode ?: 1L,
                    versionName = detail.versionName ?: "1.0",
                    appName = detail.appInfo.name,
                    detailedSizes = detail.detailedSizes
                )
            },
            customDirectories = snap1CustomDirectories,
            deviceData = snap1DeviceData
        )

        return Triple(snapshot, metadata, backupDetails)
    }

    fun taskPresets(): List<TaskPreset> {
        val nowMs = referenceNowMillis
        return listOf(
            TaskPreset(
                id = "preset-nightly",
                name = "Nightly Full Backup",
                config = RunTasksConfig(
                    backupEnabled = true,
                    backupTypes = BackupTypeSelection(),
                    selectedPackageNames = listOf(
                        "com.beemdevelopment.aegis",
                        "de.danoeh.antennapod",
                        "com.chiller3.basicsync",
                        "org.breezyweather",
                        "nodomain.freeyourgadget.gadgetbridge",
                        "app.alextran.immich",
                        "com.kunzisoft.keepass.libre",
                        "paige.navic",
                        "dev.imranr.obtainium.fdroid",
                        "app.organicmaps"
                    ),
                    customDirectories = listOf("/storage/emulated/0/Documents", "/storage/emulated/0/backups/gadgetbridge"),
                    excludedCustomDirectories = listOf("/data/user/0/paige.navic/files/downloads"),
                    deviceData = DeviceDataBackupSelection(contacts = true, callLogs = true, calendar = true),
                    forgetSnapshots = true,
                    pruneRepo = false,
                    checkRepo = true,
                    keepLast = 5,
                    keepDaily = 7,
                    keepWeekly = 4,
                    keepMonthly = 6,
                    forgetAllHosts = true,
                    backupTags = listOf("daily")
                ),
                lastRunTimestamp = nowMs - 12 * 60 * 1000L
            ),
            TaskPreset(
                id = "preset-photos",
                name = "Photos & Media",
                config = RunTasksConfig(
                    backupEnabled = false,
                    customDirectories = listOf("/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Pictures/Screenshots"),
                    backupTags = listOf("photos")
                ),
                lastRunTimestamp = nowMs - 26 * 60 * 60 * 1000L
            ),
            TaskPreset(
                id = "preset-maintenance",
                name = "Weekly Maintenance",
                config = RunTasksConfig(
                    backupEnabled = false,
                    unlockRepo = true,
                    forgetSnapshots = true,
                    pruneRepo = true,
                    checkRepo = true,
                    readData = false,
                    keepLast = 5,
                    keepDaily = 7,
                    keepWeekly = 4,
                    keepMonthly = 6
                ),
                lastRunTimestamp = nowMs - 4 * 24 * 60 * 60 * 1000L
            )
        )
    }

    fun runTasksUiState(testContext: Context): RunTasksUiState {
        val apps = sampleApps(testContext)
        val presets = taskPresets()

        val editor = TaskConfigEditorState(
            apps = apps,
            isLoadingApps = false,
            backupEnabled = true,
            backupTypes = BackupTypes(),
            customDirectoriesBackupEnabled = true,
            deviceDataBackupEnabled = true,
            contactsBackupEnabled = true,
            callLogsBackupEnabled = true,
            calendarBackupEnabled = true,
            messagesBackupEnabled = true,
            customDirectories = listOf(
                CustomDirectory("/storage/emulated/0/Documents", isSelected = true),
                CustomDirectory("/storage/emulated/0/backups/gadgetbridge", isSelected = true)
            ),
            excludedCustomDirectories = listOf(
                CustomDirectory("/storage/emulated/0/Documents/.trash", isSelected = true)
            ),
            maintenance = MaintenanceConfig(
                unlockRepo = false,
                forgetSnapshots = true,
                pruneRepo = false,
                checkRepo = true,
                keepLast = 5,
                keepDaily = 7,
                keepWeekly = 4,
                keepMonthly = 6,
                forgetAllHosts = true
            ),
            backupTags = listOf("daily"),
            availableTags = tags
        )

        return RunTasksUiState(
            editor = editor,
            availablePresets = presets,
            selectedPresetId = presets.first().id
        )
    }

    fun presetsUiState(): PresetsUiState {
        val presets = taskPresets()
        val nowMs = referenceNowMillis
        val schedules = mapOf(
            "preset-nightly" to listOf(
                Schedule(
                    id = "sched-nightly",
                    presetId = "preset-nightly",
                    name = "Nightly",
                    intervalHours = 24,
                    triggerConditions = TriggerConditions(
                        requireBatteryNotLow = true,
                        requireCharging = true,
                        requireUnmeteredNetwork = true
                    ),
                    lastRunTimestamp = nowMs - 12 * 60 * 1000L
                )
            ),
            "preset-maintenance" to listOf(
                Schedule(
                    id = "sched-weekly",
                    presetId = "preset-maintenance",
                    name = "Weekly Prune",
                    intervalHours = 168,
                    lastRunTimestamp = nowMs - 4 * 24 * 60 * 60 * 1000L
                )
            )
        )
        return PresetsUiState(
            presets = presets,
            schedulesByPresetId = schedules,
            selectedRepoKey = PRIMARY_REPO_KEY,
            isLoading = false,
            isOperationRunning = false
        )
    }

    fun editScheduleUiState(): Pair<AddEditScheduleUiState, TriggerConditionStatusSnapshot> {
        val presets = taskPresets()
        val state = AddEditScheduleUiState(
            id = "sched-nightly",
            presetId = presets.first().id,
            name = "Nightly",
            intervalHours = 24,
            isEnabled = true,
            triggerConditions = TriggerConditions(
                requireBatteryNotLow = true,
                requireCharging = true,
                requireUnmeteredNetwork = true
            ),
            lastRunTimestamp = referenceNowMillis - 12 * 60 * 1000L,
            availablePresets = presets
        )
        val conditionStatus = TriggerConditionStatusSnapshot(
            battery = BatteryConditionStatus(
                levelPercent = 94,
                isBatteryNotLow = true,
                chargingState = ChargingState.NOT_CHARGING
            ),
            network = NetworkConditionStatus(
                isConnected = true,
                isUnmetered = true,
                transport = NetworkTransport.WIFI
            )
        )
        return state to conditionStatus
    }

    fun operationProgress(context: Context): OperationProgress {
        val stagePercentage = 0.62f
        val totalFiles = 4270
        val filesProcessed = (totalFiles * stagePercentage).roundToInt()
        val totalBytes = snap1TotalBytes
        val bytesProcessed = (totalBytes * stagePercentage).toLong()
        return OperationProgress(
            stageTitle = context.getString(R.string.backup_stage_running, 2, 5),
            overallPercentage = (1f + stagePercentage) / 5f,
            stagePercentage = stagePercentage,
            totalFiles = totalFiles,
            filesProcessed = filesProcessed,
            totalBytes = totalBytes,
            bytesProcessed = bytesProcessed,
            currentFile = "/data/user/0/paige.navic/databases/navic.db",
            elapsedTime = 18L,
            isFinished = false
        )
    }

    fun addRepoDialogState(): AddRepoUiState = AddRepoUiState(
        backendType = RepositoryBackendType.LOCAL,
        path = "/storage/emulated/0/Restoid",
        password = "",
        savePassword = true,
        showDialog = true
    )
}

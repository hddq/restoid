package io.github.hddq.restoid.ui.shared

import android.graphics.drawable.ColorDrawable
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.work.BackupTypeSelection
import io.github.hddq.restoid.work.DeviceDataBackupSelection
import io.github.hddq.restoid.work.RunTasksConfig
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Opening a saved preset in the editor and saving it unchanged must not lose or alter any setting. */
class TaskConfigEditorRoundTripTest {

    private fun apps(vararg packages: String) = packages.map {
        AppInfo(name = it, packageName = it, versionName = "1", versionCode = 1, icon = ColorDrawable(), apkPaths = emptyList(), firstInstallTime = 0)
    }

    private val defaultTypes = BackupTypeSelection(noBackupData = true, externalData = true, obb = true, media = true, networkPolicy = true, softwareKeys = true)
    private val overrideTypes = BackupTypeSelection(apk = false, deviceProtectedData = false, permissions = false, ssaid = false, media = true)
    private val systemDefaultTypes = BackupTypeSelection(apk = false, data = false, ssaid = false, obb = true, media = true)
    private val systemOverrideTypes = BackupTypeSelection(apk = false, ssaid = false, accessibility = false, externalData = true)

    /** In canonical form: sorted package lists, sanitized tags, and an override for every selected system app. */
    private val selectAllConfig = RunTasksConfig(
        backupEnabled = true, backupTypes = defaultTypes, selectAllApps = true,
        excludedPackageNames = listOf("c", "gone.excluded"),
        appBackupTypes = mapOf("b" to overrideTypes, "gone" to overrideTypes),
        appExcludedPaths = mapOf("a" to listOf("/data/user/0/a/cache")),
        systemAppsBackupEnabled = true, systemAppsBackupTypes = systemDefaultTypes,
        selectedSystemPackageNames = listOf("s.gone", "s1", "s2"),
        systemAppBackupTypes = mapOf("s.gone" to systemOverrideTypes, "s1" to systemOverrideTypes, "s2" to systemDefaultTypes),
        systemAppExcludedPaths = mapOf("s1" to listOf("/data/user/0/s1/cache")),
        customDirectories = listOf("/storage/emulated/0/DCIM"),
        excludedCustomDirectories = listOf("/storage/emulated/0/DCIM/.thumbnails"),
        excludedCustomPatterns = listOf(".stversions/", "*.img"),
        deviceData = DeviceDataBackupSelection(
            contacts = true, selectAllContactAccounts = false, selectedContactAccountKeys = setOf("account"),
            callLogs = true, messages = true, includeMms = false,
            calendar = true, selectAllCalendars = false, selectedCalendarKeys = setOf("calendar"),
            healthConnect = true, androidSettings = true, wifiNetworks = true, wallpaper = true
        ),
        softkeystoreIdentity = true, backupTags = listOf("weekly"),
        unlockRepo = true, forgetSnapshots = true, pruneRepo = true, checkRepo = true, readData = true,
        keepLast = 1, keepDaily = 2, keepWeekly = 3, keepMonthly = 4, keepYearly = 5,
        forgetAllHosts = false, forgetHosts = listOf("host-a", "host-b"), forgetTags = listOf("daily"),
        forgetGroupByHost = false, forgetGroupByTags = false
    )

    /** "gone" is selected but not installed right now and must not be dropped. */
    private val selectedAppsConfig = selectAllConfig.copy(
        selectAllApps = false, selectedPackageNames = listOf("a", "b", "gone"), excludedPackageNames = emptyList(),
        appBackupTypes = mapOf("a" to defaultTypes, "b" to overrideTypes, "gone" to overrideTypes),
        appExcludedPaths = mapOf("a" to listOf("/data/user/0/a/cache"), "gone" to listOf("/data/user/0/gone/cache"))
    )

    @Test
    fun `a fully populated config survives the editor unchanged`() {
        listOf(selectAllConfig, selectedAppsConfig).forEach { config ->
            listOf(true, false).forEach { systemAppsLoaded ->
                val editor = TaskConfigEditorState(
                    hasLoadedSystemApps = systemAppsLoaded,
                    systemApps = if (systemAppsLoaded) apps("s1", "s2", "s3") else emptyList()
                )
                val saved = editor.withAppliedRunTasksConfig(config, apps("a", "b", "c")).toRunTasksConfig()
                assertEquals("system apps loaded: $systemAppsLoaded", config, saved)
            }
        }
    }

    @Test
    fun `an app deselected in the editor stays deselected after it is uninstalled`() {
        val editor = TaskConfigEditorState().withAppliedRunTasksConfig(selectedAppsConfig, apps("a", "b", "c"))
        val deselected = toggleBackupAppsSelectionInState(editor, setOf("b"))
        val saved = deselected.copy(apps = deselected.apps.filterNot { it.packageName == "b" }).toRunTasksConfig()
        assertEquals(listOf("a", "gone"), saved.selectedPackageNames)
    }

    @Test
    fun `changing the types of all selected apps includes selected apps that are not installed`() {
        val editor = TaskConfigEditorState().withAppliedRunTasksConfig(selectedAppsConfig, apps("a", "b", "c"))
        val saved = setSelectedBackupAppsTypesInState(editor, systemOverrideTypes.toUiModel()).toRunTasksConfig()
        assertEquals(setOf("a", "b", "gone"), saved.appBackupTypes.keys)
        assertTrue(saved.appBackupTypes.values.all { it == systemOverrideTypes })
    }

    /** Fails when a field is added to [RunTasksConfig] but left at its default in both fixtures. */
    @Test
    fun `fixtures set every config field`() {
        val defaults = RunTasksConfig()
        RunTasksConfig::class.java.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }.forEach { field ->
            val getter = RunTasksConfig::class.java.getMethod("get" + field.name.replaceFirstChar { it.uppercase() })
            assertTrue(field.name, listOf(selectAllConfig, selectedAppsConfig).any { getter.invoke(it) != getter.invoke(defaults) })
        }
    }
}

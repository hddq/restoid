package io.github.hddq.restoid.ui.shared

import android.graphics.drawable.ColorDrawable
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.CustomDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupAppFilterTest {

    private fun sampleApp(
        packageName: String,
        name: String = packageName,
        isSelected: Boolean = true
    ): AppInfo = AppInfo(
        name = name,
        packageName = packageName,
        versionName = "1.0",
        versionCode = 1L,
        icon = ColorDrawable(),
        apkPaths = emptyList(),
        isSelected = isSelected,
        firstInstallTime = 0L
    )

    @Test
    fun `filter state toggles selection mutually exclusively and tracks active state`() {
        val initial = BackupAppFilter()
        assertFalse(initial.isActive)

        val selected = initial.toggleSelection(BackupSelectionFilter.SELECTED)
        assertTrue(selected.isActive)
        assertEquals(BackupSelectionFilter.SELECTED, selected.selection)

        val notSelected = selected.toggleSelection(BackupSelectionFilter.NOT_SELECTED)
        assertEquals(BackupSelectionFilter.NOT_SELECTED, notSelected.selection)

        val clearedSelection = notSelected.toggleSelection(BackupSelectionFilter.NOT_SELECTED)
        assertEquals(null, clearedSelection.selection)
        assertFalse(clearedSelection.isActive)

        val customOnly = clearedSelection.toggleCustomSettingsOnly()
        assertTrue(customOnly.isActive)
        assertTrue(customOnly.customSettingsOnly)

        val combined = customOnly.toggleSelection(BackupSelectionFilter.SELECTED)
        assertEquals(BackupSelectionFilter.SELECTED, combined.selection)
        assertTrue(combined.customSettingsOnly)
    }

    @Test
    fun `filterBackupApps combines selection and custom settings criteria`() {
        val defaultTypes = BackupTypes()
        val customTypes = defaultTypes.copy(externalData = true)
        val apps = listOf(
            sampleApp("com.selected.default", isSelected = true),
            sampleApp("com.selected.equalmap", isSelected = true),
            sampleApp("com.selected.customtype", isSelected = true),
            sampleApp("com.selected.excludedpath", isSelected = true),
            sampleApp("com.unselected.default", isSelected = false),
            sampleApp("com.unselected.customtype", isSelected = false),
            sampleApp("com.unselected.excludedpath", isSelected = false)
        )
        val appBackupTypes = mapOf(
            "com.selected.equalmap" to defaultTypes,
            "com.selected.customtype" to customTypes,
            "com.unselected.customtype" to customTypes
        )
        val appExcludedPaths = mapOf(
            "com.selected.default" to emptyList(),
            "com.selected.excludedpath" to listOf(
                CustomDirectory("/data/user/0/com.selected.excludedpath/cache", isSelected = true)
            ),
            "com.unselected.excludedpath" to listOf(
                CustomDirectory("/data/user/0/com.unselected.excludedpath/tmp", isSelected = false)
            )
        )

        assertEquals(
            apps.map { it.packageName },
            filterBackupApps(apps, BackupAppFilter(), appBackupTypes, defaultTypes, appExcludedPaths).map { it.packageName }
        )

        assertEquals(
            listOf(
                "com.selected.default",
                "com.selected.equalmap",
                "com.selected.customtype",
                "com.selected.excludedpath"
            ),
            filterBackupApps(
                apps,
                BackupAppFilter(selection = BackupSelectionFilter.SELECTED),
                appBackupTypes,
                defaultTypes,
                appExcludedPaths
            ).map { it.packageName }
        )

        assertEquals(
            listOf(
                "com.unselected.default",
                "com.unselected.customtype",
                "com.unselected.excludedpath"
            ),
            filterBackupApps(
                apps,
                BackupAppFilter(selection = BackupSelectionFilter.NOT_SELECTED),
                appBackupTypes,
                defaultTypes,
                appExcludedPaths
            ).map { it.packageName }
        )

        assertEquals(
            listOf(
                "com.selected.customtype",
                "com.selected.excludedpath",
                "com.unselected.customtype",
                "com.unselected.excludedpath"
            ),
            filterBackupApps(
                apps,
                BackupAppFilter(customSettingsOnly = true),
                appBackupTypes,
                defaultTypes,
                appExcludedPaths
            ).map { it.packageName }
        )

        assertEquals(
            listOf("com.selected.customtype", "com.selected.excludedpath"),
            filterBackupApps(
                apps,
                BackupAppFilter(
                    selection = BackupSelectionFilter.SELECTED,
                    customSettingsOnly = true
                ),
                appBackupTypes,
                defaultTypes,
                appExcludedPaths
            ).map { it.packageName }
        )

        assertEquals(
            listOf("com.unselected.customtype", "com.unselected.excludedpath"),
            filterBackupApps(
                apps,
                BackupAppFilter(
                    selection = BackupSelectionFilter.NOT_SELECTED,
                    customSettingsOnly = true
                ),
                appBackupTypes,
                defaultTypes,
                appExcludedPaths
            ).map { it.packageName }
        )
    }

    @Test
    fun `filtered toggle all preserves hidden app selection when selectAllApps is false`() {
        val state = TaskConfigEditorState(
            selectAllApps = false,
            apps = listOf(
                sampleApp("com.filtered.a", isSelected = true),
                sampleApp("com.filtered.b", isSelected = false),
                sampleApp("com.hidden.c", isSelected = true),
                sampleApp("com.hidden.d", isSelected = false)
            )
        )
        val filteredPackages = setOf("com.filtered.a", "com.filtered.b")

        val afterSelect = toggleBackupAppsSelectionInState(state, filteredPackages)
        assertEquals(
            mapOf(
                "com.filtered.a" to true,
                "com.filtered.b" to true,
                "com.hidden.c" to true,
                "com.hidden.d" to false
            ),
            afterSelect.apps.associate { it.packageName to it.isSelected }
        )

        val afterDeselect = toggleBackupAppsSelectionInState(afterSelect, filteredPackages)
        assertEquals(
            mapOf(
                "com.filtered.a" to false,
                "com.filtered.b" to false,
                "com.hidden.c" to true,
                "com.hidden.d" to false
            ),
            afterDeselect.apps.associate { it.packageName to it.isSelected }
        )
    }

    @Test
    fun `filtered toggle all keeps excludedPackageNames consistent when selectAllApps is true`() {
        val state = TaskConfigEditorState(
            selectAllApps = true,
            excludedPackageNames = setOf("com.filtered.b", "com.hidden.d", "com.uninstalled.u"),
            apps = listOf(
                sampleApp("com.filtered.a", isSelected = true),
                sampleApp("com.filtered.b", isSelected = false),
                sampleApp("com.hidden.c", isSelected = true),
                sampleApp("com.hidden.d", isSelected = false)
            )
        )
        val filteredPackages = setOf("com.filtered.a", "com.filtered.b")

        val afterSelect = toggleBackupAppsSelectionInState(state, filteredPackages)
        assertEquals(
            mapOf(
                "com.filtered.a" to true,
                "com.filtered.b" to true,
                "com.hidden.c" to true,
                "com.hidden.d" to false
            ),
            afterSelect.apps.associate { it.packageName to it.isSelected }
        )
        assertEquals(
            setOf("com.hidden.d", "com.uninstalled.u"),
            afterSelect.excludedPackageNames
        )

        val afterDeselect = toggleBackupAppsSelectionInState(afterSelect, filteredPackages)
        assertEquals(
            mapOf(
                "com.filtered.a" to false,
                "com.filtered.b" to false,
                "com.hidden.c" to true,
                "com.hidden.d" to false
            ),
            afterDeselect.apps.associate { it.packageName to it.isSelected }
        )
        assertEquals(
            setOf("com.filtered.a", "com.filtered.b", "com.hidden.d", "com.uninstalled.u"),
            afterDeselect.excludedPackageNames
        )
    }

    @Test
    fun `filtered bulk backup types updates only selected filtered apps and preserves default`() {
        val defaultTypes = BackupTypes()
        val updatedTypes = defaultTypes.copy(obb = true, media = true)
        val state = TaskConfigEditorState(
            backupTypes = defaultTypes,
            apps = listOf(
                sampleApp("com.filtered.selected", isSelected = true),
                sampleApp("com.filtered.unselected", isSelected = false),
                sampleApp("com.hidden.selected", isSelected = true)
            ),
            appBackupTypes = mapOf(
                "com.filtered.selected" to defaultTypes,
                "com.filtered.unselected" to defaultTypes,
                "com.hidden.selected" to defaultTypes
            )
        )

        val filteredPackages = setOf("com.filtered.selected", "com.filtered.unselected")
        val updatedFiltered = setSelectedBackupAppsTypesInState(state, updatedTypes, filteredPackages)

        assertEquals(defaultTypes, updatedFiltered.backupTypes)
        assertEquals(updatedTypes, updatedFiltered.appBackupTypes["com.filtered.selected"])
        assertEquals(defaultTypes, updatedFiltered.appBackupTypes["com.filtered.unselected"])
        assertEquals(defaultTypes, updatedFiltered.appBackupTypes["com.hidden.selected"])

        val updatedUnfiltered = setSelectedBackupAppsTypesInState(state, updatedTypes, null)
        assertEquals(updatedTypes, updatedUnfiltered.backupTypes)
        assertEquals(updatedTypes, updatedUnfiltered.appBackupTypes["com.filtered.selected"])
        assertEquals(defaultTypes, updatedUnfiltered.appBackupTypes["com.filtered.unselected"])
        assertEquals(updatedTypes, updatedUnfiltered.appBackupTypes["com.hidden.selected"])
    }

    @Test
    fun `toggle all populates missing backup types while preserving custom overrides`() {
        val defaultTypes = BackupTypes()
        val customTypes = defaultTypes.copy(obb = true)
        val apps = List(50) { i -> sampleApp("com.example.app$i", isSelected = false) }
        val state = TaskConfigEditorState(
            backupTypes = defaultTypes,
            apps = apps,
            appBackupTypes = mapOf("com.example.app5" to customTypes)
        )

        val updated = toggleBackupAppsSelectionInState(state)
        assertEquals(50, updated.appBackupTypes.size)
        assertEquals(customTypes, updated.appBackupTypes["com.example.app5"])
        assertEquals(defaultTypes, updated.appBackupTypes["com.example.app0"])
        assertTrue(updated.apps.all { it.isSelected })
    }

    @Test
    fun `hasTaskConfigChanges handles same ref, reordered identical apps, and selection changes`() {
        val apps = listOf(
            sampleApp("com.a", isSelected = true),
            sampleApp("com.b", isSelected = false),
            sampleApp("com.c", isSelected = true)
        )
        val initial = TaskConfigEditorState(apps = apps)

        assertFalse(hasTaskConfigChanges(initial, initial))
        assertFalse(hasTaskConfigChanges(initial.copy(), initial))
        assertFalse(hasTaskConfigChanges(initial.copy(apps = apps.reversed()), initial))
        assertTrue(
            hasTaskConfigChanges(
                initial.copy(apps = apps.map { if (it.packageName == "com.b") it.copy(isSelected = true) else it }),
                initial
            )
        )
        assertTrue(
            hasTaskConfigChanges(
                initial.copy(apps = apps.reversed().map { if (it.packageName == "com.a") it.copy(isSelected = false) else it }),
                initial
            )
        )
    }
}

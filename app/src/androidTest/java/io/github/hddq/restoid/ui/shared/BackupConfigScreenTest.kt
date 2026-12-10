package io.github.hddq.restoid.ui.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.ui.theme.RestoidTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupConfigScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleApps(): List<AppInfo> {
        val icon = InstrumentationRegistry.getInstrumentation().targetContext.packageManager.defaultActivityIcon
        return listOf(
            AppInfo(
                name = "Signal",
                packageName = "org.thoughtcrime.securesms",
                versionName = "1.0",
                versionCode = 1L,
                icon = icon,
                apkPaths = emptyList(),
                isSelected = true,
                firstInstallTime = 100L
            ),
            AppInfo(
                name = "KeePassDX",
                packageName = "com.kunzisoft.keepass.free",
                versionName = "1.0",
                versionCode = 1L,
                icon = icon,
                apkPaths = emptyList(),
                isSelected = false,
                firstInstallTime = 200L
            ),
            AppInfo(
                name = "AntennaPod",
                packageName = "de.danoeh.antennapod",
                versionName = "1.0",
                versionCode = 1L,
                icon = icon,
                apkPaths = emptyList(),
                isSelected = true,
                firstInstallTime = 300L
            )
        )
    }

    @Test
    fun searchFiltersApps_togglingPreservesHiddenSelections_andClearRestoresList() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val searchHint = context.getString(R.string.search_apps_hint)
        val clearSearchCd = context.getString(R.string.cd_clear_search)
        val toggleAllText = context.getString(R.string.toggle_all)
        val includeNewAppsText = context.getString(R.string.backup_include_new_apps_title)

        var apps by mutableStateOf(sampleApps())

        composeTestRule.setContent {
            RestoidTheme(dynamicColor = false) {
                BackupConfigScreen(
                    isLoadingApps = false,
                    apps = apps,
                    appBackupTypes = emptyMap(),
                    backupTypes = BackupTypes(),
                    onRefreshApps = {},
                    onToggleAllApps = { _ -> },
                    onToggleAppSelection = { packageName ->
                        apps = apps.map { app ->
                            if (app.packageName == packageName) app.copy(isSelected = !app.isSelected) else app
                        }
                    },
                    onSetSelectedAppsBackupTypes = { _, _ -> },
                    onSetAppBackupTypes = { _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithText(searchHint).performTextInput("keepass")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("KeePassDX").assertIsDisplayed()
        composeTestRule.onNodeWithText("Signal").assertDoesNotExist()
        composeTestRule.onNodeWithText("AntennaPod").assertDoesNotExist()
        composeTestRule.onNodeWithText(toggleAllText).assertDoesNotExist()
        composeTestRule.onNodeWithText(includeNewAppsText).assertDoesNotExist()

        composeTestRule.onNode(isToggleable()).assertIsOff().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(isToggleable()).assertIsOn()

        composeTestRule.onNodeWithContentDescription(clearSearchCd).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(toggleAllText).assertIsDisplayed()
        composeTestRule.onNodeWithText("Signal").assertIsDisplayed()
        composeTestRule.onNodeWithText("KeePassDX").assertIsDisplayed()
        composeTestRule.onNodeWithText("AntennaPod").assertIsDisplayed()
        assertEquals(
            mapOf(
                "org.thoughtcrime.securesms" to true,
                "com.kunzisoft.keepass.free" to true,
                "de.danoeh.antennapod" to true
            ),
            apps.associate { it.packageName to it.isSelected }
        )
    }

    @Test
    fun searchWithNoMatches_showsEmptyStateAndHidesBulkControls() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val searchHint = context.getString(R.string.search_apps_hint)
        val emptyText = context.getString(R.string.search_apps_empty)
        val toggleAllText = context.getString(R.string.toggle_all)
        val includeNewAppsText = context.getString(R.string.backup_include_new_apps_title)

        composeTestRule.setContent {
            RestoidTheme(dynamicColor = false) {
                BackupConfigScreen(
                    isLoadingApps = false,
                    apps = sampleApps(),
                    appBackupTypes = emptyMap(),
                    backupTypes = BackupTypes(),
                    onRefreshApps = {},
                    onToggleAllApps = { _ -> },
                    onToggleAppSelection = {},
                    onSetSelectedAppsBackupTypes = { _, _ -> },
                    onSetAppBackupTypes = { _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithText(searchHint).performTextInput("no-such-app")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(emptyText).assertIsDisplayed()
        composeTestRule.onNodeWithText(toggleAllText).assertDoesNotExist()
        composeTestRule.onNodeWithText(includeNewAppsText).assertDoesNotExist()
    }
}

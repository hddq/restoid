package io.github.hddq.restoid.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hddq.restoid.R
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupDetail
import io.github.hddq.restoid.model.CallLogsBackupMetadata
import io.github.hddq.restoid.model.ContactsBackupMetadata
import io.github.hddq.restoid.model.DeviceDataMetadata
import io.github.hddq.restoid.model.MessagesBackupMetadata
import io.github.hddq.restoid.model.RestoidMetadata
import io.github.hddq.restoid.ui.restore.RestoreUiState
import io.github.hddq.restoid.ui.theme.RestoidTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestoreScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun missingSnapshotSectionsAreDisabledAndCannotNavigateOrToggle() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val appsTitle = context.getString(R.string.run_tasks_applications)
        val softkeystoreIdentityTitle = context.getString(R.string.run_tasks_softkeystore_identity)
        val softkeystoreInfoTitle = context.getString(R.string.softkeystore_info_what_title)
        val customDirsTitle = context.getString(R.string.run_tasks_custom_directories)
        val deviceDataTitle = context.getString(R.string.run_tasks_device_data)

        var appsNavigated = false
        var customDirsNavigated = false
        var deviceDataNavigated = false
        var appsToggled = false
        var softkeystoreIdentityToggled = false
        var customDirsToggled = false
        var deviceDataToggled = false

        composeTestRule.setContent {
            RestoidTheme(dynamicColor = false) {
                RestoreContent(
                    uiState = RestoreUiState(isLoading = false),
                    hasRoot = true,
                    hasShizuku = false,
                    hasContactsPermissions = true,
                    hasCallLogsPermissions = true,
                    hasCalendarPermissions = true,
                    onRestoreAppsEnabledChange = { appsToggled = true },
                    onRestoreSoftkeystoreIdentityEnabledChange = { softkeystoreIdentityToggled = true },
                    onRestoreCustomDirectoriesEnabledChange = { customDirsToggled = true },
                    onRestoreDeviceDataEnabledChange = { deviceDataToggled = true },
                    onNavigateToAppsConfig = { appsNavigated = true },
                    onNavigateToCustomDirectoriesConfig = { customDirsNavigated = true },
                    onNavigateToDeviceDataConfig = { deviceDataNavigated = true }
                )
            }
        }

        composeTestRule.onNodeWithText(appsTitle).assertIsNotEnabled().performClick()
        composeTestRule.onNodeWithText(softkeystoreIdentityTitle).assertIsNotEnabled().performClick()
        composeTestRule.onNodeWithText(customDirsTitle).assertIsNotEnabled().performClick()
        composeTestRule.onNodeWithText(deviceDataTitle).assertIsNotEnabled().performClick()
        composeTestRule.waitForIdle()

        assertFalse(appsNavigated)
        assertFalse(customDirsNavigated)
        assertFalse(deviceDataNavigated)
        assertFalse(appsToggled)
        assertFalse(softkeystoreIdentityToggled)
        assertFalse(customDirsToggled)
        assertFalse(deviceDataToggled)
        composeTestRule.onNodeWithText(softkeystoreInfoTitle).assertDoesNotExist()
    }

    @Test
    fun deviceDataRowShowsSelectedBackupTypeNamesInsteadOfCountsAndSizes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val expectedSubtitle = listOf(
            context.getString(R.string.device_data_contacts),
            context.getString(R.string.device_data_call_logs),
            context.getString(R.string.device_data_messages)
        ).joinToString(", ")

        val metadata = RestoidMetadata(
            apps = emptyMap(),
            deviceData = DeviceDataMetadata(
                contacts = ContactsBackupMetadata(count = 12, size = 4096L, path = "/staging/contacts"),
                callLogs = CallLogsBackupMetadata(count = 5, size = 1024L, path = "/staging/call_logs"),
                messages = MessagesBackupMetadata(smsCount = 66, size = 38_000L, path = "/staging/messages")
            )
        )

        composeTestRule.setContent {
            RestoidTheme(dynamicColor = false) {
                RestoreContent(
                    uiState = RestoreUiState(
                        isLoading = false,
                        metadata = metadata,
                        restoreDeviceDataEnabled = true,
                        restoreContactsEnabled = true,
                        restoreCallLogsEnabled = true,
                        restoreMessagesEnabled = true
                    ),
                    hasRoot = false,
                    hasShizuku = false,
                    hasContactsPermissions = true,
                    hasCallLogsPermissions = true,
                    hasCalendarPermissions = true,
                    onRestoreAppsEnabledChange = {},
                    onRestoreSoftkeystoreIdentityEnabledChange = {},
                    onRestoreCustomDirectoriesEnabledChange = {},
                    onRestoreDeviceDataEnabledChange = {},
                    onNavigateToAppsConfig = {},
                    onNavigateToCustomDirectoriesConfig = {},
                    onNavigateToDeviceDataConfig = {}
                )
            }
        }

        composeTestRule.onNodeWithText(expectedSubtitle).assertIsDisplayed()
        composeTestRule.onNodeWithText("66 messages", substring = true).assertDoesNotExist()
    }

    @Test
    fun loadingStateHidesTaskRowsUntilSnapshotLoads() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val appsTitle = context.getString(R.string.run_tasks_applications)

        val defaultState = RestoreUiState()
        assertFalse(defaultState.restoreAppsEnabled)

        composeTestRule.setContent {
            RestoidTheme(dynamicColor = false) {
                RestoreContent(
                    uiState = defaultState,
                    hasRoot = true,
                    hasShizuku = false,
                    hasContactsPermissions = true,
                    hasCallLogsPermissions = true,
                    hasCalendarPermissions = true,
                    onRestoreAppsEnabledChange = {},
                    onRestoreSoftkeystoreIdentityEnabledChange = {},
                    onRestoreCustomDirectoriesEnabledChange = {},
                    onRestoreDeviceDataEnabledChange = {},
                    onNavigateToAppsConfig = {},
                    onNavigateToCustomDirectoriesConfig = {},
                    onNavigateToDeviceDataConfig = {}
                )
            }
        }

        composeTestRule.onNodeWithText(appsTitle).assertDoesNotExist()
    }

    @Test
    fun appsRowWithoutRootCanBeToggledOffAndThenBecomesDisabled() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val appsTitle = context.getString(R.string.run_tasks_applications)
        val rootDeniedSubtitle = context.getString(R.string.root_access_denied)

        val detail = BackupDetail(
            appInfo = AppInfo(
                name = "Sample",
                packageName = "com.example.sample",
                versionName = "1.0",
                versionCode = 1L,
                icon = context.packageManager.defaultActivityIcon,
                apkPaths = emptyList(),
                isSelected = true,
                firstInstallTime = 0L
            ),
            backedUpItems = listOf("APK"),
            versionName = "1.0",
            versionCode = 1L,
            backupSize = 1024L,
            isDowngrade = false,
            isInstalled = false
        )

        var restoreAppsEnabled by mutableStateOf(true)
        var appsNavigated = false

        composeTestRule.setContent {
            RestoidTheme(dynamicColor = false) {
                RestoreContent(
                    uiState = RestoreUiState(
                        isLoading = false,
                        backupDetails = listOf(detail),
                        restoreAppsEnabled = restoreAppsEnabled
                    ),
                    hasRoot = false,
                    hasShizuku = false,
                    hasContactsPermissions = true,
                    hasCallLogsPermissions = true,
                    hasCalendarPermissions = true,
                    onRestoreAppsEnabledChange = { restoreAppsEnabled = it },
                    onRestoreSoftkeystoreIdentityEnabledChange = {},
                    onRestoreCustomDirectoriesEnabledChange = {},
                    onRestoreDeviceDataEnabledChange = {},
                    onNavigateToAppsConfig = { appsNavigated = true },
                    onNavigateToCustomDirectoriesConfig = {},
                    onNavigateToDeviceDataConfig = {}
                )
            }
        }

        composeTestRule.onNodeWithText(rootDeniedSubtitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(appsTitle).assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertFalse(appsNavigated)
        assertFalse(restoreAppsEnabled)
        composeTestRule.onNodeWithText(appsTitle).assertIsNotEnabled()
    }
}

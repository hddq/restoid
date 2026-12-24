package io.github.hddq.restoid.model

import android.graphics.drawable.Drawable

data class AppInfo(
    val name: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val icon: Drawable,
    val apkPaths: List<String>,
    val isSelected: Boolean = true,
    val firstInstallTime: Long,
    val isSystemApp: Boolean = false,
    val isLaunchable: Boolean = true,
    val isArchived: Boolean = false,
    /** Keys whose data won't survive a restore: hardware keys, or keys of unknown kind without the softkeystore module. */
    val hasKeystoreKeys: Boolean = false,
    /** Software keys from the softkeystore module, which can be backed up and restored with the app. */
    val hasSoftwareKeys: Boolean = false
) {
    /** Warn when restored data may not decrypt: hardware keys, or software keys left out of [softwareKeysIncluded]. */
    fun keystoreWarning(dataIncluded: Boolean, softwareKeysIncluded: Boolean): Boolean =
        dataIncluded && (hasKeystoreKeys || (hasSoftwareKeys && !softwareKeysIncluded))

    /** All of the app's keys are software keys and they travel with its data. */
    fun softwareKeysBackedUp(dataIncluded: Boolean, softwareKeysIncluded: Boolean): Boolean =
        dataIncluded && hasSoftwareKeys && !hasKeystoreKeys && softwareKeysIncluded
}

package io.github.hddq.restoid.ui.shared

import io.github.hddq.restoid.work.BackupTypeSelection
import kotlinx.serialization.Serializable

@Serializable
data class BackupTypes(
    val apk: Boolean = true,
    val data: Boolean = true,
    val deviceProtectedData: Boolean = true,
    val noBackupData: Boolean = false,
    val externalData: Boolean = false,
    val obb: Boolean = false,
    val media: Boolean = false,
    val permissions: Boolean = true,
    val specialAccess: Boolean = true,
    val accessibility: Boolean = true,
    val networkPolicy: Boolean = true,
    val ssaid: Boolean = true,
    val softwareKeys: Boolean = false
) {
    fun toSelection(): BackupTypeSelection {
        return BackupTypeSelection(
            apk = apk,
            data = data,
            deviceProtectedData = deviceProtectedData,
            noBackupData = noBackupData,
            externalData = externalData,
            obb = obb,
            media = media,
            permissions = permissions,
            specialAccess = specialAccess,
            accessibility = accessibility,
            networkPolicy = networkPolicy,
            ssaid = ssaid,
            softwareKeys = softwareKeys
        )
    }

    fun anyEnabled(): Boolean {
        return apk || data || deviceProtectedData || externalData || obb || media ||
            permissions || specialAccess || accessibility || networkPolicy || ssaid || softwareKeys
    }

    /** Keystore-encrypted app data lives in the app's private storage (data and device protected data). */
    fun includesKeystoreData(): Boolean = data || deviceProtectedData

    fun forSystemApp(): BackupTypes =
        if (apk || ssaid || softwareKeys) copy(apk = false, ssaid = false, softwareKeys = false) else this
}

fun BackupTypeSelection.toUiModel(): BackupTypes {
    return BackupTypes(
        apk = apk,
        data = data,
        deviceProtectedData = deviceProtectedData,
        noBackupData = noBackupData,
        externalData = externalData,
        obb = obb,
        media = media,
        permissions = permissions,
        specialAccess = specialAccess,
        accessibility = accessibility,
        networkPolicy = networkPolicy,
        ssaid = ssaid,
        softwareKeys = softwareKeys
    )
}

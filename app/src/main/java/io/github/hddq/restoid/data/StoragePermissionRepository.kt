package io.github.hddq.restoid.data

import android.content.Context
import android.os.Build
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class StoragePermissionState {
    object Granted : StoragePermissionState()
    object Denied : StoragePermissionState()
    object NotRequested : StoragePermissionState()
}

class StoragePermissionRepository(private val context: Context) {
    private val _permissionState = MutableStateFlow<StoragePermissionState>(StoragePermissionState.NotRequested)
    val permissionState = _permissionState.asStateFlow()

    fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            // Android 10 (API 29) has no all-files access permission; check legacy write storage permission
            // (WRITE_EXTERNAL_STORAGE covers both backup reads and OBB/custom-folder restores).
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    fun checkPermissionStatus() {
        _permissionState.value = if (hasStoragePermission()) {
            StoragePermissionState.Granted
        } else {
            StoragePermissionState.Denied
        }
    }
}

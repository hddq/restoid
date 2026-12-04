package io.github.hddq.restoid.data

import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

enum class ShizukuAccessState {
    Unavailable,
    PermissionRequired,
    Denied,
    Granted
}

class ShizukuRepository(
    private val isBinderAlive: () -> Boolean = { runCatching { Shizuku.pingBinder() }.getOrDefault(false) },
    private val isPreV11: () -> Boolean = { runCatching { Shizuku.isPreV11() }.getOrDefault(true) },
    private val checkSelfPermission: () -> Int = {
        runCatching { Shizuku.checkSelfPermission() }.getOrDefault(PackageManager.PERMISSION_DENIED)
    },
    private val shouldShowRationale: () -> Boolean = {
        runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
    },
    private val launchPermissionRequest: (Int) -> Unit = { requestCode ->
        try {
            Shizuku.requestPermission(requestCode)
        } catch (_: Throwable) {
            // Binder may die between status check and permission request.
        }
    },
    registerListeners: Boolean = true
) {
    private val _accessState = MutableStateFlow(ShizukuAccessState.Unavailable)
    val accessState: StateFlow<ShizukuAccessState> = _accessState.asStateFlow()

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        _accessState.value = ShizukuAccessState.Unavailable
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == PERMISSION_REQUEST_CODE) {
            onPermissionResult(grantResult)
        }
    }

    init {
        if (registerListeners) {
            try {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionResultListener)
            } catch (_: Throwable) {
                // Ignore if Shizuku runtime is unavailable in the current environment.
            }
        }
        refreshStatus()
    }

    fun refreshStatus(): ShizukuAccessState {
        val nextState = when {
            !isBinderAlive() || isPreV11() -> ShizukuAccessState.Unavailable
            checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> ShizukuAccessState.Granted
            shouldShowRationale() -> ShizukuAccessState.Denied
            else -> ShizukuAccessState.PermissionRequired
        }
        _accessState.value = nextState
        return nextState
    }

    fun requestPermission() {
        if (refreshStatus() == ShizukuAccessState.PermissionRequired) {
            launchPermissionRequest(PERMISSION_REQUEST_CODE)
        }
    }

    internal fun onBinderReceived() {
        refreshStatus()
    }

    internal fun onBinderDead() {
        _accessState.value = ShizukuAccessState.Unavailable
    }

    internal fun onPermissionResult(grantResult: Int) {
        if (grantResult == PackageManager.PERMISSION_GRANTED && isBinderAlive() && !isPreV11()) {
            _accessState.value = ShizukuAccessState.Granted
        } else {
            refreshStatus()
        }
    }

    companion object {
        internal const val PERMISSION_REQUEST_CODE = 1001
    }
}

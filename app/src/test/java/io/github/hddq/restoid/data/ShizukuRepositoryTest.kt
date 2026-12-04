package io.github.hddq.restoid.data

import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuRepositoryTest {

    @Test
    fun refreshStatus_whenBinderDead_isUnavailable() {
        val repo = ShizukuRepository(
            isBinderAlive = { false },
            isPreV11 = { false },
            checkSelfPermission = { PackageManager.PERMISSION_GRANTED },
            shouldShowRationale = { false },
            launchPermissionRequest = {},
            registerListeners = false
        )

        assertEquals(ShizukuAccessState.Unavailable, repo.accessState.value)
    }

    @Test
    fun refreshStatus_whenPreV11_isUnavailable() {
        val repo = ShizukuRepository(
            isBinderAlive = { true },
            isPreV11 = { true },
            checkSelfPermission = { PackageManager.PERMISSION_GRANTED },
            shouldShowRationale = { false },
            launchPermissionRequest = {},
            registerListeners = false
        )

        assertEquals(ShizukuAccessState.Unavailable, repo.accessState.value)
    }

    @Test
    fun refreshStatus_whenGranted_isGranted() {
        val repo = ShizukuRepository(
            isBinderAlive = { true },
            isPreV11 = { false },
            checkSelfPermission = { PackageManager.PERMISSION_GRANTED },
            shouldShowRationale = { false },
            launchPermissionRequest = {},
            registerListeners = false
        )

        assertEquals(ShizukuAccessState.Granted, repo.accessState.value)
    }

    @Test
    fun refreshStatus_whenNotGrantedAndNoRationale_isPermissionRequired() {
        val repo = ShizukuRepository(
            isBinderAlive = { true },
            isPreV11 = { false },
            checkSelfPermission = { PackageManager.PERMISSION_DENIED },
            shouldShowRationale = { false },
            launchPermissionRequest = {},
            registerListeners = false
        )

        assertEquals(ShizukuAccessState.PermissionRequired, repo.accessState.value)
    }

    @Test
    fun refreshStatus_whenNotGrantedAndRationaleRequired_isDenied() {
        val repo = ShizukuRepository(
            isBinderAlive = { true },
            isPreV11 = { false },
            checkSelfPermission = { PackageManager.PERMISSION_DENIED },
            shouldShowRationale = { true },
            launchPermissionRequest = {},
            registerListeners = false
        )

        assertEquals(ShizukuAccessState.Denied, repo.accessState.value)
    }

    @Test
    fun requestPermission_launchesOnlyWhenPermissionRequired() {
        var binderAlive = true
        var permission = PackageManager.PERMISSION_DENIED
        var rationale = false
        val requestedCodes = mutableListOf<Int>()

        val repo = ShizukuRepository(
            isBinderAlive = { binderAlive },
            isPreV11 = { false },
            checkSelfPermission = { permission },
            shouldShowRationale = { rationale },
            launchPermissionRequest = { requestedCodes.add(it) },
            registerListeners = false
        )

        repo.requestPermission()
        assertEquals(listOf(ShizukuRepository.PERMISSION_REQUEST_CODE), requestedCodes)

        rationale = true
        repo.requestPermission()
        assertEquals(1, requestedCodes.size)

        rationale = false
        permission = PackageManager.PERMISSION_GRANTED
        repo.requestPermission()
        assertEquals(1, requestedCodes.size)

        permission = PackageManager.PERMISSION_DENIED
        binderAlive = false
        repo.requestPermission()
        assertEquals(1, requestedCodes.size)
    }

    @Test
    fun binderAndPermissionCallbacks_updateState() {
        var binderAlive = false
        var permission = PackageManager.PERMISSION_DENIED
        var rationale = false

        val repo = ShizukuRepository(
            isBinderAlive = { binderAlive },
            isPreV11 = { false },
            checkSelfPermission = { permission },
            shouldShowRationale = { rationale },
            launchPermissionRequest = {},
            registerListeners = false
        )
        assertEquals(ShizukuAccessState.Unavailable, repo.accessState.value)

        binderAlive = true
        repo.onBinderReceived()
        assertEquals(ShizukuAccessState.PermissionRequired, repo.accessState.value)

        permission = PackageManager.PERMISSION_GRANTED
        repo.onPermissionResult(PackageManager.PERMISSION_GRANTED)
        assertEquals(ShizukuAccessState.Granted, repo.accessState.value)

        repo.onBinderDead()
        assertEquals(ShizukuAccessState.Unavailable, repo.accessState.value)

        binderAlive = true
        permission = PackageManager.PERMISSION_DENIED
        rationale = true
        repo.onPermissionResult(PackageManager.PERMISSION_DENIED)
        assertEquals(ShizukuAccessState.Denied, repo.accessState.value)
    }
}

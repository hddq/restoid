package io.github.hddq.restoid.data

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class RootRepository(
    private val loadPersistedHasRoot: () -> Boolean = { false },
    private val savePersistedHasRoot: (Boolean) -> Unit = {},
    private val isShellBusy: () -> Boolean = { false },
    private val cachedShellIsRoot: () -> Boolean? = { Shell.getCachedShell()?.isRoot },
    private val closeCachedShell: () -> Unit = { runCatching { Shell.getCachedShell()?.close() } },
    private val probeRootShell: () -> Boolean = { runCatching { Shell.getShell().isRoot }.getOrDefault(false) },
    private val checkMutex: Mutex = Mutex()
) {
    private val _hasRoot = MutableStateFlow(loadPersistedHasRoot())
    val hasRoot = _hasRoot.asStateFlow()

    /** Called for every new libsu shell, so root state follows shells the app already opens. */
    fun onShellCreated(isRoot: Boolean) {
        if (_hasRoot.value != isRoot) {
            _hasRoot.value = isRoot
            savePersistedHasRoot(isRoot)
        }
    }

    suspend fun checkRootAccess() {
        checkMutex.withLock {
            if (isShellBusy()) {
                val cached = cachedShellIsRoot()
                if (cached != null && cached != _hasRoot.value) {
                    _hasRoot.value = cached
                    savePersistedHasRoot(cached)
                }
                return
            }

            val granted = withContext(Dispatchers.IO) {
                try {
                    closeCachedShell()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                runCatching { probeRootShell() }.getOrDefault(false)
            }
            _hasRoot.value = granted
            savePersistedHasRoot(granted)
        }
    }
}

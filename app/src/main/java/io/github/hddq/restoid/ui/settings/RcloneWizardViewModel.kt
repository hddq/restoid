package io.github.hddq.restoid.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hddq.restoid.data.RcloneConfigurator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RcloneWizardUiState(
    val remoteName: String = "",
    val isNewRemote: Boolean = true,
    val providers: List<RcloneConfigurator.Provider> = emptyList(),
    val providerQuery: String = "",
    val selectedProvider: String? = null,
    /** Questions answered so far plus the current one; empty while picking the name and type. */
    val steps: List<RcloneConfigurator.Step> = emptyList(),
    val previousAnswers: List<String> = emptyList(),
    val answer: String = "",
    val isBusy: Boolean = false,
    val authUrl: String? = null,
    /** Set once the screen opened [authUrl], so recreation or an app-lock unlock doesn't open it again. */
    val isAuthUrlOpened: Boolean = false,
    val error: String? = null,
    val isTesting: Boolean = false,
    /** Set when the saved remote failed its connection test. */
    val testError: String? = null,
    val isFinished: Boolean = false
) {
    val currentOption: RcloneConfigurator.Option? get() = steps.lastOrNull()?.option
}

/** Steps through rclone's config questions for one remote; [existingRemote] null creates a new one. */
class RcloneWizardViewModel(
    private val configurator: RcloneConfigurator,
    existingRemote: String?,
    private val takenNames: Set<String>
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        RcloneWizardUiState(remoteName = existingRemote.orEmpty(), isNewRemote = existingRemote == null)
    )
    val uiState = _uiState.asStateFlow()

    private var job: Job? = null

    init {
        if (existingRemote == null) {
            launchRclone { _uiState.update { it.copy(providers = configurator.providers()) } }
        } else {
            launchRclone { showStep(configurator.edit(existingRemote)) }
        }
    }

    fun isNameTaken(name: String): Boolean = name.trim() in takenNames

    fun onRemoteNameChange(name: String) = _uiState.update { it.copy(remoteName = name, error = null) }

    fun onProviderQueryChange(query: String) = _uiState.update { it.copy(providerQuery = query) }

    fun onProviderSelected(name: String) = _uiState.update { it.copy(selectedProvider = name) }

    fun onAnswerChange(answer: String) = _uiState.update { it.copy(answer = answer) }

    fun next() {
        val state = _uiState.value
        val step = state.steps.lastOrNull()
        if (step == null) {
            val type = state.selectedProvider ?: return
            _uiState.update { it.copy(remoteName = it.remoteName.trim()) }
            launchRclone { showStep(configurator.create(_uiState.value.remoteName, type)) }
            return
        }
        val option = step.option ?: return
        launchRclone {
            val result = when {
                !option.isPassword -> state.answer
                // Keep the stored (already obscured) password when the field is left empty.
                state.answer.isEmpty() -> option.value
                else -> configurator.obscure(state.answer)
            }
            val nextStep = configurator.answer(state.remoteName, step.state, result, ::onAuthUrl)
            showStep(nextStep, answered = state.answer)
        }
    }

    /** rclone keeps no session state, so going back only re-shows the previous question. */
    fun back() {
        _uiState.update {
            it.copy(
                steps = it.steps.dropLast(1),
                answer = it.previousAnswers.last(),
                previousAnswers = it.previousAnswers.dropLast(1),
                error = null
            )
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** Re-runs the questions for the saved remote after a failed connection test. */
    fun editAfterFailedTest() {
        _uiState.update {
            it.copy(isNewRemote = false, steps = emptyList(), previousAnswers = emptyList(), testError = null)
        }
        launchRclone { showStep(configurator.edit(_uiState.value.remoteName)) }
    }

    fun finish() = _uiState.update { it.copy(isFinished = true) }

    private suspend fun showStep(step: RcloneConfigurator.Step, answered: String? = null) {
        val option = step.option
        if (option == null) {
            when {
                step.error == null -> testConnection()
                // rclone reports an error with no question; an empty answer continues to the next one.
                step.state.isNotEmpty() -> {
                    val next = configurator.answer(_uiState.value.remoteName, step.state, "", ::onAuthUrl)
                    showStep(next.copy(error = next.error ?: step.error), answered)
                }
                else -> _uiState.update { it.copy(testError = step.error) }
            }
            return
        }
        _uiState.update {
            when {
                // rclone re-asks the same state when it rejects an answer; replace instead of stacking it.
                it.steps.lastOrNull()?.state == step.state ->
                    it.copy(steps = it.steps.dropLast(1) + step, error = step.error)
                else -> it.copy(
                    steps = it.steps + step,
                    previousAnswers = if (answered != null) it.previousAnswers + answered else it.previousAnswers,
                    answer = if (option.isPassword) "" else option.value,
                    error = step.error
                )
            }
        }
    }

    fun onAuthUrlOpened() = _uiState.update { it.copy(isAuthUrlOpened = true) }

    private fun onAuthUrl(url: String) = _uiState.update { it.copy(authUrl = url, isAuthUrlOpened = false) }

    private suspend fun testConnection() {
        _uiState.update { it.copy(isTesting = true) }
        val error = try {
            configurator.test(_uiState.value.remoteName)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: e.toString()
        }
        _uiState.update { if (error == null) it.copy(isFinished = true) else it.copy(testError = error) }
    }

    private fun launchRclone(block: suspend () -> Unit) {
        job = viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: e.toString()) }
            } finally {
                _uiState.update { it.copy(isBusy = false, isTesting = false, authUrl = null) }
            }
        }
    }
}

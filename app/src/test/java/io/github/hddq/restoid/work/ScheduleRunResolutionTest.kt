package io.github.hddq.restoid.work

import io.github.hddq.restoid.data.LocalRepository
import io.github.hddq.restoid.model.Schedule
import io.github.hddq.restoid.model.TaskPreset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleRunResolutionTest {

    private val repo = LocalRepository(path = "/backup/a", name = "RepoA", id = "repo-a")
    private val preset = TaskPreset(id = "p-1", name = "Nightly", config = RunTasksConfig())
    private val schedule = Schedule(id = "s-1", presetId = "p-1", intervalHours = 24)

    private suspend fun resolve(
        repository: LocalRepository? = repo,
        schedules: List<Schedule> = listOf(schedule),
        presets: List<TaskPreset> = listOf(preset)
    ) = resolveScheduleRun(
        repository = repository,
        scheduleId = schedule.id,
        loadSchedules = { if (it == "repo-a") schedules else emptyList() },
        loadPresets = { if (it == "repo-a") presets else emptyList() }
    )

    @Test
    fun resolvesReadyRun() = runTest {
        assertEquals(ScheduleRunResolution.Ready("repo-a", schedule, preset), resolve())
    }

    @Test
    fun missingRepositoryIsReported() = runTest {
        assertEquals(ScheduleRunResolution.RepositoryNotFound, resolve(repository = null))
    }

    @Test
    fun missingOrUnreadableScheduleIsReported() = runTest {
        assertEquals(ScheduleRunResolution.ScheduleNotFound, resolve(schedules = emptyList()))
    }

    @Test
    fun disabledScheduleIsNoOpEvenWithoutPreset() = runTest {
        val disabled = schedule.copy(isEnabled = false)
        assertEquals(ScheduleRunResolution.Disabled, resolve(schedules = listOf(disabled), presets = emptyList()))
    }

    @Test
    fun missingOrUnreadablePresetIsReported() = runTest {
        assertEquals(ScheduleRunResolution.PresetNotFound(schedule), resolve(presets = emptyList()))
    }
}

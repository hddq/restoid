package io.github.hddq.restoid.data

import kotlinx.serialization.Serializable

@Serializable
enum class OperationTrigger {
    MANUAL,
    SCHEDULED,
    EXTERNAL_INTENT
}

@Serializable
enum class OperationStatus {
    SUCCESS,
    FAILED,
    CANCELLED
}

@Serializable
enum class OperationAction {
    BACKUP,
    RESTORE,
    UNLOCK,
    FORGET,
    PRUNE,
    CHECK,
    FORGET_SNAPSHOT,
    CHANGE_PASSWORD
}

@Serializable
data class OperationLogEntry(
    val id: String,
    val operationType: OperationType,
    val trigger: OperationTrigger,
    val status: OperationStatus,
    val actions: List<OperationAction> = emptyList(),
    val scheduleName: String? = null,
    val presetName: String? = null,
    val repositoryName: String? = null,
    val repositoryKey: String? = null,
    val startTimeMillis: Long,
    val endTimeMillis: Long = System.currentTimeMillis(),
    val durationSeconds: Long = 0L,
    val stageTitle: String,
    val summary: String,
    val error: String? = null
)

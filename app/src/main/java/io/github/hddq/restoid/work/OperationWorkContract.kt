package io.github.hddq.restoid.work

import io.github.hddq.restoid.data.OperationType

object OperationWorkContract {
    const val UNIQUE_WORK_NAME = "restoid_heavy_operation"
    const val TAG_HEAVY_OPERATION = "restoid_heavy_operation"

    const val INPUT_OPERATION_TYPE = "input_operation_type"
    const val INPUT_REQUEST_ID = "input_request_id"

    fun parseOperationType(raw: String?): OperationType? {
        return raw?.let { value -> runCatching { OperationType.valueOf(value) }.getOrNull() }
    }
}

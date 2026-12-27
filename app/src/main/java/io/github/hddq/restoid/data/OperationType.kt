package io.github.hddq.restoid.data

import androidx.annotation.StringRes
import io.github.hddq.restoid.R

enum class OperationType(@StringRes val labelRes: Int) {
    BACKUP(R.string.operation_backup),
    RUN_TASKS(R.string.operation_run_tasks),
    RESTORE(R.string.operation_restore),
    MAINTENANCE(R.string.operation_maintenance)
}

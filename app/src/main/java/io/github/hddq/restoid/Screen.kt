package io.github.hddq.restoid

sealed class Screen(val route: String, val titleRes: Int) {
    object Welcome : Screen("welcome", R.string.welcome_title)
    object Home : Screen("home", R.string.screen_home)
    object Presets : Screen("presets", R.string.screen_presets)
    object Schedules : Screen("schedules", R.string.screen_schedules)
    object Settings : Screen("settings", R.string.screen_settings)
    object RunTasks : Screen("run_tasks", R.string.screen_tasks)
    object SnapshotDetails : Screen("snapshot_details", R.string.screen_snapshot_details)
    object Restore : Screen("restore", R.string.screen_restore)
    object Licenses : Screen("licenses", R.string.screen_licenses)
    object OperationProgress : Screen("operation_progress", R.string.screen_operation_progress)
    object OperationLogs : Screen("operation_logs", R.string.screen_operation_logs)
    object Shell : Screen("shell", R.string.screen_shell)
    object RepositoryForm : Screen("repository_form", R.string.dialog_add_repository_title)
    object RcloneRemotes : Screen("rclone_remotes", R.string.rclone_remotes_title)
    object RcloneRemoteWizard : Screen("rclone_remote_wizard", R.string.rclone_remote_new)
    object RcloneConfigEditor : Screen("rclone_config_editor", R.string.rclone_config_edit)
}

package io.github.hddq.restoid.work

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupOutcomeClassifierTest {

    private data class Case(
        val name: String,
        val exitCode: Int,
        val stdout: List<String> = emptyList(),
        val stderr: List<String> = emptyList(),
        val success: Boolean,
        val errors: List<String> = emptyList()
    )

    private val status =
        """{"message_type":"status","percent_done":0.5,"total_files":4,"files_done":2,"total_bytes":4096,"bytes_done":2048}"""
    private val verbose =
        """{"message_type":"verbose_status","action":"new","item":"/data/user/0/com.example/files/a.txt","duration":0.01,"data_size":12,"metadata_size":0,"total_files":0}"""
    private val summary =
        """{"message_type":"summary","files_new":2,"files_changed":0,"data_added":2048,"total_files_processed":4,"total_bytes_processed":4096,"total_duration":1.5,"snapshot_id":"0123456789abcdef"}"""
    private val safeError =
        """{"message_type":"error","error":{"message":"failed to read extended attribute user.serial: operation not supported"},"during":"archival","item":"/data/user/0"}"""
    private val unreadableFile =
        """{"message_type":"error","error":{"message":"open /data/user/0/com.example/files/b.db: permission denied"},"during":"archival","item":"/data/user/0/com.example/files/b.db"}"""
    private val serialOnOtherItem =
        """{"message_type":"error","error":{"message":"failed to read extended attribute user.serial: operation not supported"},"during":"archival","item":"/data/user/10"}"""
    private val otherErrorOnUser0 =
        """{"message_type":"error","error":{"message":"lstat /data/user/0: permission denied"},"during":"archival","item":"/data/user/0"}"""
    private val retrying = "Save(<data/1234abcd>) returned error, retrying after 552.330144ms: EOF"
    private val retried = "Save(<data/1234abcd>) operation successful after 1 retries"

    private val cases = listOf(
        Case("exit 0", 0, stdout = listOf(status, verbose, summary), success = true),
        Case("exit 0 ignores reported errors", 0, stderr = listOf(unreadableFile), success = true,
            errors = listOf("Error in /data/user/0/com.example/files/b.db: open /data/user/0/com.example/files/b.db: permission denied")),
        Case("exit 3 with only user.serial on /data/user/0", 3, stdout = listOf(status, summary),
            stderr = listOf(safeError, safeError), success = true),
        Case("exit 3 with an unreadable file", 3, stdout = listOf(summary), stderr = listOf(safeError, unreadableFile),
            success = false,
            errors = listOf("Error in /data/user/0/com.example/files/b.db: open /data/user/0/com.example/files/b.db: permission denied")),
        Case("exit 3 with user.serial on another item", 3, stderr = listOf(serialOnOtherItem), success = false,
            errors = listOf("Error in /data/user/10: failed to read extended attribute user.serial: operation not supported")),
        Case("exit 3 with another error on /data/user/0", 3, stderr = listOf(otherErrorOnUser0), success = false,
            errors = listOf("Error in /data/user/0: lstat /data/user/0: permission denied")),
        Case("exit 3 with an error reported on stdout", 3, stdout = listOf(unreadableFile), success = false,
            errors = listOf("Error in /data/user/0/com.example/files/b.db: open /data/user/0/com.example/files/b.db: permission denied")),
        Case("exit 3 without any error line", 3, stdout = listOf(summary), success = false),
        Case("exit 1 with only safe errors", 1, stderr = listOf(safeError), success = false),
        Case("exit 1 with no output", 1, success = false),
        Case("plain stderr line", 3, stderr = listOf(safeError, "  /sdcard/missing does not exist, skipping  "),
            success = false, errors = listOf("/sdcard/missing does not exist, skipping")),
        Case("malformed JSON on stderr", 3, stderr = listOf(safeError, """{"message_type":"error","item":"""),
            success = false, errors = listOf("""{"message_type":"error","item":""")),
        Case("malformed and plain lines on stdout are ignored", 3,
            stdout = listOf("""{"message_type":"status",""", "using parent snapshot 01234567", ""),
            stderr = listOf(safeError), success = true),
        Case("non-error JSON and blank lines on stderr are ignored", 3, stderr = listOf(status, "   ", "", safeError),
            success = true),
        Case("retry-lock noise on stderr is ignored", 3, stderr = listOf(retrying, safeError, retried), success = true),
        Case("retry noise does not rescue an unsafe error", 3, stderr = listOf(retrying, unreadableFile, retried),
            success = false,
            errors = listOf("Error in /data/user/0/com.example/files/b.db: open /data/user/0/com.example/files/b.db: permission denied")),
    )

    @Test
    fun classifiesResticBackupOutput() {
        for (case in cases) {
            val classifier = BackupOutcomeClassifier()
            case.stdout.forEach { classifier.onLine(it, isStderr = false) }
            case.stderr.forEach { classifier.onLine(it, isStderr = true) }

            assertEquals(case.name, case.success, classifier.isSuccess(case.exitCode))
            assertEquals(case.name, case.errors, classifier.errorMessages)
        }
    }
}

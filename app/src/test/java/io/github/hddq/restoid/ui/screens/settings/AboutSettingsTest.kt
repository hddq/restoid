package io.github.hddq.restoid.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AboutSettingsTest {

    @Test
    fun formatAboutVersionText_debugIncludesBranch() {
        assertEquals(
            "1.0.0-debug (361) • feat/show-build-branch",
            formatAboutVersionText(
                baseVersionText = "1.0.0-debug (361)",
                isDebugBuild = true,
                buildGitBranch = "feat/show-build-branch",
                unknownBranchFallback = "N/A"
            )
        )
    }

    @Test
    fun formatAboutVersionText_debugFallsBackWhenBranchBlank() {
        assertEquals(
            "1.0.0-debug (361) • N/A",
            formatAboutVersionText(
                baseVersionText = "1.0.0-debug (361)",
                isDebugBuild = true,
                buildGitBranch = "   ",
                unknownBranchFallback = "N/A"
            )
        )
    }

    @Test
    fun formatAboutVersionText_releaseOmitsBranch() {
        assertEquals(
            "1.0.0 (361)",
            formatAboutVersionText(
                baseVersionText = "1.0.0 (361)",
                isDebugBuild = false,
                buildGitBranch = "feat/show-build-branch",
                unknownBranchFallback = "N/A"
            )
        )
    }
}

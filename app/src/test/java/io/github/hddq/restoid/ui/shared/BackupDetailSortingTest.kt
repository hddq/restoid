package io.github.hddq.restoid.ui.shared

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import io.github.hddq.restoid.model.AppInfo
import io.github.hddq.restoid.model.BackupDetail
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupDetailSortingTest {

    private fun app(
        name: String,
        packageName: String = name.lowercase(),
        firstInstallTime: Long
    ): AppInfo = AppInfo(
        name = name,
        packageName = packageName,
        versionName = "1.0",
        versionCode = 1L,
        icon = object : Drawable() {
            override fun draw(canvas: Canvas) {}
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.UNKNOWN
        },
        apkPaths = emptyList(),
        firstInstallTime = firstInstallTime
    )

    @Test
    fun sortApps_byFirstInstallTime_ordersNewestFirst() {
        val apps = listOf(
            app(name = "Alpha", firstInstallTime = 100L),
            app(name = "Beta", firstInstallTime = 300L),
            app(name = "Gamma", firstInstallTime = 200L)
        )

        assertEquals(
            listOf("Beta", "Gamma", "Alpha"),
            sortApps(apps, AppSortOrder.FIRST_INSTALL_TIME_DESCENDING).map { it.name }
        )
        assertEquals(
            listOf("Alpha", "Gamma", "Beta"),
            sortApps(apps, AppSortOrder.FIRST_INSTALL_TIME_ASCENDING).map { it.name }
        )
    }

    @Test
    fun sortBackupDetails_byFirstInstallTime_ordersNewestFirst() {
        val details = listOf(
            BackupDetail(app("Alpha", firstInstallTime = 100L), emptyList(), isDowngrade = false, isInstalled = true),
            BackupDetail(app("Beta", firstInstallTime = 300L), emptyList(), isDowngrade = false, isInstalled = true),
            BackupDetail(app("Gamma", firstInstallTime = 200L), emptyList(), isDowngrade = false, isInstalled = true)
        )

        assertEquals(
            listOf("Beta", "Gamma", "Alpha"),
            sortBackupDetails(details, AppSortOrder.FIRST_INSTALL_TIME_DESCENDING).map { it.appInfo.name }
        )
        assertEquals(
            listOf("Alpha", "Gamma", "Beta"),
            sortBackupDetails(details, AppSortOrder.FIRST_INSTALL_TIME_ASCENDING).map { it.appInfo.name }
        )
    }

    @Test
    fun filterAppsByQuery_matchesNameAndPackageCaseInsensitively() {
        val apps = listOf(
            app(name = "Signal", packageName = "org.thoughtcrime.securesms", firstInstallTime = 100L),
            app(name = "KeePassDX", packageName = "com.kunzisoft.keepass.free", firstInstallTime = 200L),
            app(name = "AntennaPod", packageName = "de.danoeh.antennapod", firstInstallTime = 300L)
        )

        assertEquals(listOf("Signal", "KeePassDX", "AntennaPod"), filterAppsByQuery(apps, "   ").map { it.name })
        assertEquals(listOf("KeePassDX"), filterAppsByQuery(apps, "keepass").map { it.name })
        assertEquals(listOf("Signal"), filterAppsByQuery(apps, "THOUGHTCRIME").map { it.name })
        assertEquals(emptyList<String>(), filterAppsByQuery(apps, "nonexistent").map { it.name })
    }

    @Test
    fun filterBackupDetailsByQuery_matchesNameAndPackageCaseInsensitively() {
        val details = listOf(
            BackupDetail(app("Signal", "org.thoughtcrime.securesms", 100L), emptyList(), isDowngrade = false, isInstalled = true),
            BackupDetail(app("Organic Maps", "app.organicmaps", 200L), emptyList(), isDowngrade = false, isInstalled = true)
        )

        assertEquals(listOf("Signal", "Organic Maps"), filterBackupDetailsByQuery(details, "").map { it.appInfo.name })
        assertEquals(listOf("Organic Maps"), filterBackupDetailsByQuery(details, "  organic ").map { it.appInfo.name })
        assertEquals(listOf("Signal"), filterBackupDetailsByQuery(details, "securesms").map { it.appInfo.name })
    }

    @Test
    fun sortApps_byName_isCaseInsensitiveAndBreaksTiesByPackageName() {
        val apps = listOf(
            app(name = "zebra", packageName = "com.z", firstInstallTime = 1L),
            app(name = "Alpha", packageName = "com.b", firstInstallTime = 2L),
            app(name = "alpha", packageName = "com.a", firstInstallTime = 3L),
            app(name = "Beta", packageName = "com.c", firstInstallTime = 4L)
        )

        assertEquals(
            listOf("com.a", "com.b", "com.c", "com.z"),
            sortApps(apps, AppSortOrder.NAME_ASCENDING).map { it.packageName }
        )
        assertEquals(
            listOf("com.z", "com.c", "com.a", "com.b"),
            sortApps(apps, AppSortOrder.NAME_DESCENDING).map { it.packageName }
        )
    }

    @Test
    fun sortBackupDetails_bySize_breaksTiesCaseInsensitivelyByName() {
        val details = listOf(
            BackupDetail(app("zeta", "com.z", 1L), emptyList(), backupSize = 100L, isDowngrade = false, isInstalled = true),
            BackupDetail(app("Alpha", "com.a", 2L), emptyList(), backupSize = 100L, isDowngrade = false, isInstalled = true),
            BackupDetail(app("beta", "com.b", 3L), emptyList(), backupSize = 200L, isDowngrade = false, isInstalled = true)
        )

        assertEquals(
            listOf("beta", "Alpha", "zeta"),
            sortBackupDetails(details, AppSortOrder.SIZE_DESCENDING).map { it.appInfo.name }
        )
        assertEquals(
            listOf("Alpha", "zeta", "beta"),
            sortBackupDetails(details, AppSortOrder.SIZE_ASCENDING).map { it.appInfo.name }
        )
    }
}

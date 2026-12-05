package io.github.hddq.restoid.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotIndicatorSlotsTest {

    @Test
    fun `prioritizes device data and files badges over individual app icons`() {
        val slots = computeSnapshotIndicatorSlots(
            maxIconsPossible = 8,
            fixedBadgeCount = 4,
            appCount = 20,
            availableAppIconCount = 20
        )

        assertEquals(
            SnapshotIndicatorSlots(
                shownFixedCount = 4,
                shownAppsCount = 3,
                overflowCount = 17
            ),
            slots
        )
    }

    @Test
    fun `shows all fixed badges and rolls all apps into overflow when fixed badges fill visible slots`() {
        val slots = computeSnapshotIndicatorSlots(
            maxIconsPossible = 8,
            fixedBadgeCount = 7,
            appCount = 20,
            availableAppIconCount = 20
        )

        assertEquals(
            SnapshotIndicatorSlots(
                shownFixedCount = 7,
                shownAppsCount = 0,
                overflowCount = 20
            ),
            slots
        )
    }

    @Test
    fun `bounds total rendered icons when fixed badges alone exceed narrow width`() {
        val slots = computeSnapshotIndicatorSlots(
            maxIconsPossible = 6,
            fixedBadgeCount = 7,
            appCount = 10,
            availableAppIconCount = 10
        )

        assertEquals(
            SnapshotIndicatorSlots(
                shownFixedCount = 5,
                shownAppsCount = 0,
                overflowCount = 12
            ),
            slots
        )
    }

    @Test
    fun `shows all fixed badges and apps without overflow when everything fits`() {
        val slots = computeSnapshotIndicatorSlots(
            maxIconsPossible = 8,
            fixedBadgeCount = 7,
            appCount = 1,
            availableAppIconCount = 1
        )

        assertEquals(
            SnapshotIndicatorSlots(
                shownFixedCount = 7,
                shownAppsCount = 1,
                overflowCount = 0
            ),
            slots
        )
    }

    @Test
    fun `shows fixed badges and overflow when backed up apps are not installed locally`() {
        val slots = computeSnapshotIndicatorSlots(
            maxIconsPossible = 8,
            fixedBadgeCount = 3,
            appCount = 15,
            availableAppIconCount = 2
        )

        assertEquals(
            SnapshotIndicatorSlots(
                shownFixedCount = 3,
                shownAppsCount = 2,
                overflowCount = 13
            ),
            slots
        )
    }

    @Test
    fun `app-only snapshots fill available slots with app icons plus overflow`() {
        val slots = computeSnapshotIndicatorSlots(
            maxIconsPossible = 8,
            fixedBadgeCount = 0,
            appCount = 20,
            availableAppIconCount = 20
        )

        assertEquals(
            SnapshotIndicatorSlots(
                shownFixedCount = 0,
                shownAppsCount = 7,
                overflowCount = 13
            ),
            slots
        )
    }

    @Test
    fun `never exceeds maxIconsPossible across combinations`() {
        for (maxIcons in 1..10) {
            for (fixed in 0..7) {
                for (apps in 0..12) {
                    for (available in 0..apps) {
                        val slots = computeSnapshotIndicatorSlots(
                            maxIconsPossible = maxIcons,
                            fixedBadgeCount = fixed,
                            appCount = apps,
                            availableAppIconCount = available
                        )
                        val rendered = slots.shownFixedCount + slots.shownAppsCount + if (slots.overflowCount > 0) 1 else 0
                        assertTrue(
                            "rendered=$rendered > maxIcons=$maxIcons for fixed=$fixed, apps=$apps, available=$available",
                            rendered <= maxIcons
                        )
                        assertEquals(
                            "total items accounted for",
                            fixed + apps,
                            slots.shownFixedCount + slots.shownAppsCount + slots.overflowCount
                        )
                        if (slots.shownAppsCount > 0) {
                            assertEquals(
                                "individual apps must not displace fixed badges",
                                fixed,
                                slots.shownFixedCount
                            )
                        }
                    }
                }
            }
        }
    }
}

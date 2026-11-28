package com.dextop.browser

import com.dextop.browser.tabs.BulkCloseDirection
import com.dextop.browser.tabs.TabManager
import org.junit.Assert.assertEquals
import org.junit.Test

class TabManagementTest {

    private data class FakeTab(
        val id: String,
        val pinned: Boolean = false
    )

    @Test
    fun computeBulkCloseTargets_leftRightOthersRespectPinnedTabs() {
        val tabs = listOf(
            FakeTab("p1", pinned = true),
            FakeTab("u1", pinned = false),
            FakeTab("anchor", pinned = false),
            FakeTab("p2", pinned = true),
            FakeTab("u2", pinned = false),
            FakeTab("u3", pinned = false)
        )

        val leftTargets = TabManager.computeBulkCloseTargets(
            tabs, anchorIdx = 2, direction = BulkCloseDirection.LEFT
        ) { it.pinned }
        assertEquals(listOf("u1"), leftTargets.map { it.id })

        val rightTargets = TabManager.computeBulkCloseTargets(
            tabs, anchorIdx = 2, direction = BulkCloseDirection.RIGHT
        ) { it.pinned }
        assertEquals(listOf("u2", "u3"), rightTargets.map { it.id })

        val otherTargets = TabManager.computeBulkCloseTargets(
            tabs, anchorIdx = 2, direction = BulkCloseDirection.OTHERS
        ) { it.pinned }
        assertEquals(listOf("u1", "u2", "u3"), otherTargets.map { it.id })
    }

    @Test
    fun reorderTabsAfterPinToggle_keepsPinnedTabsGroupedAtFront() {
        val initial = listOf(
            FakeTab("p1", pinned = true),
            FakeTab("u1", pinned = false),
            FakeTab("u2", pinned = false)
        )
        val afterPinU2 = TabManager.reorderTabsAfterPinToggle(
            items = initial,
            toggledItem = FakeTab("u2", pinned = true),
            isPinned = { it.pinned },
            isMatch = { it.id == "u2" }
        )
        assertEquals(listOf("p1", "u2", "u1"), afterPinU2.map { it.id })

        val afterUnpinP1 = TabManager.reorderTabsAfterPinToggle(
            items = afterPinU2,
            toggledItem = FakeTab("p1", pinned = false),
            isPinned = { it.pinned },
            isMatch = { it.id == "p1" }
        )
        assertEquals(listOf("u2", "p1", "u1"), afterUnpinP1.map { it.id })
    }
}

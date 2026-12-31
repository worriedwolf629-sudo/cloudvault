package com.cloudvault.app.ui.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionControllerTest {

    @Test
    fun dragSelect_smartDirectionSelectsAndShrinksRange() {
        val ordered = (1L..20L).toList()
        val ctrl = SelectionController()

        // Start drag on unselected item 3 -> selects 3..7
        ctrl.startDrag(3L, ordered)
        ctrl.updateDrag(7L, ordered)
        assertEquals(setOf(3L, 4L, 5L, 6L, 7L), ctrl.selectedIds.value)

        // Slide back to 5 -> shrinks cleanly to 3..5
        ctrl.updateDrag(5L, ordered)
        assertEquals(setOf(3L, 4L, 5L), ctrl.selectedIds.value)
        ctrl.endDrag()

        // Start drag on already-selected item 4 -> deselects 4..5
        ctrl.startDrag(4L, ordered)
        ctrl.updateDrag(5L, ordered)
        assertEquals(setOf(3L), ctrl.selectedIds.value)
        ctrl.endDrag()

        // Toggling last selected item exits selection mode
        ctrl.toggle(3L)
        assertFalse(ctrl.isActive)
        assertEquals(0, ctrl.count)
    }

    @Test
    fun toggleGroupAndToggleAll_workCleanly() {
        val groupA = listOf(1L, 2L, 3L)
        val groupB = listOf(4L, 5L)
        val all = groupA + groupB
        val ctrl = SelectionController()

        ctrl.toggle(1L)
        // Partial group -> selects entire groupA
        ctrl.toggleGroup(groupA)
        assertEquals(setOf(1L, 2L, 3L), ctrl.selectedIds.value)
        // Full group -> deselects entire groupA
        ctrl.toggleGroup(groupA)
        assertTrue(ctrl.selectedIds.value.isEmpty())

        ctrl.toggleAll(all)
        assertEquals(all.toSet(), ctrl.selectedIds.value)
        ctrl.toggleAll(all)
        assertTrue(ctrl.selectedIds.value.isEmpty())
    }

    @Test
    fun selectionOperations_stayFastAcross16kItems() {
        val ordered = (1L..16_000L).toList()
        val ctrl = SelectionController()

        val startNs = System.nanoTime()
        ctrl.startDrag(1_000L, ordered)
        ctrl.updateDrag(1_050L, ordered)
        ctrl.endDrag()
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertEquals(51, ctrl.count)
        assertTrue("Expected fast O(1) set update, took ${elapsedMs}ms", elapsedMs < 100L)
    }

    @Test
    fun longPressRelease_ignoresPhantomSameItemToggle_butAllowsLaterTap() {
        var fakeNowMs = 1_000L
        val ordered = listOf(10L, 11L, 12L)
        val ctrl = SelectionController(clockMs = { fakeNowMs })

        // User long-presses item 10 -> selected & drag active
        ctrl.startDrag(10L, ordered)
        assertEquals(setOf(10L), ctrl.selectedIds.value)
        assertTrue(ctrl.isDragging)

        // Child clickable fires while drag is active -> must keep item 10 selected
        ctrl.toggle(10L)
        assertEquals(setOf(10L), ctrl.selectedIds.value)
        ctrl.endDrag()
        assertFalse(ctrl.isDragging)

        // Simulate phantom UP toggle arriving right after endDrag (within 180ms)
        ctrl.startDrag(11L, ordered)
        ctrl.endDrag()
        fakeNowMs += 50L
        ctrl.toggle(11L)
        assertEquals(setOf(10L, 11L), ctrl.selectedIds.value)

        // A real later tap on item 11 (>180ms) deselects it normally
        fakeNowMs += 300L
        ctrl.toggle(11L)
        assertEquals(setOf(10L), ctrl.selectedIds.value)

        // Tapping another item right after long-press works immediately
        ctrl.startDrag(12L, ordered)
        ctrl.endDrag()
        ctrl.toggle(10L)
        assertEquals(setOf(12L), ctrl.selectedIds.value)
    }
}

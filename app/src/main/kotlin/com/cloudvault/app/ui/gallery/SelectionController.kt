package com.cloudvault.app.ui.gallery

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared O(1) immutable Set-based multi-selection state manager reused across
 * Photos & Videos, Screenshots Organizer, and Docs & Files.
 *
 * Uses a pre-drag snapshot so sliding back and forth during a single long-press drag
 * smoothly grows and shrinks the selected range without reloading data.
 */
class SelectionController(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedIds: StateFlow<Set<Long>> = _selectedIds.asStateFlow()

    private var dragAnchorIndex: Int = -1
    private var dragSelectMode: Boolean = true // true = select range, false = deselect range
    private var preDragSelection: Set<Long> = emptySet()

    @Volatile
    var isDragging: Boolean = false
        private set

    private var suppressToggleAnchorId: Long? = null
    private var suppressToggleUntilMs: Long = 0L

    val isActive: Boolean
        get() = _selectedIds.value.isNotEmpty()

    val count: Int
        get() = _selectedIds.value.size

    fun toggle(id: Long) {
        val suppressedId = suppressToggleAnchorId
        if (suppressedId != null) {
            val now = clockMs()
            if (id == suppressedId && (isDragging || now <= suppressToggleUntilMs)) {
                // Ignore the phantom release click that can fire on the tile where a long-press started.
                suppressToggleAnchorId = null
                suppressToggleUntilMs = 0L
                return
            }
            if (!isDragging && now > suppressToggleUntilMs) {
                suppressToggleAnchorId = null
                suppressToggleUntilMs = 0L
            }
        }
        val current = _selectedIds.value
        _selectedIds.value = if (id in current) current - id else current + id
    }

    fun startDrag(anchorId: Long, orderedIds: List<Long>) {
        val idx = orderedIds.indexOf(anchorId)
        if (idx < 0) return
        val current = _selectedIds.value
        preDragSelection = current
        dragAnchorIndex = idx
        isDragging = true
        suppressToggleAnchorId = anchorId
        suppressToggleUntilMs = Long.MAX_VALUE
        // Smart toggle direction: if anchor was unselected -> select range; else -> deselect range
        dragSelectMode = anchorId !in current
        _selectedIds.value = if (dragSelectMode) current + anchorId else current - anchorId
    }

    fun updateDrag(targetId: Long, orderedIds: List<Long>) {
        if (dragAnchorIndex < 0) return
        val targetIdx = orderedIds.indexOf(targetId)
        if (targetIdx < 0) return
        val start = minOf(dragAnchorIndex, targetIdx)
        val end = maxOf(dragAnchorIndex, targetIdx)
        if (start == end && preDragSelection.contains(orderedIds[start]) != dragSelectMode) {
            _selectedIds.value = if (dragSelectMode) {
                preDragSelection + orderedIds[start]
            } else {
                preDragSelection - orderedIds[start]
            }
            return
        }
        val next = LinkedHashSet<Long>(preDragSelection)
        for (i in start..end) {
            val id = orderedIds[i]
            if (dragSelectMode) next.add(id) else next.remove(id)
        }
        _selectedIds.value = next
    }

    fun endDrag() {
        if (isDragging) {
            isDragging = false
            suppressToggleUntilMs = clockMs() + POST_DRAG_CLICK_GUARD_MS
        }
        dragAnchorIndex = -1
        preDragSelection = emptySet()
    }

    fun toggleGroup(groupIds: List<Long>) {
        if (groupIds.isEmpty()) return
        val current = _selectedIds.value
        val allSelected = groupIds.all { it in current }
        _selectedIds.value = if (allSelected) {
            current - groupIds.toSet()
        } else {
            current + groupIds
        }
    }

    fun toggleAll(allIds: List<Long>) {
        if (allIds.isEmpty()) return
        val current = _selectedIds.value
        val allSelected = allIds.all { it in current }
        _selectedIds.value = if (allSelected) emptySet() else allIds.toSet()
    }

    fun selectAll(allIds: List<Long>) {
        _selectedIds.value = allIds.toSet()
    }

    fun retainOnly(validIds: Set<Long>) {
        val current = _selectedIds.value
        if (current.isEmpty()) return
        val filtered = current.intersect(validIds)
        if (filtered.size != current.size) {
            _selectedIds.value = filtered
        }
    }

    fun clear() {
        isDragging = false
        suppressToggleAnchorId = null
        suppressToggleUntilMs = 0L
        dragAnchorIndex = -1
        preDragSelection = emptySet()
        _selectedIds.value = emptySet()
    }

    companion object {
        private const val POST_DRAG_CLICK_GUARD_MS = 180L
    }
}

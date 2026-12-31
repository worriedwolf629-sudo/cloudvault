package com.cloudvault.app.ui.gallery

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.IndeterminateCheckBox
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Consumes pointer-up in the Initial pass while a long-press drag-select is active so child
 * tiles' `.clickable` handlers cannot immediately toggle the anchor item back off or open it.
 */
private fun Modifier.consumeUpWhileDragging(controller: SelectionController): Modifier =
    pointerInput(controller) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (controller.isDragging) {
                    event.changes.forEach { change ->
                        if (change.changedToUpIgnoreConsumed()) {
                            change.consume()
                        }
                    }
                }
            }
        }
    }

/**
 * Hit-tests a LazyVerticalGrid for Long keys on long-press drag, triggers haptic feedback,
 * updates contiguous range selection, and smoothly auto-scrolls when near top/bottom 12%.
 */
internal fun Modifier.dragSelectGrid(
    gridState: LazyGridState,
    orderedIds: List<Long>,
    controller: SelectionController,
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestIds by rememberUpdatedState(orderedIds)

    fun hitTestId(position: Offset): Long? {
        val px = position.x.toInt()
        val py = position.y.toInt()
        val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            val left = item.offset.x
            val top = item.offset.y
            val right = left + item.size.width
            val bottom = top + item.size.height
            px in left..right && py in top..bottom && item.key is Long
        }
        return info?.key as? Long
    }

    Modifier
        .consumeUpWhileDragging(controller)
        .pointerInput(gridState) {
        var currentPointer = Offset.Zero
        var autoScrollJob: Job? = null
        var lastHitId: Long? = null

        fun stopAutoScroll() {
            autoScrollJob?.cancel()
            autoScrollJob = null
        }

        fun updateAutoScroll() {
            val vh = gridState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(1f)
            val edge = vh * 0.12f
            val scrollSpeed = when {
                currentPointer.y < edge -> -((edge - currentPointer.y) / edge).coerceIn(0f, 1f) * 28f
                currentPointer.y > vh - edge -> ((currentPointer.y - (vh - edge)) / edge).coerceIn(0f, 1f) * 28f
                else -> 0f
            }
            if (scrollSpeed == 0f) {
                stopAutoScroll()
            } else if (autoScrollJob?.isActive != true) {
                autoScrollJob = scope.launch {
                    while (true) {
                        val h = gridState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(1f)
                        val e = h * 0.12f
                        val delta = when {
                            currentPointer.y < e -> -((e - currentPointer.y) / e).coerceIn(0f, 1f) * 28f
                            currentPointer.y > h - e -> ((currentPointer.y - (h - e)) / e).coerceIn(0f, 1f) * 28f
                            else -> 0f
                        }
                        if (delta == 0f) break
                        gridState.scrollBy(delta)
                        val hit = hitTestId(currentPointer)
                        if (hit != null && hit != lastHitId) {
                            lastHitId = hit
                            controller.updateDrag(hit, latestIds)
                        }
                        delay(16L)
                    }
                }
            }
        }

        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                currentPointer = offset
                val hit = hitTestId(offset) ?: return@detectDragGesturesAfterLongPress
                lastHitId = hit
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                controller.startDrag(hit, latestIds)
            },
            onDrag = { change, _ ->
                change.consume()
                currentPointer = change.position
                val hit = hitTestId(change.position)
                if (hit != null && hit != lastHitId) {
                    lastHitId = hit
                    controller.updateDrag(hit, latestIds)
                }
                updateAutoScroll()
            },
            onDragEnd = {
                stopAutoScroll()
                lastHitId = null
                controller.endDrag()
            },
            onDragCancel = {
                stopAutoScroll()
                lastHitId = null
                controller.endDrag()
            },
        )
    }
}

/**
 * Same long-press drag-to-select & edge auto-scroll for LazyColumn (Docs & Files list).
 */
internal fun Modifier.dragSelectList(
    listState: LazyListState,
    orderedIds: List<Long>,
    controller: SelectionController,
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestIds by rememberUpdatedState(orderedIds)

    fun hitTestId(position: Offset): Long? {
        val py = position.y.toInt()
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            val top = item.offset
            val bottom = top + item.size
            py in top..bottom && item.key is Long
        }
        return info?.key as? Long
    }

    Modifier
        .consumeUpWhileDragging(controller)
        .pointerInput(listState) {
        var currentPointer = Offset.Zero
        var autoScrollJob: Job? = null
        var lastHitId: Long? = null

        fun stopAutoScroll() {
            autoScrollJob?.cancel()
            autoScrollJob = null
        }

        fun updateAutoScroll() {
            val vh = listState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(1f)
            val edge = vh * 0.12f
            val scrollSpeed = when {
                currentPointer.y < edge -> -((edge - currentPointer.y) / edge).coerceIn(0f, 1f) * 28f
                currentPointer.y > vh - edge -> ((currentPointer.y - (vh - edge)) / edge).coerceIn(0f, 1f) * 28f
                else -> 0f
            }
            if (scrollSpeed == 0f) {
                stopAutoScroll()
            } else if (autoScrollJob?.isActive != true) {
                autoScrollJob = scope.launch {
                    while (true) {
                        val h = listState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(1f)
                        val e = h * 0.12f
                        val delta = when {
                            currentPointer.y < e -> -((e - currentPointer.y) / e).coerceIn(0f, 1f) * 28f
                            currentPointer.y > h - e -> ((currentPointer.y - (h - e)) / e).coerceIn(0f, 1f) * 28f
                            else -> 0f
                        }
                        if (delta == 0f) break
                        listState.scrollBy(delta)
                        val hit = hitTestId(currentPointer)
                        if (hit != null && hit != lastHitId) {
                            lastHitId = hit
                            controller.updateDrag(hit, latestIds)
                        }
                        delay(16L)
                    }
                }
            }
        }

        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                currentPointer = offset
                val hit = hitTestId(offset) ?: return@detectDragGesturesAfterLongPress
                lastHitId = hit
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                controller.startDrag(hit, latestIds)
            },
            onDrag = { change, _ ->
                change.consume()
                currentPointer = change.position
                val hit = hitTestId(change.position)
                if (hit != null && hit != lastHitId) {
                    lastHitId = hit
                    controller.updateDrag(hit, latestIds)
                }
                updateAutoScroll()
            },
            onDragEnd = {
                stopAutoScroll()
                lastHitId = null
                controller.endDrag()
            },
            onDragCancel = {
                stopAutoScroll()
                lastHitId = null
                controller.endDrag()
            },
        )
    }
}

@Composable
internal fun SelectionTopBar(
    selectedCount: Int,
    totalCount: Int,
    onToggleAll: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val allSelected = totalCount > 0 && selectedCount >= totalCount
    val partial = selectedCount in 1 until totalCount
    Surface(
        color = Color(0xFF181A1F),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onToggleAll) {
                Icon(
                    imageVector = when {
                        allSelected -> Icons.Rounded.CheckBox
                        partial -> Icons.Rounded.IndeterminateCheckBox
                        else -> Icons.Rounded.CheckBoxOutlineBlank
                    },
                    contentDescription = if (allSelected) "Deselect all" else "Select all",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = "$selectedCount selected",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF4F4F5),
            )
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Exit selection mode",
                    tint = Color(0xFFF4F4F5),
                )
            }
        }
    }
}

@Composable
internal fun SelectionBottomBar(
    syncLabel: String = "Sync",
    onShare: () -> Unit,
    onSyncOrMove: () -> Unit,
    onDelete: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0xFF14161A),
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BatchActionButton(Icons.Rounded.Share, "Share", Color(0xFFF4F4F5), onShare)
            BatchActionButton(Icons.Rounded.CloudSync, syncLabel, MaterialTheme.colorScheme.primary, onSyncOrMove)
            BatchActionButton(Icons.Rounded.DeleteOutline, "Delete", MaterialTheme.colorScheme.error, onDelete)
            BatchActionButton(Icons.Rounded.MoreVert, "More", Color(0xFFF4F4F5), onMore)
        }
    }
}

@Composable
private fun BatchActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun DateHeaderCheckbox(
    allSelected: Boolean,
    someSelected: Boolean,
    onClick: () -> Unit,
) {
    Icon(
        imageVector = when {
            allSelected -> Icons.Rounded.CheckBox
            someSelected -> Icons.Rounded.IndeterminateCheckBox
            else -> Icons.Rounded.CheckBoxOutlineBlank
        },
        contentDescription = if (allSelected) "Deselect group" else "Select group",
        tint = if (allSelected || someSelected) MaterialTheme.colorScheme.primary else Color(0xFF9296A1),
        modifier = Modifier
            .size(22.dp)
            .clickable(onClick = onClick),
    )
}

@Composable
internal fun SelectableTileFrame(
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onQuickPeek: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 0.93f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "select_scale",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (isSelected) {
                    Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            ),
    ) {
        content()
        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f))
                    .border(1.5.dp, if (isSelected) MaterialTheme.colorScheme.primary else Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (onQuickPeek != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                        .clickable(onClick = onQuickPeek),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = "Quick peek",
                        tint = Color.White,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    }
}

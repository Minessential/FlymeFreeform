package io.github.mangi.flyna.ui.screen.pinned

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import io.github.mangi.flyna.R
import io.github.mangi.flyna.apps.SelectableEntry
import io.github.mangi.flyna.apps.reorderPinnedTarget
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.config.PinnedTargetCodec
import io.github.mangi.flyna.ui.theme.LocalAppDarkMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Close
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val STAGE_COLUMNS = 3
private val STAGE_COLUMN_GAP = 8.dp
private val STAGE_ROW_GAP = 14.dp
private val STAGE_CLIP_PADDING = 6.dp
private val STAGE_ICON_BOX_SIZE = 56.dp
private val STAGE_LABEL_GAP = 4.dp
internal val PinnedIconSize = 48.dp

/**
 * 顶部三列快捷项舞台，行数随容量和已保存的快捷项数量增长。
 * 采用 Jetpack Compose 官方 LazyVerticalGrid + Modifier.animateItem 挤开重排模型：
 * 底层容量占位块保证增删时高度稳定，顶层由官方布局动画驱动连续让位与弹性落位。
 */
@Composable
internal fun PinnedStageCard(
    displayed: List<PinnedTarget>,
    entryByTarget: Map<PinnedTarget, SelectableEntry>,
    capacity: Int,
    enabled: Boolean,
    limitPulseTick: Int,
    onRemove: (PinnedTarget) -> Unit,
    onReorderChange: (List<PinnedTarget>) -> Unit,
    onReorderCommit: (List<PinnedTarget>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
    val currentDisplayed by rememberUpdatedState(displayed)
    val currentOnReorderChange by rememberUpdatedState(onReorderChange)
    val currentOnReorderCommit by rememberUpdatedState(onReorderCommit)

    val stageGridState = rememberLazyGridState()
    val dragDropState = rememberStageDragDropState(
        gridState = stageGridState,
        onMove = { fromIndex, toIndex ->
            val updated = reorderPinnedTarget(currentDisplayed, fromIndex, toIndex)
            if (updated != currentDisplayed) {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                currentOnReorderChange(updated)
            }
        },
        onDragFinished = {
            currentOnReorderCommit(currentDisplayed)
        },
    )

    val pulseScale = remember { Animatable(1f) }
    LaunchedEffect(limitPulseTick) {
        if (limitPulseTick > 0) {
            pulseScale.snapTo(1f)
            pulseScale.animateTo(
                targetValue = 1.022f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessHigh,
                ),
            )
            pulseScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            )
        }
    }

    val labelHeight = with(density) { 16.sp.toDp() }
    val cellHeight = STAGE_ICON_BOX_SIZE + STAGE_LABEL_GAP + labelHeight
    // 容量缩小时仍展示全部已保存项，确保超出扇形容量的项目也能移除和排序。
    val slotCount = maxOf(capacity, displayed.size)
    val rowCount = ((slotCount + STAGE_COLUMNS - 1) / STAGE_COLUMNS).coerceAtLeast(1)
    // 预留上下 STAGE_CLIP_PADDING，避免 LazyVerticalGrid 垂直裁剪切掉首行角标或拖拽放大边缘。
    val stageHeight = cellHeight * rowCount + STAGE_ROW_GAP * (rowCount - 1) + STAGE_CLIP_PADDING * 2

    Card(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val scale = pulseScale.value
                scaleX = scale
                scaleY = scale
            },
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(stageHeight),
        ) {
            StagePlaceholderGrid(
                cellHeight = cellHeight,
                slotCount = slotCount,
                rowCount = rowCount,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = STAGE_CLIP_PADDING),
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(STAGE_COLUMNS),
                state = stageGridState,
                userScrollEnabled = false,
                contentPadding = PaddingValues(vertical = STAGE_CLIP_PADDING),
                horizontalArrangement = Arrangement.spacedBy(STAGE_COLUMN_GAP),
                verticalArrangement = Arrangement.spacedBy(STAGE_ROW_GAP),
                overscrollEffect = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(stageHeight)
                    .stageDragContainer(
                        dragDropState = dragDropState,
                        enabled = enabled && displayed.size > 1,
                    ),
            ) {
                itemsIndexed(
                    items = displayed,
                    key = { _, target -> PinnedTargetCodec.encode(target) },
                ) { index, target ->
                    DraggableStageItem(
                        dragDropState = dragDropState,
                        index = index,
                        modifier = Modifier.height(cellHeight),
                    ) { isDragging ->
                        PinnedStageSlotContent(
                            target = target,
                            entry = entryByTarget[target],
                            enabled = enabled,
                            isDragging = isDragging,
                            onRemove = {
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRemove(target)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StagePlaceholderGrid(
    cellHeight: Dp,
    slotCount: Int,
    rowCount: Int,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    val isDark = LocalAppDarkMode.current
    val placeholderColor = if (isDark) {
        scheme.surfaceContainerHighest.copy(alpha = 0.55f)
    } else {
        scheme.secondaryContainer.copy(alpha = 0.55f)
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(STAGE_ROW_GAP),
    ) {
        repeat(rowCount) { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(STAGE_COLUMN_GAP),
            ) {
                repeat(STAGE_COLUMNS) columns@{ column ->
                    if (row * STAGE_COLUMNS + column >= slotCount) {
                        Spacer(Modifier.weight(1f))
                        return@columns
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(cellHeight),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier.size(STAGE_ICON_BOX_SIZE),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(PinnedIconSize)
                                    .background(placeholderColor, CircleShape),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinnedStageSlotContent(
    target: PinnedTarget,
    entry: SelectableEntry?,
    enabled: Boolean,
    isDragging: Boolean,
    onRemove: () -> Unit,
) {
    val label = entry?.label ?: target.displayIdentity()
    val scheme = MiuixTheme.colorScheme
    val dragScale by animateFloatAsState(
        targetValue = if (isDragging) 1.08f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "pinnedStageScale",
    )
    val removeButtonAlpha by animateFloatAsState(
        targetValue = if (isDragging) 0f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "pinnedRemoveAlpha",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = dragScale
                scaleY = dragScale
                alpha = if (isDragging) 0.94f else 1f
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(STAGE_ICON_BOX_SIZE),
            contentAlignment = Alignment.Center,
        ) {
            if (entry != null) {
                PinnedAppIcon(entry = entry, size = PinnedIconSize)
            } else {
                MissingAppIcon(size = PinnedIconSize)
            }

            if (enabled) {
                IconButton(
                    onClick = onRemove,
                    enabled = !isDragging,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .graphicsLayer { alpha = removeButtonAlpha },
                    backgroundColor = scheme.error,
                    cornerRadius = 9.dp,
                    minWidth = 18.dp,
                    minHeight = 18.dp,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Glass.Close,
                        contentDescription = stringResource(R.string.remove_named_app_action, label),
                        modifier = Modifier.size(11.dp),
                        tint = scheme.onError,
                    )
                }
            }
        }

        Spacer(Modifier.height(STAGE_LABEL_GAP))

        Text(
            text = if (entry != null) label else stringResource(R.string.pinned_app_missing),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = if (entry != null) scheme.onSurfaceContainer else scheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun rememberStageDragDropState(
    gridState: LazyGridState,
    onMove: (Int, Int) -> Unit,
    onDragFinished: () -> Unit,
): StageDragDropState {
    val scope = rememberCoroutineScope()
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnDragFinished by rememberUpdatedState(onDragFinished)
    return remember(gridState, scope) {
        StageDragDropState(
            state = gridState,
            scope = scope,
            onMove = { from, to -> currentOnMove(from, to) },
            onDragFinished = { currentOnDragFinished() },
        )
    }
}

@Stable
private class StageDragDropState(
    private val state: LazyGridState,
    private val scope: CoroutineScope,
    private val onMove: (Int, Int) -> Unit,
    private val onDragFinished: () -> Unit,
) {
    var draggingItemIndex by mutableStateOf<Int?>(null)
        private set

    var previousIndexOfDraggedItem by mutableStateOf<Int?>(null)
        private set

    val previousItemOffset = Animatable(Offset.Zero, Offset.VectorConverter)

    private var draggingItemDraggedDelta by mutableStateOf(Offset.Zero)
    private var draggingItemInitialOffset by mutableStateOf(Offset.Zero)
    private var hasMoved = false

    val draggingItemOffset: Offset
        get() = draggingItemLayoutInfo?.let { item ->
            draggingItemInitialOffset + draggingItemDraggedDelta - item.offset.toOffset()
        } ?: Offset.Zero

    private val draggingItemLayoutInfo: LazyGridItemInfo?
        get() = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == draggingItemIndex }

    fun onDragStart(offset: Offset): Boolean {
        // LazyGridItemInfo.offset 相对内容区起点，扣除 beforeContentPadding 对齐触控坐标。
        val contentY = (offset.y - state.layoutInfo.beforeContentPadding).toInt()
        val contentX = offset.x.toInt()
        val hit = state.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            contentX in item.offset.x..item.offsetEnd.x &&
                contentY in item.offset.y..item.offsetEnd.y
        } ?: return false
        draggingItemIndex = hit.index
        draggingItemInitialOffset = hit.offset.toOffset()
        draggingItemDraggedDelta = Offset.Zero
        hasMoved = false
        return true
    }

    fun onDrag(offset: Offset) {
        draggingItemDraggedDelta += offset
        val draggingItem = draggingItemLayoutInfo ?: return
        val startOffset = draggingItem.offset.toOffset() + draggingItemOffset
        val endOffset = startOffset + draggingItem.size.toSize()
        val middleOffset = startOffset + (endOffset - startOffset) / 2f

        val targetItem = state.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            middleOffset.x.toInt() in item.offset.x..item.offsetEnd.x &&
                middleOffset.y.toInt() in item.offset.y..item.offsetEnd.y &&
                draggingItem.index != item.index
        }
        if (targetItem != null) {
            if (draggingItem.index == state.firstVisibleItemIndex ||
                targetItem.index == state.firstVisibleItemIndex
            ) {
                state.requestScrollToItem(
                    state.firstVisibleItemIndex,
                    state.firstVisibleItemScrollOffset,
                )
            }
            onMove(draggingItem.index, targetItem.index)
            draggingItemIndex = targetItem.index
            hasMoved = true
        }
    }

    fun onDragInterrupted() {
        val finishedIndex = draggingItemIndex
        val shouldCommit = hasMoved
        if (finishedIndex != null) {
            previousIndexOfDraggedItem = finishedIndex
            val startOffset = draggingItemOffset
            scope.launch {
                previousItemOffset.snapTo(startOffset)
                previousItemOffset.animateTo(
                    targetValue = Offset.Zero,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                        visibilityThreshold = Offset.VisibilityThreshold,
                    ),
                )
                previousIndexOfDraggedItem = null
            }
        }
        draggingItemDraggedDelta = Offset.Zero
        draggingItemIndex = null
        draggingItemInitialOffset = Offset.Zero
        hasMoved = false
        if (shouldCommit) {
            onDragFinished()
        }
    }

    private val LazyGridItemInfo.offsetEnd: IntOffset
        get() = offset + size
}

@Composable
private fun Modifier.stageDragContainer(
    dragDropState: StageDragDropState,
    enabled: Boolean,
): Modifier {
    if (!enabled) return this
    val hapticFeedback = LocalHapticFeedback.current
    return pointerInput(dragDropState) {
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                if (dragDropState.onDragStart(offset)) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
            onDrag = { change, offset ->
                change.consume()
                dragDropState.onDrag(offset)
            },
            onDragEnd = { dragDropState.onDragInterrupted() },
            onDragCancel = { dragDropState.onDragInterrupted() },
        )
    }
}

@Composable
private fun LazyGridItemScope.DraggableStageItem(
    dragDropState: StageDragDropState,
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable (isDragging: Boolean) -> Unit,
) {
    val isDragging = index == dragDropState.draggingItemIndex
    val itemModifier = when {
        isDragging -> Modifier
            .zIndex(2f)
            .graphicsLayer {
                translationX = dragDropState.draggingItemOffset.x
                translationY = dragDropState.draggingItemOffset.y
            }
        index == dragDropState.previousIndexOfDraggedItem -> Modifier
            .zIndex(2f)
            .graphicsLayer {
                translationX = dragDropState.previousItemOffset.value.x
                translationY = dragDropState.previousItemOffset.value.y
            }
        else -> Modifier.animateItem(
            fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
            placementSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
                visibilityThreshold = IntOffset.VisibilityThreshold,
            ),
            fadeOutSpec = spring(stiffness = Spring.StiffnessMediumLow),
        )
    }
    Box(
        modifier = modifier.then(itemModifier),
        propagateMinConstraints = true,
    ) {
        content(isDragging)
    }
}

private operator fun IntOffset.plus(size: IntSize): IntOffset =
    IntOffset(x + size.width, y + size.height)

private operator fun Offset.plus(size: Size): Offset =
    Offset(x + size.width, y + size.height)

/** 与扇形菜单保持一致的圆形图标呈现：白/中性圆形底托 + 圆形裁切 + 细描边，分身角标不参与裁切。 */
@Composable
internal fun PinnedAppIcon(
    entry: SelectableEntry,
    modifier: Modifier = Modifier,
    size: Dp = PinnedIconSize,
) {
    val iconBitmap = remember(entry.icon) { entry.icon.asImageBitmap() }
    val badgeBitmap = remember(entry.badge) { entry.badge?.asImageBitmap() }
    val scheme = MiuixTheme.colorScheme
    val isDark = LocalAppDarkMode.current
    val backdropColor = if (isDark) scheme.surfaceContainerHighest else scheme.surfaceContainer
    val ringColor = scheme.outline.copy(alpha = if (isDark) 0.45f else 0.35f)
    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(CircleShape)
                .background(backdropColor),
        ) {
            Image(
                bitmap = iconBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(0.5.dp, ringColor, CircleShape),
            )
        }
        badgeBitmap?.let { badge ->
            Image(
                bitmap = badge,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
private fun MissingAppIcon(size: Dp) {
    val scheme = MiuixTheme.colorScheme
    val isDark = LocalAppDarkMode.current
    Box(
        modifier = Modifier
            .size(size)
            .background(
                if (isDark) scheme.surfaceContainerHighest else scheme.secondaryContainer,
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "?",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurfaceVariantSummary,
        )
    }
}

private fun PinnedTarget.displayIdentity(): String = when (this) {
    is PinnedTarget.App -> packageName
    is PinnedTarget.Sidebar -> alias
}

package io.github.mangi.flyna.ui.screen.pinned

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.flyna.R
import io.github.mangi.flyna.apps.PinnedCategoryTab
import io.github.mangi.flyna.apps.SelectableEntry
import io.github.mangi.flyna.apps.SidebarCatalogState
import io.github.mangi.flyna.apps.SidebarCatalogStatus
import io.github.mangi.flyna.apps.filterSelectableEntries
import io.github.mangi.flyna.apps.partitionEntries
import io.github.mangi.flyna.apps.togglePinnedTarget
import io.github.mangi.flyna.config.screenShortEdgeDp
import io.github.mangi.flyna.gesture.RadialMenuGeometry
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.config.PinnedTargetCodec
import io.github.mangi.flyna.framework.FrameworkConnectionState
import io.github.mangi.flyna.ui.component.AdaptiveTopAppBar
import io.github.mangi.flyna.ui.component.GlassDialogTextButton
import io.github.mangi.flyna.ui.component.LocalBlurEnabled
import io.github.mangi.flyna.ui.component.LocalPageBackdrop
import io.github.mangi.flyna.ui.component.TopBarBackdropProvider
import io.github.mangi.flyna.ui.component.TopBarIconButton
import io.github.mangi.flyna.ui.component.TopLayer
import io.github.mangi.flyna.ui.component.captureBackdrop
import io.github.mangi.flyna.ui.component.horizontalCutoutPadding
import io.github.mangi.flyna.ui.component.overScrollVertical
import io.github.mangi.flyna.ui.component.rememberBlurBackdrop
import io.github.mangi.flyna.ui.component.rememberIsWideScreen
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.glass.GlassSearchOverlayDefaults
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.glassSearchBarTransition
import top.yukonga.miuix.kmp.glass.rememberGlassSearchBarAlpha
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Close
import top.yukonga.miuix.kmp.icon.glass.Ok
import top.yukonga.miuix.kmp.icon.glass.Search
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical as miuixOverScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun PinnedAppsScreen(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarCatalog: SidebarCatalogState,
    bottomPadding: Dp = 0.dp,
    onRefreshCatalog: (Boolean) -> Unit,
    onCancelCatalog: () -> Unit,
    onPinnedTargetsChange: (List<PinnedTarget>) -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val shortEdgeDp = remember(context, configuration) { screenShortEdgeDp(context) }
    val capacity = RadialMenuGeometry.calculate(state.settings.radialMenu, shortEdgeDp).pinnedCapacity
    val refreshCatalog by rememberUpdatedState(onRefreshCatalog)
    val cancelCatalog by rememberUpdatedState(onCancelCatalog)
    LifecycleResumeEffect(state.canChangeSettings) {
        if (state.canChangeSettings) refreshCatalog(false)
        onPauseOrDispose { cancelCatalog() }
    }

    val allEntries = remember(apps, sidebarCatalog.entries) { apps + sidebarCatalog.entries }
    val entryByTarget = remember(allEntries) { allEntries.associateBy(SelectableEntry::target) }

    var selectedTab by remember { mutableStateOf(PinnedCategoryTab.Apps) }
    var searchExpanded by remember { mutableStateOf(false) }
    var clearDialogVisible by remember { mutableStateOf(false) }
    var limitPulseTick by remember { mutableIntStateOf(0) }

    // 拖动或增删后的本地顺序；远端配置回读同步前以它为准，避免视觉闪回旧顺序。
    var localOrder by remember { mutableStateOf<List<PinnedTarget>?>(null) }
    LaunchedEffect(state.canChangeSettings, state.issue) {
        if (!state.canChangeSettings || state.issue != null) localOrder = null
    }
    val pinned = state.settings.pinnedTargets
    LaunchedEffect(pinned) {
        if (localOrder != null && pinned == localOrder) localOrder = null
    }
    val displayed = localOrder ?: pinned
    val addedSet = remember(displayed) { displayed.toSet() }
    val atLimit = displayed.size >= capacity

    val isWideScreen = rememberIsWideScreen()
    val gridColumns = if (isWideScreen) 6 else 4
    val tabEntries = remember(apps, sidebarCatalog.entries, selectedTab) {
        partitionEntries(apps, sidebarCatalog.entries, selectedTab)
    }
    val tabRows = remember(tabEntries, gridColumns) {
        tabEntries.chunked(gridColumns)
    }

    val hapticFeedback = LocalHapticFeedback.current
    val commitOrder: (List<PinnedTarget>) -> Unit = { updated ->
        localOrder = updated
        if (updated == pinned) {
            localOrder = null
        } else {
            onPinnedTargetsChange(updated)
        }
    }
    val handleToggle: (SelectableEntry) -> Unit = { entry ->
        val result = togglePinnedTarget(
            current = displayed,
            target = entry.target,
            maxCount = capacity,
        )
        if (result.reachedLimit) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            limitPulseTick++
        } else {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            commitOrder(result.targets)
        }
    }

    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val segmentedTabBackdrop = rememberLayerBackdrop()
    val blurEnabled = LocalBlurEnabled.current
    val searchBarAlpha = rememberGlassSearchBarAlpha(searchExpanded)

    val appsTabLabel = stringResource(R.string.pinned_tab_apps)
    val shortcutsTabLabel = stringResource(R.string.pinned_tab_shortcuts)
    val tabLabels = remember(appsTabLabel, shortcutsTabLabel) {
        listOf(appsTabLabel, shortcutsTabLabel)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        popupHost = {},
        topBar = {
            TopBarBackdropProvider(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.nav_pinned),
                    scrollBehavior = scrollBehavior,
                    contentModifier = Modifier.glassSearchBarTransition(
                        expanded = searchExpanded,
                        blurEnabled = blurEnabled,
                    ) { searchBarAlpha.value },
                    actions = {
                        TopBarIconButton(
                            onClick = { searchExpanded = true },
                            glassIcon = MiuixIcons.Glass.Search,
                            contentDescription = stringResource(R.string.search_action),
                            enabled = allEntries.isNotEmpty(),
                        )
                    },
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .captureBackdrop(backdrop)
                .horizontalCutoutPadding()
                .scrollEndHaptic()
                .overScrollVertical(scrollBehavior)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                bottom = bottomPadding + 16.dp,
            ),
            overscrollEffect = null,
        ) {
            item(key = "pinned_stage_header", contentType = "section_header") {
                PinnedStageHeader(
                    count = displayed.size,
                    capacity = capacity,
                    canClear = state.canChangeSettings && displayed.isNotEmpty(),
                    onClearClick = { clearDialogVisible = true },
                )
            }

            item(key = "pinned_stage_card", contentType = "stage_card") {
                PinnedStageCard(
                    displayed = displayed,
                    entryByTarget = entryByTarget,
                    capacity = capacity,
                    enabled = state.canChangeSettings,
                    limitPulseTick = limitPulseTick,
                    onRemove = { target ->
                        commitOrder(displayed.filterNot { it == target })
                    },
                    onReorderChange = { reordered ->
                        localOrder = reordered
                    },
                    onReorderCommit = { committed ->
                        commitOrder(committed)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }

            item(key = "pinned_category_tabs", contentType = "category_tabs") {
                GlassSegmentedTabRow(
                    tabs = tabLabels,
                    selectedIndex = selectedTab.ordinal,
                    onSelect = { index ->
                        selectedTab = PinnedCategoryTab.entries[index]
                    },
                    backdrop = segmentedTabBackdrop,
                    surfaceAlpha = 0f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(top = 16.dp, bottom = 12.dp),
                )
            }

            if (selectedTab == PinnedCategoryTab.Shortcuts &&
                sidebarCatalog.status != SidebarCatalogStatus.Ready
            ) {
                item(key = "sidebar_status", contentType = "status_card") {
                    SidebarStatusCard(
                        status = sidebarCatalog.status,
                        canRetry = state.canChangeSettings && sidebarCatalog.status != SidebarCatalogStatus.Loading,
                        onRetry = { refreshCatalog(true) },
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    )
                }
            }

            when {
                selectedTab == PinnedCategoryTab.Apps && apps.isEmpty() -> {
                    item(key = "apps_loading", contentType = "empty_card") {
                        StatusMessageCard(
                            title = stringResource(R.string.available_apps_loading),
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                }
                tabEntries.isEmpty() &&
                    (selectedTab != PinnedCategoryTab.Shortcuts || sidebarCatalog.status == SidebarCatalogStatus.Ready) -> {
                    item(key = "tab_empty", contentType = "empty_card") {
                        StatusMessageCard(
                            title = stringResource(R.string.pinned_shortcuts_empty),
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                }
                else -> {
                    candidateCardRows(
                        keyPrefix = selectedTab.name,
                        rows = tabRows,
                        columns = gridColumns,
                        addedSet = addedSet,
                        atLimit = atLimit,
                        canChangeSettings = state.canChangeSettings,
                        sidebarReady = sidebarCatalog.status == SidebarCatalogStatus.Ready,
                        onToggle = handleToggle,
                    )
                }
            }
        }
    }

    ClearPinnedConfirmDialog(
        show = clearDialogVisible,
        onDismiss = { clearDialogVisible = false },
        onConfirm = {
            clearDialogVisible = false
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            commitOrder(emptyList())
        },
    )

    TopLayer {
        PinnedSearchOverlay(
            expanded = searchExpanded,
            allEntries = allEntries,
            addedSet = addedSet,
            pinnedCount = displayed.size,
            capacity = capacity,
            atLimit = atLimit,
            gridColumns = gridColumns,
            canChangeSettings = state.canChangeSettings,
            sidebarReady = sidebarCatalog.status == SidebarCatalogStatus.Ready,
            blurEnabled = blurEnabled,
            onDismiss = { searchExpanded = false },
            onToggle = handleToggle,
        )
    }
}

private fun LazyListScope.candidateCardRows(
    keyPrefix: String,
    rows: List<List<SelectableEntry>>,
    columns: Int,
    addedSet: Set<PinnedTarget>,
    atLimit: Boolean,
    canChangeSettings: Boolean,
    sidebarReady: Boolean,
    onToggle: (SelectableEntry) -> Unit,
) {
    itemsIndexed(
        items = rows,
        key = { _, row -> "${keyPrefix}_${PinnedTargetCodec.encode(row.first().target)}" },
        contentType = { _, _ -> "candidate_row" },
    ) { rowIndex, rowEntries ->
        val isFirst = rowIndex == 0
        val isLast = rowIndex == rows.lastIndex
        val containerColor = MiuixTheme.colorScheme.surfaceContainer
        val cornerRadius = CardDefaults.CornerRadius
        val rowShapeModifier = if (isFirst || isLast) {
            Modifier.squircleBackground(
                color = containerColor,
                topStart = if (isFirst) cornerRadius else 0.dp,
                topEnd = if (isFirst) cornerRadius else 0.dp,
                bottomEnd = if (isLast) cornerRadius else 0.dp,
                bottomStart = if (isLast) cornerRadius else 0.dp,
            )
        } else {
            Modifier.background(containerColor)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .then(rowShapeModifier)
                .padding(
                    start = 6.dp,
                    end = 6.dp,
                    top = if (isFirst) 10.dp else 4.dp,
                    bottom = if (isLast) 10.dp else 4.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (col in 0 until columns) {
                val entry = rowEntries.getOrNull(col)
                if (entry != null) {
                    val added = entry.target in addedSet
                    val entryReady = entry.target is PinnedTarget.App || sidebarReady
                    CandidateGridItem(
                        entry = entry,
                        added = added,
                        atLimit = atLimit,
                        enabled = canChangeSettings && (added || entryReady),
                        onClick = { onToggle(entry) },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PinnedStageHeader(
    count: Int,
    capacity: Int,
    canClear: Boolean,
    onClearClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SmallTitle(
            text = if (count > capacity) {
                stringResource(R.string.radial_apps_overflow_summary, count, capacity)
            } else {
                stringResource(R.string.added_apps_title, count, capacity)
            },
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
            insideMargin = PaddingValues(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 4.dp),
        )
        if (canClear) {
            Box(
                modifier = Modifier
                    .padding(end = 6.dp, top = 4.dp)
                    .squircleSurface(color = Color.Transparent, cornerRadius = 10.dp)
                    .clickable(role = Role.Button, onClick = onClearClick)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.pinned_clear_action),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.primary,
                )
            }
        } else if (count == 0) {
            Text(
                text = stringResource(R.string.added_apps_empty_hint),
                fontSize = 12.sp,
                color = scheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(end = 16.dp, top = 4.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CandidateGridItem(
    entry: SelectableEntry,
    added: Boolean,
    atLimit: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    val mutedByLimit = !added && atLimit
    val contentAlpha = when {
        !enabled -> 0.38f
        mutedByLimit -> 0.42f
        else -> 1f
    }

    Column(
        modifier = modifier
            .squircleSurface(color = Color.Transparent, cornerRadius = 14.dp)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = stringResource(
                    if (added) R.string.remove_named_app_action else R.string.add_named_app_action,
                    entry.label,
                ),
                onClick = onClick,
            )
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .graphicsLayer { alpha = contentAlpha },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(PinnedIconSize + 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            PinnedAppIcon(
                entry = entry,
                size = PinnedIconSize,
                modifier = Modifier.graphicsLayer { alpha = if (added) 0.72f else 1f },
            )
            if (added) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(18.dp)
                        .squircleBackground(scheme.primary, 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Glass.Ok,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = scheme.onPrimary,
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        Text(
            text = entry.label,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = scheme.onSurfaceContainer,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SidebarStatusCard(
    status: SidebarCatalogStatus,
    canRetry: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        BasicComponent(
            title = stringResource(
                if (status == SidebarCatalogStatus.Loading) {
                    R.string.sidebar_catalog_loading
                } else {
                    R.string.sidebar_catalog_unavailable
                },
            ),
            summary = if (status == SidebarCatalogStatus.Loading) {
                null
            } else {
                stringResource(R.string.sidebar_catalog_retry_summary)
            },
            onClick = onRetry,
            onClickLabel = stringResource(R.string.retry_action),
            role = Role.Button,
            enabled = canRetry,
        )
    }
}

@Composable
private fun StatusMessageCard(
    title: String,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        BasicComponent(
            title = title,
            enabled = false,
        )
    }
}

@Composable
private fun ClearPinnedConfirmDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    GlassDialog(
        show = show,
        backdrop = LocalPageBackdrop.current,
        title = stringResource(R.string.pinned_clear_dialog_title),
        summary = stringResource(R.string.pinned_clear_dialog_summary),
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassDialogTextButton(
                text = stringResource(R.string.cancel_action),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            GlassDialogTextButton(
                text = stringResource(R.string.pinned_clear_action),
                onClick = onConfirm,
                role = GlassDialogButtonRole.Destructive,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PinnedSearchOverlay(
    expanded: Boolean,
    allEntries: List<SelectableEntry>,
    addedSet: Set<PinnedTarget>,
    pinnedCount: Int,
    capacity: Int,
    atLimit: Boolean,
    gridColumns: Int,
    canChangeSettings: Boolean,
    sidebarReady: Boolean,
    blurEnabled: Boolean,
    onDismiss: () -> Unit,
    onToggle: (SelectableEntry) -> Unit,
) {
    val searchListState = rememberLazyListState()
    val searchTopInsets = WindowInsets.systemBars
        .union(WindowInsets.captionBar)
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top)
    val searchBarSpace = GlassSearchOverlayDefaults.BarHeight + GlassSearchOverlayDefaults.VerticalPadding * 2

    GlassSearchOverlay(
        expanded = expanded,
        onDismissRequest = onDismiss,
        scrollMaterialThreshold = GlassSearchOverlayDefaults.VerticalPadding + 6.dp,
        label = stringResource(R.string.search_apps_placeholder),
        scrollOffset = {
            when {
                searchListState.layoutInfo.totalItemsCount == 0 -> 0f
                searchListState.firstVisibleItemIndex > 0 -> Float.MAX_VALUE
                else -> searchListState.firstVisibleItemScrollOffset.toFloat()
            }
        },
        topInsets = searchTopInsets,
        blurEnabled = blurEnabled,
        horizontalInsetsModifier = Modifier.horizontalCutoutPadding(applySidebarInset = false),
        searchIcon = MiuixIcons.Glass.Search,
        closeIcon = MiuixIcons.Glass.Close,
    ) { query ->
        LaunchedEffect(query) {
            if (searchListState.firstVisibleItemIndex != 0 || searchListState.firstVisibleItemScrollOffset != 0) {
                searchListState.scrollToItem(0)
            }
        }
        val filteredRows = remember(allEntries, query, gridColumns) {
            filterSelectableEntries(allEntries, query).chunked(gridColumns)
        }
        val topInsetsPadding = searchTopInsets.asPaddingValues()
        val navBottomPadding = WindowInsets.systemBars.only(WindowInsetsSides.Bottom)
            .asPaddingValues()
            .calculateBottomPadding()
        val searchContentPadding = remember(topInsetsPadding, navBottomPadding, searchBarSpace) {
            object : PaddingValues {
                override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
                override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
                override fun calculateTopPadding() =
                    topInsetsPadding.calculateTopPadding() + searchBarSpace + 6.dp
                override fun calculateBottomPadding() = navBottomPadding + 16.dp
            }
        }
        LazyColumn(
            state = searchListState,
            modifier = Modifier
                .fillMaxSize()
                .horizontalCutoutPadding(applySidebarInset = false)
                .miuixOverScrollVertical(),
            contentPadding = searchContentPadding,
            overscrollEffect = null,
        ) {
            item(key = "search_pinned_count", contentType = "section_header") {
                SmallTitle(
                    text = stringResource(R.string.added_apps_title, pinnedCount, capacity),
                    insideMargin = PaddingValues(start = 28.dp, top = 4.dp, end = 28.dp, bottom = 8.dp),
                )
            }
            if (filteredRows.isEmpty()) {
                item(key = "search_no_match", contentType = "empty_card") {
                    StatusMessageCard(
                        title = stringResource(R.string.no_matching_apps),
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            } else {
                candidateCardRows(
                    keyPrefix = "search",
                    rows = filteredRows,
                    columns = gridColumns,
                    addedSet = addedSet,
                    atLimit = atLimit,
                    canChangeSettings = canChangeSettings,
                    sidebarReady = sidebarReady,
                    onToggle = onToggle,
                )
            }
        }
    }
}

package io.github.mangi.flyna.ui.screen.home

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.flyna.R
import io.github.mangi.flyna.apps.SelectableEntry
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.config.screenShortEdgeDp
import io.github.mangi.flyna.gesture.RadialMenuGeometry
import io.github.mangi.flyna.framework.FrameworkConnectionState
import io.github.mangi.flyna.framework.FrameworkConnectionStatus
import io.github.mangi.flyna.ui.component.CardItem
import io.github.mangi.flyna.ui.component.groupedCardItems
import io.github.mangi.flyna.ui.theme.StatusColors
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal fun LazyListScope.overviewSection(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarEntries: List<SelectableEntry>,
    onOpenPinnedApps: () -> Unit,
    onOpenGestureSettings: () -> Unit,
    onRequestScopes: () -> Unit,
) {
    item(key = "home_overview_title") {
        SmallTitle(
            text = stringResource(R.string.home_overview_title),
            modifier = Modifier.semantics { heading() },
            insideMargin = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
        )
    }
    item(key = "home_overview_cards") {
        OverviewDualCards(
            state = state,
            apps = apps,
            sidebarEntries = sidebarEntries,
            onOpenPinnedApps = onOpenPinnedApps,
            onOpenGestureSettings = onOpenGestureSettings,
            horizontalPadding = LocalHomeCardHorizontalPadding.current,
        )
    }
    item(key = "home_interaction_summary") {
        InteractionSummaryCard(
            state = state,
            onClick = onOpenGestureSettings,
            horizontalPadding = LocalHomeCardHorizontalPadding.current,
        )
    }
    scopeStatusItems(
        state = state,
        onRequestScopes = onRequestScopes,
    )
}

@Composable
internal fun OverviewCardsContent(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarEntries: List<SelectableEntry>,
    onOpenPinnedApps: () -> Unit,
    onOpenGestureSettings: () -> Unit,
    horizontalPadding: PaddingValues = LocalHomeCardHorizontalPadding.current,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SmallTitle(
            text = stringResource(R.string.home_overview_title),
            modifier = Modifier.semantics { heading() },
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp).let {
                PaddingValues(
                    start = horizontalPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr) + 16.dp,
                    top = 8.dp,
                    end = 16.dp,
                    bottom = 8.dp,
                )
            },
        )
        OverviewDualCards(
            state = state,
            apps = apps,
            sidebarEntries = sidebarEntries,
            onOpenPinnedApps = onOpenPinnedApps,
            onOpenGestureSettings = onOpenGestureSettings,
            horizontalPadding = horizontalPadding,
        )
        InteractionSummaryCard(
            state = state,
            onClick = onOpenGestureSettings,
            horizontalPadding = horizontalPadding,
        )
    }
}

@Composable
private fun OverviewDualCards(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarEntries: List<SelectableEntry>,
    onOpenPinnedApps: () -> Unit,
    onOpenGestureSettings: () -> Unit,
    horizontalPadding: PaddingValues,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val shortEdgeDp = remember(context, configuration) { screenShortEdgeDp(context) }
    val capacity = RadialMenuGeometry.calculate(state.settings.radialMenu, shortEdgeDp).pinnedCapacity
    val allEntries = remember(apps, sidebarEntries) { apps + sidebarEntries }
    val entryMap = remember(allEntries) { allEntries.associateBy(SelectableEntry::target) }
    val pinnedEntries = remember(state.settings.pinnedTargets, entryMap) {
        state.settings.pinnedTargets.mapNotNull { entryMap[it] }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontalPadding)
            .padding(bottom = 12.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 触发区域卡：内置底层弧带水印
        Card(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            insideMargin = PaddingValues(0.dp),
            onClick = onOpenGestureSettings,
            showIndication = true,
            pressFeedbackType = PressFeedbackType.Sink,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                CornerArcWatermark(
                    leftEnabled = state.settings.leftCornerEnabled,
                    rightEnabled = state.settings.rightCornerEnabled,
                    arcLengthDp = state.settings.cornerArcLengthDp,
                    arcWidthDp = state.settings.cornerArcWidthDp,
                    modifier = Modifier
                        .matchParentSize()
                        .clipToBounds(),
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.home_trigger_area_title),
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                        BadgeLabel(
                            text = "${state.settings.cornerArcLengthDp}×${state.settings.cornerArcWidthDp}",
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.dp_value, state.settings.cornerArcLengthDp),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.home_arc_width_value, state.settings.cornerArcWidthDp),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
        }

        // 快捷项卡：已固定应用图标横排预览
        Card(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            insideMargin = PaddingValues(16.dp),
            onClick = onOpenPinnedApps,
            showIndication = true,
            pressFeedbackType = PressFeedbackType.Sink,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_pinned_title),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                )
                BadgeLabel(
                    text = stringResource(
                        R.string.home_pinned_count_badge,
                        state.settings.pinnedTargets.size,
                        capacity,
                    ),
                )
            }
            Spacer(Modifier.height(14.dp))
            when {
                pinnedEntries.isNotEmpty() -> {
                    PinnedIconsStrip(entries = pinnedEntries, capacity = capacity)
                }
                state.settings.pinnedTargets.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.home_pinned_more_only),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                else -> {
                    Text(
                        text = "${state.settings.pinnedTargets.size}",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun PinnedIconsStrip(entries: List<SelectableEntry>, capacity: Int) {
    val ringColor = MiuixTheme.colorScheme.surfaceContainer
    Row(
        horizontalArrangement = Arrangement.spacedBy((-5).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val outlineColor = MiuixTheme.colorScheme.outline.copy(alpha = 0.35f)
        entries.take(capacity).forEach { entry ->
            val iconBitmap = remember(entry.icon) { entry.icon.asImageBitmap() }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .background(ringColor, CircleShape)
                    .padding(1.5.dp),
            ) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .border(0.5.dp, outlineColor, CircleShape),
                )
            }
        }
    }
}

@Composable
private fun CornerArcWatermark(
    leftEnabled: Boolean,
    rightEnabled: Boolean,
    arcLengthDp: Int,
    arcWidthDp: Int,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MiuixTheme.colorScheme.primary
    val neutralColor = StatusColors.neutral
    val lengthFraction = ((arcLengthDp - ModulePreferences.MIN_CORNER_ARC_LENGTH_DP).toFloat() /
        (ModulePreferences.MAX_CORNER_ARC_LENGTH_DP - ModulePreferences.MIN_CORNER_ARC_LENGTH_DP))
        .coerceIn(0f, 1f)
    val widthFraction = ((arcWidthDp - ModulePreferences.MIN_CORNER_ARC_WIDTH_DP).toFloat() /
        (ModulePreferences.MAX_CORNER_ARC_WIDTH_DP - ModulePreferences.MIN_CORNER_ARC_WIDTH_DP))
        .coerceIn(0f, 1f)

    Canvas(modifier = modifier) {
        val strokeWidth = (4.dp.toPx() + 5.dp.toPx() * widthFraction)
        val arcRadius = 24.dp.toPx()
        val sweep = 36f + 44f * lengthFraction
        val leftColor = if (leftEnabled) primaryColor.copy(alpha = 0.24f) else neutralColor.copy(alpha = 0.14f)
        val rightColor = if (rightEnabled) primaryColor.copy(alpha = 0.24f) else neutralColor.copy(alpha = 0.14f)

        // 左下角弧带示意
        val leftInset = strokeWidth * 0.5f + 2.dp.toPx()
        val leftCenterY = size.height - leftInset - arcRadius
        val leftCenterX = leftInset + arcRadius
        drawArc(
            color = leftColor,
            startAngle = 180f - sweep,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(leftCenterX - arcRadius, leftCenterY - arcRadius),
            size = Size(arcRadius * 2f, arcRadius * 2f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )

        // 右下角弧带示意
        val rightCenterX = size.width - leftInset - arcRadius
        val rightCenterY = size.height - leftInset - arcRadius
        drawArc(
            color = rightColor,
            startAngle = 0f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(rightCenterX - arcRadius, rightCenterY - arcRadius),
            size = Size(arcRadius * 2f, arcRadius * 2f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun InteractionSummaryCard(
    state: FrameworkConnectionState,
    onClick: () -> Unit,
    horizontalPadding: PaddingValues,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontalPadding)
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(vertical = 14.dp, horizontal = 8.dp),
        onClick = onClick,
        showIndication = true,
        pressFeedbackType = PressFeedbackType.Sink,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InteractionCell(
                label = stringResource(R.string.home_interaction_mini),
                enabled = state.settings.handleSwipeUpToMiniEnabled,
                modifier = Modifier.weight(1f),
            )
            VerticalHairline()
            InteractionCell(
                label = stringResource(R.string.home_interaction_landscape),
                enabled = state.settings.pauseInLandscape,
                modifier = Modifier.weight(1f),
            )
            VerticalHairline()
            InteractionCell(
                label = stringResource(R.string.home_interaction_game),
                enabled = state.settings.pauseInGameMode,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun InteractionCell(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(if (enabled) R.string.state_on else R.string.state_off),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}

@Composable
private fun VerticalHairline() {
    Box(
        modifier = Modifier
            .width(0.5.dp)
            .fillMaxHeight()
            .padding(vertical = 4.dp)
            .background(MiuixTheme.colorScheme.dividerLine),
    )
}

internal fun LazyListScope.scopeStatusItems(
    state: FrameworkConnectionState,
    onRequestScopes: () -> Unit,
    horizontalPadding: PaddingValues = PaddingValues(horizontal = 12.dp),
) {
    val startPad = horizontalPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
    item(key = "home_scope_title") {
        SmallTitle(
            text = stringResource(R.string.scope_section_title),
            modifier = Modifier.semantics { heading() },
            insideMargin = PaddingValues(start = startPad + 16.dp, top = 8.dp, end = 16.dp, bottom = 8.dp),
        )
    }
    val connected = state.status == FrameworkConnectionStatus.Connected
    groupedCardItems(
        keyPrefix = "home_scopes",
        outerHorizontalPadding = startPad,
        outerBottomPadding = 12.dp,
        items = SCOPE_ENTRIES.map { spec ->
            val granted = connected && spec.packageName in state.grantedScopes
            CardItem(spec.packageName) {
                BasicComponent(
                    title = stringResource(spec.titleRes),
                    summary = spec.packageName,
                    endActions = {
                        if (connected) {
                            BadgeLabel(
                                text = stringResource(
                                    if (granted) R.string.scope_granted_badge else R.string.scope_missing_badge,
                                ),
                                contentColor = if (granted) StatusColors.healthy else StatusColors.warning,
                                containerColor = if (granted) {
                                    StatusColors.runStateContainer(io.github.mangi.flyna.ui.theme.ModuleRunState.Running)
                                } else {
                                    StatusColors.warningContainer()
                                },
                            )
                        } else {
                            Text(
                                text = "--",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    },
                    onClick = if (!granted && state.canRequestScope) onRequestScopes else null,
                )
            }
        },
    )
}

@Composable
internal fun BadgeLabel(
    text: String,
    contentColor: Color = MiuixTheme.colorScheme.primary,
    containerColor: Color = MiuixTheme.colorScheme.secondaryContainer,
) {
    Text(
        text = text,
        modifier = Modifier
            .squircleBackground(containerColor, 6.dp)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = contentColor,
        maxLines = 1,
    )
}

private data class ScopeSpec(
    val packageName: String,
    @param:StringRes val titleRes: Int,
)

private val SCOPE_ENTRIES = listOf(
    ScopeSpec("system", R.string.scope_system_label),
    ScopeSpec("com.android.systemui", R.string.scope_systemui_label),
    ScopeSpec("com.android.launcher", R.string.scope_launcher_label),
    ScopeSpec("com.coloros.smartsidebar", R.string.scope_sidebar_label),
)

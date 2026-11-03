package io.github.mangi.flyna.ui.screen.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.flyna.R
import io.github.mangi.flyna.config.RadialMenuSettings
import io.github.mangi.flyna.framework.FrameworkConnectionState
import io.github.mangi.flyna.gesture.CornerSide
import io.github.mangi.flyna.gesture.RadialGeometry
import io.github.mangi.flyna.gesture.RadialMenuGeometry
import io.github.mangi.flyna.ui.component.CardItem
import io.github.mangi.flyna.window.OverlaySafeInsets
import io.github.mangi.flyna.window.RadialIconGeometry
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.LengthConversion
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 远端确认值与拖动草稿分离；示例和容量始终使用同一份 shown 几何。 */
@Composable
internal fun radialSettingsItems(
    state: FrameworkConnectionState,
    shortEdgeDp: Int,
    onCommit: (RadialMenuSettings) -> Unit,
): List<CardItem> {
    val confirmed = state.settings.radialMenu.normalized(shortEdgeDp)
    var draft by remember(confirmed) { mutableStateOf<RadialMenuSettings?>(null) }
    val shown = draft ?: confirmed
    val enabled = state.canChangeSettings && state.settings.enabled
    LaunchedEffect(enabled, state.issue) { if (!enabled || state.issue != null) draft = null }
    val menu = RadialMenuGeometry.calculate(shown, shortEdgeDp)
    val specs = listOf(
        RadialSettingSpec(
            stringResource(R.string.radial_icon_size_title),
            stringResource(R.string.radial_icon_size_summary),
            confirmed.iconSizeDp,
            RadialMenuSettings.MIN_ICON_DP..RadialMenuSettings.MAX_ICON_DP,
        ) { settings, value -> settings.copy(iconSizeDp = value) },
        RadialSettingSpec(
            stringResource(R.string.radial_radius_title),
            stringResource(R.string.radial_radius_summary, shortEdgeDp),
            confirmed.radiusDp,
            shown.minimumRadiusDp().coerceAtMost(shortEdgeDp)..shortEdgeDp,
        ) { settings, value -> settings.copy(radiusDp = value) },
        RadialSettingSpec(
            stringResource(R.string.radial_ring_gap_title),
            stringResource(R.string.radial_ring_gap_summary),
            confirmed.ringGapDp,
            0..RadialMenuSettings.MAX_GAP_DP,
        ) { settings, value -> settings.copy(ringGapDp = value) },
        RadialSettingSpec(
            stringResource(R.string.radial_item_gap_title),
            stringResource(R.string.radial_item_gap_summary),
            confirmed.itemGapDp,
            0..RadialMenuSettings.MAX_GAP_DP,
        ) { settings, value -> settings.copy(itemGapDp = value) },
        RadialSettingSpec(
            stringResource(R.string.radial_ring_count_title),
            stringResource(R.string.radial_ring_count_summary, shown.ringCount, shown.maxRingCount()),
            confirmed.ringCount,
            1..shown.maxRingCount(),
            isCount = true,
        ) { settings, value -> settings.copy(ringCount = value) },
    )
    return listOf(
        CardItem("preview") {
            Text(
                text = stringResource(R.string.radial_capacity_summary, menu.pinnedCapacity),
                modifier = Modifier.padding(16.dp),
            )
            RadialSettingsPreview(shown, shortEdgeDp, state.settings.leftCornerEnabled)
        },
    ) + specs.mapIndexed { index, spec ->
        CardItem("dimension$index") {
            DpSliderPreference(
                icon = MiuixIcons.Glass.LengthConversion,
                confirmedValue = spec.value,
                isUpdating = state.isUpdating,
                enabled = enabled,
                title = spec.title,
                summary = spec.summary,
                valueRange = spec.range,
                discreteSteps = true,
                isCount = spec.isCount,
                onPreviewUpdate = { draft = spec.change(confirmed, it.toInt()).normalized(shortEdgeDp) },
                onPreviewFinish = { draft = null },
                onCommit = { value ->
                    val next = spec.change(confirmed, value).normalized(shortEdgeDp)
                    draft = next.takeIf { it != confirmed }
                    if (next != confirmed) onCommit(next)
                },
            )
        }
    }
}

private data class RadialSettingSpec(
    val title: String,
    val summary: String,
    val value: Int,
    val range: IntRange,
    val isCount: Boolean = false,
    val change: (RadialMenuSettings, Int) -> RadialMenuSettings,
)

@Composable
internal fun RadialSettingsPreview(settings: RadialMenuSettings, shortEdgeDp: Int, onLeft: Boolean) {
    val color = MiuixTheme.colorScheme.primary
    val iconColor = MiuixTheme.colorScheme.onPrimary
    Canvas(Modifier.fillMaxWidth().height(260.dp).padding(12.dp)) {
        val menu = RadialMenuGeometry.calculate(settings, shortEdgeDp)
        val metrics = RadialIconGeometry.fit(size.width, size.height, density, OverlaySafeInsets(), menu.capacity, settings, shortEdgeDp)
        val layout = RadialGeometry.layout(
            if (onLeft) CornerSide.Left else CornerSide.Right,
            size.width, size.height, metrics.radius, menu.capacity, rings = metrics.rings,
        )
        val origin = Offset(layout.origin.x, layout.origin.y)
        val radius = menu.settings.radiusDp * metrics.pixelsPerBaseDp
        val start = if (onLeft) 270f else 180f
        drawArc(color.copy(alpha = 0.12f), start, 90f, true,
            origin - Offset(radius, radius), Size(radius * 2f, radius * 2f))
        metrics.rings.forEach { ring ->
            drawArc(color.copy(alpha = 0.4f), start, 90f, false,
                origin - Offset(ring.radius, ring.radius), Size(ring.radius * 2f, ring.radius * 2f),
                style = Stroke(1.dp.toPx()))
        }
        layout.itemCenters.forEachIndexed { index, center ->
            val point = Offset(center.x, center.y)
            drawCircle(color.copy(alpha = 0.88f), metrics.iconDiameter / 2f, point)
            if (index == layout.itemCenters.lastIndex) {
                for (dot in -1..1) drawCircle(iconColor, metrics.iconDiameter * 0.04f,
                    point + Offset(dot * metrics.iconDiameter * 0.18f, 0f))
            }
        }
    }
}

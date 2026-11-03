package io.github.mangi.flyna.gesture

import io.github.mangi.flyna.config.RadialMenuSettings
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

class RadialMenuGeometryTest {
    @Test
    fun defaultsKeepSixPinsAndReserveMore() {
        val menu = RadialMenuGeometry.calculate(RadialMenuSettings(), 400)
        assertEquals(1, menu.rings.size)
        assertEquals(6, menu.pinnedCapacity)
        assertEquals(menu.pinnedCapacity + 1, menu.capacity)
    }

    @Test
    fun capacityRespondsToSizeRadiusSpacingAndSelectedRingCount() {
        fun capacity(icon: Int = 44, radius: Int = 272, gap: Int = 12, rings: Int = 3) =
            RadialMenuGeometry.calculate(RadialMenuSettings(icon, radius, gap, rings), 400).pinnedCapacity
        assertTrue(capacity(rings = 3) > 6)
        assertTrue(capacity(icon = 24) > capacity(icon = 72))
        assertTrue(capacity(radius = 400) > capacity(radius = 200))
        assertTrue(capacity(gap = 0) > capacity(gap = 48))
        assertTrue(capacity(rings = 3) > capacity(rings = 1))
        assertTrue(
            RadialMenuGeometry.calculate(RadialMenuSettings(itemGapDp = 0), 400).capacity >
                RadialMenuGeometry.calculate(RadialMenuSettings(itemGapDp = 48), 400).capacity,
        )
    }

    @Test
    fun sameRingGapChangesPositionsEvenBeforeCapacityChanges() {
        val compact = RadialMenuGeometry.calculate(RadialMenuSettings(itemGapDp = 0), 400)
        val spaced = RadialMenuGeometry.calculate(RadialMenuSettings(itemGapDp = 4), 400)
        assertEquals(compact.capacity, spaced.capacity)
        assertTrue(spaced.rings.first().itemAngle > compact.rings.first().itemAngle)
        val compactLayout = RadialGeometry.layout(CornerSide.Left, 400f, 890f,
            compact.rings.first().radius, compact.capacity, rings = compact.rings)
        val spacedLayout = RadialGeometry.layout(CornerSide.Left, 400f, 890f,
            spaced.rings.first().radius, spaced.capacity, rings = spaced.rings)
        val first = spacedLayout.itemCenters[0]
        val second = spacedLayout.itemCenters[1]
        val diameterWithPadding = spaced.settings.iconSizeDp + 2f * RadialMenuSettings.ITEM_PADDING_DP
        assertEquals(4f, hypot(first.x - second.x, first.y - second.y) - diameterWithPadding, 0.001f)
        assertTrue(hypot(first.x - compactLayout.itemCenters[0].x,
            first.y - compactLayout.itemCenters[0].y) > 0.1f)
    }

    @Test
    fun itemGapIsSanitizedAndPartialRingIsCenteredAtFixedChordLength() {
        assertEquals(0, RadialMenuSettings(itemGapDp = -1).sanitized().itemGapDp)
        assertEquals(48, RadialMenuSettings(itemGapDp = 100).sanitized().itemGapDp)
        val menu = RadialMenuGeometry.calculate(RadialMenuSettings(itemGapDp = 12), 400)
        val ring = menu.rings.first()
        for (side in CornerSide.entries) {
            val layout = RadialGeometry.layout(side, 400f, 890f, ring.radius, 3, rings = menu.rings)
            val angles = layout.itemCenters.map { center ->
                val dx = kotlin.math.abs(center.x - layout.origin.x)
                kotlin.math.atan2(layout.origin.y - center.y, dx)
            }.sorted()
            assertEquals(kotlin.math.PI.toFloat() / 4f, (angles.first() + angles.last()) / 2f, 0.001f)
            assertEquals(ring.itemAngle, angles[1] - angles[0], 0.001f)
            assertEquals(ring.itemAngle, angles[2] - angles[1], 0.001f)
        }
    }

    @Test
    fun dimensionsClampAndChangingInputsReducesRingRange() {
        val large = RadialMenuSettings(iconSizeDp = 24, radiusDp = 900, ringGapDp = 0, ringCount = Int.MAX_VALUE).normalized(400)
        assertEquals(400, large.radiusDp)
        assertEquals(large.maxRingCount(), large.ringCount)
        for (smaller in listOf(large.copy(iconSizeDp = 72), large.copy(radiusDp = 140), large.copy(ringGapDp = 48))) {
            val normalized = smaller.normalized(400)
            assertTrue(normalized.maxRingCount() < large.maxRingCount())
            assertEquals(normalized.maxRingCount(), normalized.ringCount)
        }
        val invalid = RadialMenuSettings(-20, -1, -50, -2).normalized(400)
        assertEquals(24, invalid.iconSizeDp)
        assertEquals(0, invalid.ringGapDp)
        assertEquals(1, invalid.ringCount)
        assertEquals(invalid.minimumRadiusDp(), invalid.radiusDp)
    }

    @Test
    fun shortEdgeClampsRadiusAndCapacityAndReservesExactlyOneMore() {
        val settings = RadialMenuSettings(radiusDp = 900, ringCount = Int.MAX_VALUE)
        val small = RadialMenuGeometry.calculate(settings, 200)
        val large = RadialMenuGeometry.calculate(settings, 400)
        assertEquals(200, small.settings.radiusDp)
        assertTrue(large.capacity > small.capacity)
        assertEquals(large.rings.sumOf { it.capacity }, large.capacity)
        assertEquals(large.capacity - 1, large.pinnedCapacity)
        assertEquals(1, settings.normalized(1).radiusDp)
        assertEquals(1, settings.normalized(1).ringCount)
    }

    @Test
    fun ringLimitKeepsInnermostCircleAboveDiagonalExtent() {
        for (icon in listOf(24, 44, 72)) {
            val settings = RadialMenuSettings(icon, 400, 12, Int.MAX_VALUE).normalized(400)
            val extent = icon / 2f + RadialMenuSettings.ITEM_PADDING_DP
            val outer = settings.radiusDp - extent - RadialMenuSettings.EDGE_MARGIN_DP
            val inner = outer - (settings.ringCount - 1) * settings.ringPitchDp()
            assertTrue(inner >= kotlin.math.sqrt(2f) * extent)
            assertTrue(inner - settings.ringPitchDp() < kotlin.math.sqrt(2f) * extent)
        }
    }

    @Test
    fun moreStaysOnOuterRingAndMirrorsWithApplicationOrder() {
        val menu = RadialMenuGeometry.calculate(RadialMenuSettings(ringCount = 3), 400)
        val left = RadialGeometry.layout(CornerSide.Left, 400f, 890f, menu.rings.first().radius,
            menu.capacity, rings = menu.rings)
        val right = RadialGeometry.layout(CornerSide.Right, 400f, 890f, menu.rings.first().radius,
            menu.capacity, rings = menu.rings)
        left.itemCenters.zip(right.itemCenters).forEach { (l, r) ->
            assertEquals(400f, l.x + r.x, 0.001f)
            assertEquals(l.y, r.y, 0.001f)
        }
        assertTrue(left.itemCenters.first().y < left.itemCenters[1].y)
        assertTrue(left.itemCenters.first().y < left.itemCenters.last().y)
        val more = left.itemCenters.last()
        assertEquals(menu.rings.first().radius, hypot(more.x, more.y - 890f), 0.001f)
        assertTrue(left.itemCenters.dropLast(1).any { hypot(it.x, it.y - 890f) < menu.rings.first().radius - 1f })
    }
}

package io.github.mangi.flyna.window

import io.github.mangi.flyna.gesture.CornerSide
import io.github.mangi.flyna.gesture.GesturePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutMenuGeometryTest {
    @Test
    fun menuOpensInsideBothCornersAndStaysOnScreen() {
        for (side in CornerSide.entries) {
            val icon = GesturePoint(if (side == CornerSide.Left) 100f else 300f, 760f)
            val bounds = ShortcutMenuGeometry.place(icon, side, 400f, 800f, 1f, 4, 48f)
            assertTrue(bounds.left >= 12f)
            assertTrue(bounds.right <= 388f)
            assertTrue(bounds.top >= 12f)
            assertTrue(bounds.bottom <= 788f)
            if (side == CornerSide.Left) assertTrue(bounds.left > icon.x)
            else assertTrue(bounds.right < icon.x)
            for (row in 0..3) {
                assertEquals(row, bounds.rowAt(bounds.left + 20f, bounds.top + (row + 0.5f) * bounds.rowHeight))
            }
            assertNull(bounds.rowAt(bounds.right + 1f, bounds.top + 5f))
            assertNull(bounds.rowAt(bounds.left + 5f, bounds.bottom))
        }
    }

    @Test
    fun menuAvoidsKeyboardCutoutAndSystemBars() {
        for (side in CornerSide.entries) {
            val bounds = ShortcutMenuGeometry.place(GesturePoint(200f, 500f), side,
                400f, 800f, 1f, 4, 48f, OverlaySafeInsets(24f, 40f, 16f, 320f))
            assertTrue(bounds.left >= 36f)
            assertTrue(bounds.right <= 372f)
            assertTrue(bounds.top >= 52f)
            assertTrue(bounds.bottom <= 468f)
            assertEquals(3, bounds.rowAt(bounds.left + 1f, bounds.bottom - 1f))
        }
    }

    @Test
    fun narrowLandscapeWindowClampsMenuWidth() {
        val bounds = ShortcutMenuGeometry.place(GesturePoint(40f, 80f), CornerSide.Left,
            180f, 250f, 1f, 4, 48f)
        assertEquals(156f, bounds.width, 0f)
        assertTrue(bounds.bottom <= 238f)
    }

    @Test
    fun manyRowsShrinkToAvailableHeightAndRespectRowBoundaries() {
        val bounds = ShortcutMenuGeometry.place(GesturePoint(200f, 400f), CornerSide.Left,
            400f, 800f, 1f, 100, 48f)
        assertTrue(bounds.rowHeight < 48f)
        assertEquals(776f / 100, bounds.rowHeight, 0.001f)
        assertEquals(0, bounds.rowAt(bounds.left, bounds.top))
        assertEquals(1, bounds.rowAt(bounds.left, bounds.top + bounds.rowHeight))
        assertNull(bounds.rowAt(bounds.left, bounds.bottom))
        assertNull(bounds.rowAt(bounds.left - 1f, bounds.top))
    }

    @Test
    fun menuSwitchesSidesWhenAnInnerRingIconHasNoRoom() {
        val rightCorner = ShortcutMenuGeometry.place(GesturePoint(80f, 300f), CornerSide.Right,
            400f, 800f, 1f, 3, 48f)
        assertTrue(rightCorner.left > 80f)
        val leftCorner = ShortcutMenuGeometry.place(GesturePoint(320f, 300f), CornerSide.Left,
            400f, 800f, 1f, 3, 48f)
        assertTrue(leftCorner.right < 320f)
    }
}

package io.github.mangi.flyna.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CornerGestureEngineTest {
    private val region = CornerTriggerRegion.create(
        1000f, 2000f, CornerArc(50f, 1950f, 50f), CornerArc(950f, 1950f, 50f), 84, 1f,
    )
    private val config = CornerGestureConfig(region, 8f, 8f, true, true)

    @Test
    fun edgeDownArmsWithoutShowingMenuAndUpwardMovementRevealsOnce() {
        for (right in listOf(false, true)) {
            val engine = CornerGestureEngine()
            val x = if (right) 984f else 16f
            assertEquals(GestureAction.Ignore, engine.down(0, x, 1984f, config, 100L))
            assertEquals(GesturePhase.Armed, engine.phase)
            assertFalse(engine.isMenuReady)
            val action = engine.move(0, 1, x, 1976f, config, 110L)
            assertTrue(action is GestureAction.Activate)
            assertEquals(if (right) CornerSide.Right else CornerSide.Left, (action as GestureAction.Activate).side)
            assertEquals(x, action.originX, 0f)
            assertTrue(engine.isMenuReady)
            assertTrue(engine.move(0, 1, x, 1970f, config, 120L) is GestureAction.Update)
            assertTrue(engine.up(0) is GestureAction.Commit)
        }
    }

    @Test
    fun tapsAndShortSwipesCannotCommitInvisibleSelection() {
        val engine = CornerGestureEngine()
        engine.down(0, 16f, 1984f, config, 100L)
        assertEquals(GestureAction.Ignore, engine.move(0, 1, 20f, 1980f, config, 110L))
        engine.setSelection(0)
        assertEquals(null, engine.selectedIndex)
        assertEquals(GestureAction.Cancel, engine.up(0))
        assertFalse(engine.isMenuReady)
    }

    @Test
    fun shallowSteepAndDelayedUpwardSwipesDoNotNeedAnAngleGate() {
        for ((x, y) in listOf(24f to 1976f, 80f to 1976f, 16f to 1900f)) {
            for (delay in listOf(10L, 353L, 1200L)) {
                val engine = CornerGestureEngine()
                engine.down(0, 16f, 1984f, config, 100L)
                assertTrue(engine.move(0, 1, x, y, config, 100L + delay) is GestureAction.Activate)
            }
        }
    }

    @Test
    fun inwardHorizontalSwipeRevealsAtTheSameThresholdOnEitherCorner() {
        for (right in listOf(false, true)) {
            val engine = CornerGestureEngine()
            val x = if (right) 984f else 16f
            val direction = if (right) -1f else 1f
            engine.down(0, x, 1984f, config, 100L)
            assertEquals(GestureAction.Ignore, engine.move(0, 1, x + direction * 7f, 1984f, config, 110L))
            assertFalse(engine.isMenuReady)
            val action = engine.move(0, 1, x + direction * 8f, 1984f, config, 120L)
            assertTrue(action is GestureAction.Activate)
            assertEquals(if (right) CornerSide.Right else CornerSide.Left, (action as GestureAction.Activate).side)
            assertTrue(engine.move(0, 1, x + direction * 24f, 1984f, config, 130L) is GestureAction.Update)
            assertTrue(engine.move(0, 1, x + direction * 24f, 1976f, config, 140L) is GestureAction.Update)
            assertTrue(engine.up(0) is GestureAction.Commit)
        }
    }

    @Test
    fun horizontalJitterCannotCommitAndDownwardOrOutwardSwipesStillYield() {
        for (right in listOf(false, true)) {
            val x = if (right) 984f else 16f
            val direction = if (right) -1f else 1f
            val shortSwipe = CornerGestureEngine()
            shortSwipe.down(0, x, 1984f, config, 100L)
            assertEquals(GestureAction.Ignore, shortSwipe.move(0, 1, x + direction * 7f, 1984f, config, 110L))
            assertEquals(GestureAction.Cancel, shortSwipe.up(0))
            for ((dx, dy) in listOf(-10f to 0f, 0f to 10f, 24f to 10f)) {
                val engine = CornerGestureEngine()
                engine.down(0, x, 1984f, config, 100L)
                engine.move(0, 1, x + direction * dx, 1984f + dy, config, 110L)
                assertEquals(GesturePhase.Yielded, engine.phase)
                assertFalse(engine.isMenuReady)
            }
        }
    }

    @Test
    fun startingOutsideArcCannotEnterAndActivateMidStream() {
        val engine = CornerGestureEngine()
        assertEquals(GestureAction.PassThrough, engine.down(0, 40f, 1960f, config, 100L))
        assertEquals(GestureAction.PassThrough, engine.move(0, 1, 16f, 1984f, config, 110L))
        assertEquals(GestureAction.PassThrough, engine.move(0, 1, 40f, 1950f, config, 120L))
    }

    @Test
    fun multiTouchReverseAndInvalidSamplesEndCandidateWithoutRearming() {
        for ((count, x, y) in listOf(Triple(2, 20f, 1980f), Triple(1, 6f, 1984f), Triple(1, Float.NaN, 1980f))) {
            val engine = CornerGestureEngine()
            engine.down(0, 16f, 1984f, config, 100L)
            engine.move(0, count, x, y, config, 110L)
            assertEquals(GesturePhase.Yielded, engine.phase)
            assertEquals(GestureAction.PassThrough, engine.move(0, 1, 50f, 1950f, config, 120L))
            engine.down(0, 16f, 1984f, config, 130L)
            assertTrue(engine.move(0, 1, 30f, 1970f, config, 140L) is GestureAction.Activate)
        }
    }

    @Test
    fun activatedMenuCancelsOnSecondPointerOrWrongPointer() {
        for ((pointer, count) in listOf(0 to 2, 1 to 1)) {
            val engine = CornerGestureEngine()
            engine.down(0, 16f, 1984f, config, 100L)
            engine.move(0, 1, 30f, 1970f, config, 110L)
            assertEquals(GestureAction.Cancel, engine.move(pointer, count, 40f, 1960f, config, 120L))
            assertFalse(engine.isMenuReady)
        }
    }

    @Test
    fun protectedSwipePromptsOnceAndCannotOpenOrCommitMenu() {
        val engine = CornerGestureEngine()
        engine.down(0, 16f, 1984f, config, 0L, requiresConfirmation = true)
        assertEquals(GestureAction.RequireRepeat, engine.move(0, 1, 32f, 1976f, config, 100L))
        assertFalse(engine.isMenuReady)
        assertEquals(GesturePhase.AwaitingRepeat, engine.phase)
        assertEquals(GestureAction.Ignore, engine.move(0, 1, 40f, 1968f, config, 150L))
        engine.setSelection(1)
        assertEquals(null, engine.selectedIndex)
        assertEquals(GestureAction.Ignore, engine.up(0))
        assertFalse(engine.isMenuReady)
    }

    @Test
    fun secondSwipeOnSameSideActivatesAndConsumesConfirmation() {
        val engine = CornerGestureEngine()
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 100L))
        assertTrue(swipe(engine, 2100L) is GestureAction.Activate)
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 2200L))
    }

    @Test
    fun confirmationExpiresAndMustBeRepeatedOnSameSide() {
        val expired = CornerGestureEngine()
        swipe(expired, 100L)
        assertEquals(GestureAction.RequireRepeat, swipe(expired, 2101L))

        val switched = CornerGestureEngine()
        swipe(switched, 100L)
        assertEquals(GestureAction.RequireRepeat, swipe(switched, 200L, right = true))
        assertTrue(swipe(switched, 300L, right = true) is GestureAction.Activate)
    }

    @Test
    fun invalidGesturesDoNotCountAsFirstSwipe() {
        val engine = CornerGestureEngine()
        engine.down(0, 16f, 1984f, config, 0L, requiresConfirmation = true)
        engine.move(0, 1, 20f, 1980f, config, 100L)
        engine.up(0)
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 200L))

        engine.resetConfirmation()
        engine.down(0, 16f, 1984f, config, 0L, requiresConfirmation = true)
        engine.move(0, 2, 32f, 1976f, config, 300L)
        engine.up(0)
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 400L))
    }

    @Test
    fun cancelledFirstSwipeDoesNotUnlockNextSwipe() {
        val engine = CornerGestureEngine()
        engine.down(0, 16f, 1984f, config, 0L, requiresConfirmation = true)
        engine.move(0, 1, 32f, 1976f, config, 100L)
        engine.cancel()
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 200L))
    }

    @Test
    fun missingUpDoesNotTurnOneStreamIntoTwoSwipes() {
        val engine = CornerGestureEngine()
        engine.down(0, 16f, 1984f, config, 0L, requiresConfirmation = true)
        engine.move(0, 1, 32f, 1976f, config, 100L)
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 200L))
    }

    @Test
    fun environmentResetAndUnprotectedGestureDiscardOldConfirmation() {
        val engine = CornerGestureEngine()
        swipe(engine, 100L)
        engine.resetConfirmation()
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 200L))
        engine.down(0, 16f, 1984f, config, 0L)
        assertTrue(engine.move(0, 1, 32f, 1976f, config, 300L) is GestureAction.Activate)
        engine.up(0)
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 400L))
    }

    @Test
    fun resetAndCancelAfterCompletedFirstSwipeDiscardConfirmation() {
        val engine = CornerGestureEngine()
        swipe(engine, 100L)
        engine.cancel()
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 200L))
        engine.resetConfirmation()
        assertEquals(GestureAction.RequireRepeat, swipe(engine, 300L))
    }

    private fun swipe(engine: CornerGestureEngine, time: Long, right: Boolean = false): GestureAction {
        engine.down(0, if (right) 984f else 16f, 1984f, config, (time - 10L).coerceAtLeast(0L), requiresConfirmation = true)
        val action = engine.move(0, 1, if (right) 968f else 32f, 1976f, config, time)
        engine.up(0)
        return action
    }

    @Test
    fun menuDistanceFollowsTouchSlopAndIgnoresArcLength() {
        val small = AdaptiveCornerGestureConfig.create(region, 10f, 2f, true, true)
        val wide = AdaptiveCornerGestureConfig.create(region.copy(arcLength = 160f), 10f, 2f, true, true)
        val largeSlop = AdaptiveCornerGestureConfig.create(region, 30f, 2f, true, true)
        assertEquals(10f, small.activationDistance, 0f)
        assertEquals(small.activationDistance, wide.activationDistance, 0f)
        assertEquals(30f, largeSlop.activationDistance, 0f)
    }
}

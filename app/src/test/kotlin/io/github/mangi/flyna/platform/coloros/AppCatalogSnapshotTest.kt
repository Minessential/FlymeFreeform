package io.github.mangi.flyna.platform.coloros

import io.github.mangi.flyna.config.ModuleSettingsSnapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCatalogSnapshotTest {
    @Test
    fun lateCatalogCannotReplaceNewerSelection() {
        val requested = ModuleSettingsSnapshot()
        val completed = AppCatalogSnapshot(settings = requested)
        assertTrue(completed.matches(requested, 400))
        assertFalse(completed.matches(requested.copy(pinsSaved = true), 400))
    }

    @Test
    fun radialSettingsAndDisplayBoundsInvalidatePreparedIcons() {
        val requested = ModuleSettingsSnapshot()
        val completed = AppCatalogSnapshot(settings = requested, shortEdgeDp = 400)
        val radial = requested.radialMenu
        for (changed in listOf(
            radial.copy(iconSizeDp = 48), radial.copy(radiusDp = 300),
            radial.copy(ringGapDp = 24), radial.copy(ringCount = 2), radial.copy(itemGapDp = 4),
        )) {
            assertFalse(completed.matches(requested.copy(radialMenu = changed), 400))
        }
        assertFalse(completed.matches(requested, 401))
    }

    @Test
    fun unrelatedGestureSettingsDoNotInvalidatePreparedIcons() {
        val requested = ModuleSettingsSnapshot()
        val completed = AppCatalogSnapshot(settings = requested)
        assertTrue(completed.matches(requested.copy(cornerArcLengthDp = 92, enabled = true), 400))
    }
}

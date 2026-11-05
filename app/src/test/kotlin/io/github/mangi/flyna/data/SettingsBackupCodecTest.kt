package io.github.mangi.flyna.data

import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.config.ModuleSettingsSnapshot
import io.github.mangi.flyna.config.OutsideTapCloseMode
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.ui.theme.ThemeAccentColor
import io.github.mangi.flyna.ui.theme.ThemeColorMode
import io.github.mangi.flyna.ui.theme.ThemeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

class SettingsBackupCodecTest {
    @Test
    fun roundTripPreservesAppearanceAndModuleSettings() {
        val theme = ThemeConfig(
            colorMode = ThemeColorMode.Dark,
            useMonet = true,
            paletteStyle = ThemePaletteStyle.Vibrant,
            accentColor = ThemeAccentColor.Purple,
            pureBlack = true,
            blurEnabled = false,
        )
        val settings = ModuleSettingsSnapshot(
            radialMenu = io.github.mangi.flyna.config.RadialMenuSettings(56, 350, 24, 3, 20),
            enabled = true,
            shortcutHoverDelayMs = 850,
            hideSystemSidebarUi = true,
            leftCornerEnabled = false,
            rightCornerEnabled = true,
            cornerArcLengthDp = 120,
            cornerArcWidthDp = 16,
            pinsSaved = true,
            pinnedTargets = listOf(
                PinnedTarget.App("com.example.one", "com.example.one.MainActivity"),
                PinnedTarget.Sidebar(PinnedTarget.Kind.Tool, "screenshot", 0),
            ),
            outsideTapCloseMode = OutsideTapCloseMode.DoubleTap,
            handleSwipeUpToMiniEnabled = false,
            pauseInLandscape = true,
            pauseInGameMode = false,
            preventMistouchInLandscape = true,
            preventMistouchInGameMode = true,
        )

        val encoded = SettingsBackupCodec.encode(theme, settings)
        val decoded = requireNotNull(SettingsBackupCodec.decode(encoded))

        assertEquals(theme, decoded.themeConfig)
        assertEquals(settings, decoded.moduleSettings)
    }

    @Test
    fun decodeCoercesOutOfRangeValuesAndRepairsDisabledCorners() {
        val raw = """
            {
              "version": 1,
              "appearance": {
                "colorMode": "unknown_mode",
                "useMonet": true,
                "paletteStyle": "Unsupported",
                "accentColor": "missing"
              },
              "module": {
                "enabled": true,
                "leftCornerEnabled": false,
                "rightCornerEnabled": false,
                "cornerArcLengthDp": 999,
                "cornerArcWidthDp": 1,
                "pinsSaved": false,
                "pinnedTargets": "",
                "outsideTapCloseMode": 42
              }
            }
        """.trimIndent()

        val decoded = requireNotNull(SettingsBackupCodec.decode(raw))
        assertEquals(ThemeColorMode.System, decoded.themeConfig.colorMode)
        assertEquals(ThemePaletteStyle.TonalSpot, decoded.themeConfig.paletteStyle)
        assertEquals(ThemeAccentColor.Default, decoded.themeConfig.accentColor)

        val module = assertNotNullAndReturn(decoded.moduleSettings)
        assertTrue(module.leftCornerEnabled)
        assertTrue(module.rightCornerEnabled)
        assertEquals(ModulePreferences.MAX_CORNER_ARC_LENGTH_DP, module.cornerArcLengthDp)
        assertEquals(ModulePreferences.MIN_CORNER_ARC_WIDTH_DP, module.cornerArcWidthDp)
        assertEquals(OutsideTapCloseMode.Disabled, module.outsideTapCloseMode)
        assertEquals(io.github.mangi.flyna.config.RadialMenuSettings(), module.radialMenu)
        assertEquals(550, module.shortcutHoverDelayMs)
        assertEquals(false, module.hideSystemSidebarUi)
        assertEquals(false, module.preventMistouchInLandscape)
        assertEquals(false, module.preventMistouchInGameMode)
    }

    @Test
    fun preventionSwitchesRoundTripIndependently() {
        for (landscape in listOf(false, true)) {
            for (game in listOf(false, true)) {
                val settings = ModuleSettingsSnapshot(
                    preventMistouchInLandscape = landscape,
                    preventMistouchInGameMode = game,
                )
                val encoded = SettingsBackupCodec.encode(ThemeConfig(), settings)
                assertTrue(encoded.contains("\"preventMistouchInLandscape\": $landscape"))
                assertTrue(encoded.contains("\"preventMistouchInGameMode\": $game"))
                assertEquals(settings, requireNotNull(SettingsBackupCodec.decode(encoded)).moduleSettings)
            }
        }
    }

    @Test
    fun radialSettingsSanitizeOnBackupDecodeAndEncode() {
        val invalid = io.github.mangi.flyna.config.RadialMenuSettings(100, -1, 100, 0, 100)
        val settings = ModuleSettingsSnapshot(radialMenu = invalid)
        val encoded = SettingsBackupCodec.encode(ThemeConfig(), settings)
        assertEquals(invalid.sanitized(), requireNotNull(SettingsBackupCodec.decode(encoded)).moduleSettings?.radialMenu)
        val raw = """{"module":{"radialMenu":{"iconSizeDp":100,"radiusDp":-1,"ringGapDp":100,"ringCount":0,"itemGapDp":100}}}"""
        assertEquals(invalid.sanitized(), requireNotNull(SettingsBackupCodec.decode(raw)).moduleSettings?.radialMenu)
    }

    @Test
    fun radialBackupWithoutItemGapUsesZero() {
        val raw = """{"module":{"radialMenu":{"iconSizeDp":48,"radiusDp":300,"ringGapDp":16,"ringCount":2}}}"""
        val radial = requireNotNull(SettingsBackupCodec.decode(raw)).moduleSettings?.radialMenu
        assertEquals(io.github.mangi.flyna.config.RadialMenuSettings(48, 300, 16, 2, 0), radial)
    }

    @Test
    fun hoverDelayIsClampedWhenBackupIsReadOrWritten() {
        for ((value, expected) in listOf(-1 to 100, 777 to 777, Int.MAX_VALUE to 2000)) {
            val raw = """{"module":{"shortcutHoverDelayMs":$value}}"""
            assertEquals(expected, requireNotNull(SettingsBackupCodec.decode(raw)).moduleSettings?.shortcutHoverDelayMs)
            val encoded = SettingsBackupCodec.encode(ThemeConfig(), ModuleSettingsSnapshot(shortcutHoverDelayMs = value))
            assertEquals(expected, requireNotNull(SettingsBackupCodec.decode(encoded)).moduleSettings?.shortcutHoverDelayMs)
        }
    }

    @Test
    fun decodeRejectsMalformedOrFutureVersion() {
        assertNull(SettingsBackupCodec.decode(""))
        assertNull(SettingsBackupCodec.decode("{not-json"))
        assertNull(SettingsBackupCodec.decode("""{"version": 99}"""))
    }

    private fun <T> assertNotNullAndReturn(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}

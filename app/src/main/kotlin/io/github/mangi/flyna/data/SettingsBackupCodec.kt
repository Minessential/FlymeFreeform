package io.github.mangi.flyna.data

import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.config.ModuleSettingsSnapshot
import io.github.mangi.flyna.config.OutsideTapCloseMode
import io.github.mangi.flyna.config.PinnedTargetCodec
import io.github.mangi.flyna.config.RadialMenuSettings
import io.github.mangi.flyna.ui.theme.SupportedPaletteStyles
import io.github.mangi.flyna.ui.theme.ThemeAccentColor
import io.github.mangi.flyna.ui.theme.ThemeColorMode
import io.github.mangi.flyna.ui.theme.ThemeConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

@Serializable
internal data class FlynaBackupPayload(
    val version: Int = CURRENT_VERSION,
    val appearance: AppearanceBackup = AppearanceBackup(),
    val module: ModuleBackup? = null,
) {
    @Serializable
    data class AppearanceBackup(
        val colorMode: String = ThemeColorMode.System.storageValue,
        val useMonet: Boolean = false,
        val paletteStyle: String = ThemePaletteStyle.TonalSpot.name,
        val accentColor: String = ThemeAccentColor.Default.storageValue,
        val pureBlack: Boolean = false,
        val blurEnabled: Boolean = true,
    )

    @Serializable
    data class RadialMenuBackup(
        val iconSizeDp: Int = RadialMenuSettings().iconSizeDp,
        val radiusDp: Int = RadialMenuSettings().radiusDp,
        val ringGapDp: Int = RadialMenuSettings().ringGapDp,
        val ringCount: Int = RadialMenuSettings().ringCount,
        val itemGapDp: Int = RadialMenuSettings().itemGapDp,
    )

    @Serializable
    data class ModuleBackup(
        val radialMenu: RadialMenuBackup = RadialMenuBackup(),
        val shortcutHoverDelayMs: Int = ModulePreferences.DEFAULT_SHORTCUT_HOVER_DELAY_MS,
        val enabled: Boolean = ModulePreferences.DEFAULT_ENABLED,
        val hideSystemSidebarUi: Boolean = ModulePreferences.DEFAULT_HIDE_SYSTEM_SIDEBAR_UI,
        val leftCornerEnabled: Boolean = ModulePreferences.DEFAULT_CORNER_ENABLED,
        val rightCornerEnabled: Boolean = ModulePreferences.DEFAULT_CORNER_ENABLED,
        val cornerArcLengthDp: Int = ModulePreferences.DEFAULT_CORNER_ARC_LENGTH_DP,
        val cornerArcWidthDp: Int = ModulePreferences.DEFAULT_CORNER_ARC_WIDTH_DP,
        val pinsSaved: Boolean = false,
        val pinnedTargets: String = "",
        val outsideTapCloseMode: Int = ModulePreferences.DEFAULT_OUTSIDE_TAP_CLOSE_MODE.storedValue,
        val handleSwipeUpToMiniEnabled: Boolean = ModulePreferences.DEFAULT_HANDLE_SWIPE_UP_TO_MINI_ENABLED,
        val pauseInLandscape: Boolean = ModulePreferences.DEFAULT_PAUSE_IN_LANDSCAPE,
        val pauseInGameMode: Boolean = ModulePreferences.DEFAULT_PAUSE_IN_GAME_MODE,
        val preventMistouchInLandscape: Boolean = ModulePreferences.DEFAULT_PREVENT_MISTOUCH,
        val preventMistouchInGameMode: Boolean = ModulePreferences.DEFAULT_PREVENT_MISTOUCH,
    )

    companion object {
        const val CURRENT_VERSION = 1
    }
}

internal data class DecodedBackup(
    val themeConfig: ThemeConfig,
    val moduleSettings: ModuleSettingsSnapshot?,
)

internal object SettingsBackupCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(
        themeConfig: ThemeConfig,
        moduleSettings: ModuleSettingsSnapshot?,
    ): String {
        val payload = FlynaBackupPayload(
            version = FlynaBackupPayload.CURRENT_VERSION,
            appearance = FlynaBackupPayload.AppearanceBackup(
                colorMode = themeConfig.colorMode.storageValue,
                useMonet = themeConfig.useMonet,
                paletteStyle = themeConfig.paletteStyle.name,
                accentColor = themeConfig.accentColor.storageValue,
                pureBlack = themeConfig.pureBlack,
                blurEnabled = themeConfig.blurEnabled,
            ),
            module = moduleSettings?.let { settings ->
                FlynaBackupPayload.ModuleBackup(
                    radialMenu = settings.radialMenu.sanitized().let { radial ->
                        FlynaBackupPayload.RadialMenuBackup(
                            iconSizeDp = radial.iconSizeDp,
                            radiusDp = radial.radiusDp,
                            ringGapDp = radial.ringGapDp,
                            ringCount = radial.ringCount,
                            itemGapDp = radial.itemGapDp,
                        )
                    },
                    shortcutHoverDelayMs = ModulePreferences.coerceShortcutHoverDelayMs(settings.shortcutHoverDelayMs),
                    enabled = settings.enabled,
                    hideSystemSidebarUi = settings.hideSystemSidebarUi,
                    leftCornerEnabled = settings.leftCornerEnabled,
                    rightCornerEnabled = settings.rightCornerEnabled,
                    cornerArcLengthDp = settings.cornerArcLengthDp,
                    cornerArcWidthDp = settings.cornerArcWidthDp,
                    pinsSaved = settings.pinsSaved,
                    pinnedTargets = if (settings.pinsSaved) {
                        PinnedTargetCodec.encodeList(settings.pinnedTargets)
                    } else {
                        ""
                    },
                    outsideTapCloseMode = settings.outsideTapCloseMode.storedValue,
                    handleSwipeUpToMiniEnabled = settings.handleSwipeUpToMiniEnabled,
                    pauseInLandscape = settings.pauseInLandscape,
                    pauseInGameMode = settings.pauseInGameMode,
                    preventMistouchInLandscape = settings.preventMistouchInLandscape,
                    preventMistouchInGameMode = settings.preventMistouchInGameMode,
                )
            },
        )
        return json.encodeToString(payload)
    }

    fun decode(raw: String): DecodedBackup? {
        if (raw.isBlank() || raw.length > MAX_BACKUP_CHARS) return null
        val payload = try {
            json.decodeFromString<FlynaBackupPayload>(raw)
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (payload.version !in 1..FlynaBackupPayload.CURRENT_VERSION) return null
        val appearance = payload.appearance
        val themeConfig = ThemeConfig(
            colorMode = ThemeColorMode.fromStorage(appearance.colorMode),
            useMonet = appearance.useMonet,
            paletteStyle = SupportedPaletteStyles.firstOrNull { it.name == appearance.paletteStyle }
                ?: ThemePaletteStyle.TonalSpot,
            accentColor = ThemeAccentColor.fromStorage(appearance.accentColor),
            pureBlack = appearance.pureBlack,
            blurEnabled = appearance.blurEnabled,
        )
        val moduleSettings = payload.module?.let { m ->
            val bothDisabled = !m.leftCornerEnabled && !m.rightCornerEnabled
            val targets = if (m.pinsSaved) PinnedTargetCodec.decodeList(m.pinnedTargets) else emptyList()
            ModuleSettingsSnapshot(
                radialMenu = RadialMenuSettings(
                    iconSizeDp = m.radialMenu.iconSizeDp,
                    radiusDp = m.radialMenu.radiusDp,
                    ringGapDp = m.radialMenu.ringGapDp,
                    ringCount = m.radialMenu.ringCount,
                    itemGapDp = m.radialMenu.itemGapDp,
                ).sanitized(),
                shortcutHoverDelayMs = ModulePreferences.coerceShortcutHoverDelayMs(m.shortcutHoverDelayMs),
                enabled = m.enabled,
                hideSystemSidebarUi = m.hideSystemSidebarUi,
                leftCornerEnabled = if (bothDisabled) true else m.leftCornerEnabled,
                rightCornerEnabled = if (bothDisabled) true else m.rightCornerEnabled,
                cornerArcLengthDp = ModulePreferences.coerceCornerArcLengthDp(m.cornerArcLengthDp),
                cornerArcWidthDp = ModulePreferences.coerceCornerArcWidthDp(m.cornerArcWidthDp),
                pinsSaved = m.pinsSaved,
                pinnedTargets = targets,
                outsideTapCloseMode = OutsideTapCloseMode.fromStoredValue(m.outsideTapCloseMode),
                handleSwipeUpToMiniEnabled = m.handleSwipeUpToMiniEnabled,
                pauseInLandscape = m.pauseInLandscape,
                pauseInGameMode = m.pauseInGameMode,
                preventMistouchInLandscape = m.preventMistouchInLandscape,
                preventMistouchInGameMode = m.preventMistouchInGameMode,
            )
        }
        return DecodedBackup(themeConfig = themeConfig, moduleSettings = moduleSettings)
    }

    private const val MAX_BACKUP_CHARS = 512 * 1024
}

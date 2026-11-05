package io.github.mangi.flyna.ui.screen.settings

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.flyna.BuildConfig
import io.github.mangi.flyna.R
import io.github.mangi.flyna.ui.component.AdaptiveTopAppBar
import io.github.mangi.flyna.ui.component.BackNavigationIcon
import io.github.mangi.flyna.ui.component.LocalBlurEnabled
import io.github.mangi.flyna.ui.component.TopBarBackdropProvider
import io.github.mangi.flyna.ui.component.captureBackdrop
import io.github.mangi.flyna.ui.component.effect.BgEffectBackground
import io.github.mangi.flyna.ui.component.horizontalCutoutPadding
import io.github.mangi.flyna.ui.component.overScrollVertical
import io.github.mangi.flyna.ui.component.rememberBlurBackdrop
import io.github.mangi.flyna.ui.component.sidebarStartInset
import io.github.mangi.flyna.ui.theme.LocalAppDarkMode
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val scrollBehavior = MiuixScrollBehavior()
    val lazyListState = rememberLazyListState()

    val scrollProgress by remember {
        computedStateOf {
            when {
                lazyListState.firstVisibleItemIndex > 0 -> 1f
                else -> {
                    val spacer = lazyListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "logoSpacer" }
                    if (spacer != null && spacer.size > 0) {
                        (lazyListState.firstVisibleItemScrollOffset.toFloat() / spacer.size).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                }
            }
        }
    }
    val heroCollapsed by remember { computedStateOf { scrollProgress == 1f } }
    val showTitle by remember { computedStateOf { scrollProgress >= 0.45f } }
    val titleAlpha by animateFloatAsState(
        targetValue = if (showTitle) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "aboutTitleAlpha",
    )

    val backdrop = rememberBlurBackdrop()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        popupHost = {},
        topBar = {
            TopBarBackdropProvider(if (heroCollapsed) backdrop else null) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.about_title),
                    contentModifier = Modifier.horizontalCutoutPadding(applySidebarInset = false),
                    expandable = false,
                    scrollBehavior = scrollBehavior,
                    isContentScrolled = lazyListState.canScrollBackward,
                    titleAlpha = { titleAlpha },
                    backgroundAlpha = { if (heroCollapsed) 1f else 0f },
                    navigationIcon = { BackNavigationIcon(onBack) },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .captureBackdrop(backdrop),
        ) {
            AboutContent(
                topPadding = innerPadding.calculateTopPadding(),
                scrollBehavior = scrollBehavior,
                lazyListState = lazyListState,
                scrollProgress = { scrollProgress },
            )
        }
    }
}

@Composable
private fun AboutContent(
    topPadding: androidx.compose.ui.unit.Dp,
    scrollBehavior: ScrollBehavior,
    lazyListState: LazyListState,
    scrollProgress: () -> Float,
) {
    val uriHandler = LocalUriHandler.current
    val logoHeightPx = remember { mutableIntStateOf(0) }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val effectBackdrop = rememberLayerBackdrop()
    val isDark = LocalAppDarkMode.current
    val effectBackground = LocalBlurEnabled.current && isRuntimeShaderSupported()
    val dynamicBackground = effectBackground && ValueAnimator.areAnimatorsEnabled()

    val logoBlend = remember(isDark) {
        if (isDark) {
            listOf(
                BlendColorEntry(Color(0xe6a1a1a1.toInt()), BlurBlendMode.ColorDodge),
                BlendColorEntry(Color(0x4de6e6e6), BlurBlendMode.LinearLight),
                BlendColorEntry(Color(0xff1af500.toInt()), BlurBlendMode.Lab),
            )
        } else {
            listOf(
                BlendColorEntry(Color(0xcc4a4a4a.toInt()), BlurBlendMode.ColorBurn),
                BlendColorEntry(Color(0xff4f4f4f.toInt()), BlurBlendMode.LinearLight),
                BlendColorEntry(Color(0xff1af200.toInt()), BlurBlendMode.Lab),
            )
        }
    }

    BgEffectBackground(
        dynamicBackground = dynamicBackground,
        modifier = Modifier.fillMaxSize(),
        bgModifier = Modifier.layerBackdrop(effectBackdrop),
        isFullSize = true,
        effectBackground = effectBackground,
        alpha = { 1f - scrollProgress() },
    ) {
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .sidebarStartInset()
                        .padding(top = topPadding + 76.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(100.dp)
                            .graphicsLayer {
                                val p = ((scrollProgress() - 0.35f) / 0.15f).coerceIn(0f, 1f)
                                alpha = 1f - p
                                scaleX = 1f - (p * 0.05f)
                                scaleY = 1f - (p * 0.05f)
                            },
                    ) {
                        Image(
                            modifier = Modifier
                                .size(92.dp)
                                .then(
                                    if (effectBackground) {
                                        Modifier.textureBlur(
                                            backdrop = effectBackdrop,
                                            shape = RoundedCornerShape(0.dp),
                                            blurRadius = 150f,
                                            colors = BlurColors(blendColors = logoBlend),
                                            contentBlendMode = BlendMode.DstIn,
                                            enabled = true,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            painter = painterResource(R.drawable.ic_launcher_mark),
                            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onBackground),
                            contentDescription = null,
                        )
                    }
                    Text(
                        text = stringResource(R.string.app_name),
                        modifier = Modifier
                            .padding(top = 12.dp, bottom = 5.dp)
                            .graphicsLayer {
                                val p = ((scrollProgress() - 0.20f) / 0.15f).coerceIn(0f, 1f)
                                alpha = 1f - p
                                scaleX = 1f - (p * 0.05f)
                                scaleY = 1f - (p * 0.05f)
                            }
                            .then(
                                if (effectBackground) {
                                    Modifier.textureBlur(
                                        backdrop = effectBackdrop,
                                        shape = RoundedCornerShape(16.dp),
                                        blurRadius = 150f,
                                        colors = BlurColors(blendColors = logoBlend),
                                        contentBlendMode = BlendMode.DstIn,
                                        enabled = true,
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                        color = MiuixTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold,
                        fontSize = 35.sp,
                    )
                    Text(
                        text = stringResource(
                            R.string.about_version_format,
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE.toString(),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val p = ((scrollProgress() - 0.05f) / 0.15f).coerceIn(0f, 1f)
                                alpha = 1f - p
                                scaleX = 1f - (p * 0.05f)
                                scaleY = 1f - (p * 0.05f)
                            },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                }

                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalCutoutPadding()
                        .scrollEndHaptic()
                        .overScrollVertical(scrollBehavior)
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(top = topPadding),
                    overscrollEffect = null,
                ) {
                    item(key = "logoSpacer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .layout { measurable, constraints ->
                                    val heightPx = (logoHeightPx.intValue - topPadding.roundToPx() + 144.dp.roundToPx())
                                        .coerceAtLeast(0)
                                    val placeable = measurable.measure(
                                        constraints.copy(minHeight = heightPx, maxHeight = heightPx),
                                    )
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                },
                        )
                    }

                    item(key = "about_body") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 420.dp)
                                .padding(bottom = navBarBottom + 24.dp),
                        ) {
                            SmallTitle(
                                text = stringResource(R.string.about_open_source_title),
                                modifier = Modifier.semantics { heading() },
                            )
                            GlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 12.dp),
                            ) {
                                listOf(
                                    Triple(R.string.about_github_current_title, R.string.about_github_current_summary, CURRENT_REPO_URL),
                                    Triple(R.string.about_github_upstream_title, R.string.about_github_upstream_summary, UPSTREAM_REPO_URL),
                                ).forEach { (title, summary, url) ->
                                    ArrowPreference(
                                        title = stringResource(title),
                                        summary = stringResource(summary),
                                        onClick = {
                                            try {
                                                uriHandler.openUri(url)
                                            } catch (_: IllegalArgumentException) {
                                            } catch (_: ActivityNotFoundException) {
                                            }
                                        },
                                    )
                                }
                                OPEN_SOURCE_ITEMS.forEach { (name, url) ->
                                    ArrowPreference(
                                        title = name,
                                        summary = url.removePrefix("https://"),
                                        onClick = {
                                            try {
                                                uriHandler.openUri(url)
                                            } catch (_: IllegalArgumentException) {
                                            } catch (_: ActivityNotFoundException) {
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val relaxed = constraints.copy(minWidth = 0, minHeight = 0)
            val logoPlaceable = measurables[0].measure(relaxed)
            if (logoHeightPx.intValue != logoPlaceable.height) {
                logoHeightPx.intValue = logoPlaceable.height
            }
            val listPlaceable = measurables[1].measure(relaxed)
            val width = constraints.constrainWidth(maxOf(logoPlaceable.width, listPlaceable.width))
            val height = constraints.constrainHeight(maxOf(logoPlaceable.height, listPlaceable.height))
            layout(width, height) {
                logoPlaceable.placeRelative(0, 0)
                listPlaceable.placeRelative(0, 0)
            }
        }
    }
}

private const val CURRENT_REPO_URL = "https://github.com/Minessential/FlymeFreeform"
private const val UPSTREAM_REPO_URL = "https://github.com/Mangi-11/FlymeFreeform"

private val OPEN_SOURCE_ITEMS = listOf(
    "Flyna" to "https://github.com/Mangi-11/Flyna",
    "libxposed API" to "https://github.com/libxposed/api",
    "libxposed Service" to "https://github.com/libxposed/service",
    "Miuix" to "https://github.com/compose-miuix-ui/miuix",
    "DexKit" to "https://github.com/LuckyPray/DexKit",
    "AndroidX" to "https://github.com/androidx/androidx",
    "Kotlin" to "https://github.com/JetBrains/kotlin",
    "kotlinx.serialization" to "https://github.com/Kotlin/kotlinx.serialization",
)

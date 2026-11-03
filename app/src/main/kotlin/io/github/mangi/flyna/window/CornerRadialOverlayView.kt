package io.github.mangi.flyna.window

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.RoundedCorner
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.platform.coloros.AppShortcut
import io.github.mangi.flyna.gesture.CornerSide
import io.github.mangi.flyna.gesture.RadialGeometry
import io.github.mangi.flyna.gesture.RadialLayout
import io.github.mangi.flyna.platform.coloros.AppCatalogSnapshot
import io.github.mangi.flyna.platform.coloros.RadialEntry
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** 纯原生角落扇形浮窗；常规手势与扇形动画不加载 Compose/Miuix，回退面板仅在降级时懒创建。 */
@SuppressLint("ViewConstructor")
internal class CornerRadialOverlayView(
    context: Context,
    private val listener: Listener,
) : FrameLayout(context) {
    interface Listener {
        fun onEntryCommitted(entry: RadialEntry, side: CornerSide)

        fun onShortcutsRequested(entry: RadialEntry, onResult: (List<AppShortcut>) -> Unit)

        fun onShortcutCommitted(shortcut: AppShortcut)

        fun onMorePanelRequested()

        fun onDismissRequested()

        fun onCleanupFailed(throwable: Throwable)
    }

    private enum class ExitMode { None, CancelDismiss, CommitFade }

    private val radialCanvas = RadialCanvasView(context)
    private var morePanelView: MoreAppsPanelView? = null
    private var colors = RadialOverlayColors.resolve(resources.configuration)
    private var metrics: AdaptiveOverlayMetrics? = null
    private var layout = EMPTY_LAYOUT
    private var handoffLayout = EMPTY_LAYOUT
    private var handoffMetrics: RadialVisualMetrics? = null
    private var appliedWindowInsets: WindowInsets? = null
    private var catalog = AppCatalogSnapshot()
    private var side = CornerSide.Right
    private var latestX = 0f
    private var latestY = 0f
    private var selectedIndex: Int? = null
    private data class ShortcutMenu(val index: Int, val bounds: ShortcutMenuBounds, val shortcuts: List<AppShortcut>)
    private var shortcutMenuState: ShortcutMenu? = null
    private var shortcutRow: Int? = null
    private var shortcutHoverDelayMs = ModulePreferences.DEFAULT_SHORTCUT_HOVER_DELAY_MS
    private var selectionRevision = 0L
    private val hoverTimeout = Runnable(::showShortcutsForSelection)
    private var pendingShortcut: AppShortcut? = null

    private var animationsEnabled = ValueAnimator.areAnimatorsEnabled()
    private var panelMode = false
    private var backdropOnly = false
    private var backdropAlpha = 1f
    private var backdropAnimator: ValueAnimator? = null
    private var exitMode = ExitMode.None
    private var pendingCommitEntry: RadialEntry? = null
    private var dismissing = false
    private var dismissNotified = false
    private var disposed = false
    private var lastTickUptime = 0L

    private var entryProgress = 0f
    private var entryStartUptime = 0L
    private var handoffEntryProgress = 0f
    private var handoffProgress = 0f
    private var handoffStartUptime = 0L
    private var panelProgress = 0f
    private var panelStartUptime = 0L
    private var exitProgress = 0f
    private var exitStartUptime = 0L
    private var itemRingValues = FloatArray(0)
    private var itemRingStarts = FloatArray(0)
    private var itemRingTargetStates = BooleanArray(0)
    private var itemRingChangeUptimes = LongArray(0)

    private var frameLoopScheduled = false
    private val frameCallback = Choreographer.FrameCallback(::onAnimationFrame)
    private val timeout = Runnable(::requestDismiss)
    private val dismissFallback = Runnable(::completePendingExit)

    init {
        isFocusableInTouchMode = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(radialCanvas, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun begin(
        side: CornerSide,
        catalog: AppCatalogSnapshot,
        shortcutHoverDelayMs: Int,
        x: Float,
        y: Float,
    ) {
        check(!isAttachedToWindow) { "Overlay must be initialized before it is attached" }
        this.side = side
        this.catalog = catalog
        clearShortcutMenu()
        pendingShortcut = null
        this.shortcutHoverDelayMs = ModulePreferences.coerceShortcutHoverDelayMs(shortcutHoverDelayMs)
        colors = RadialOverlayColors.resolve(resources.configuration)
        animationsEnabled = ValueAnimator.areAnimatorsEnabled()
        latestX = x
        latestY = y
        selectedIndex = null
        panelMode = false
        backdropOnly = false
        backdropAlpha = 1f
        exitMode = ExitMode.None
        pendingCommitEntry = null
        dismissing = false
        dismissNotified = false
        entryProgress = if (animationsEnabled) 0f else 1f
        entryStartUptime = 0L
        handoffEntryProgress = 0f
        handoffProgress = 0f
        handoffLayout = EMPTY_LAYOUT
        handoffMetrics = null
        panelProgress = 0f
        exitProgress = 0f
        resetSelectionRings(catalog.radialApps.size + 1)

        // 挂载前先同步当前窗口尺寸与 Insets，避免首帧与 Insets 到达后圆心位置跳变。
        val windowMetrics = context.getSystemService(WindowManager::class.java)?.currentWindowMetrics
        if (windowMetrics != null) {
            appliedWindowInsets = windowMetrics.windowInsets
            val bounds = windowMetrics.bounds
            updateLayout(
                requestedWidth = bounds.width(),
                requestedHeight = bounds.height(),
                safeInsets = currentSafeInsets(),
            )
        } else {
            val displayMetrics = resources.displayMetrics
            updateLayout(
                requestedWidth = displayMetrics.widthPixels,
                requestedHeight = displayMetrics.heightPixels,
                safeInsets = OverlaySafeInsets(),
            )
        }
        removeCallbacks(timeout)
        postDelayed(timeout, GESTURE_TIMEOUT_MS)
    }

    fun updateRadialAppearance(next: AppCatalogSnapshot) {
        if (disposed || dismissing || panelMode) return
        // 只替换同一批应用的图像，不在滑选途中交换目标或重置入场动画。
        if (catalog.radialApps.map { it.target } != next.radialApps.map { it.target }) return
        catalog = next
        radialCanvas.invalidate()
    }

    fun updatePanelApps(next: AppCatalogSnapshot) {
        if (disposed) return
        catalog = next
        morePanelView?.setItems(next.panelApps)
    }

    fun updateGesture(x: Float, y: Float): Int? {
        latestX = x
        latestY = y
        if (panelMode || dismissing) return selectedIndex
        removeCallbacks(timeout)
        postDelayed(timeout, GESTURE_TIMEOUT_MS)
        val menu = shortcutMenuState
        if (menu != null) {
            shortcutRow = menu.bounds.rowAt(x, y)
            radialCanvas.invalidate()
            if (shortcutRow != null) return selectedIndex
            val icon = layout.itemCenters.getOrNull(menu.index)
            if (icon != null && x >= minOf(icon.x, menu.bounds.left) && x <= maxOf(icon.x, menu.bounds.right) &&
                y >= minOf(icon.y, menu.bounds.top) && y <= maxOf(icon.y, menu.bounds.bottom)) return selectedIndex
            val next = radialSelection(x, y)
            if (next == null || next == menu.index) return selectedIndex
            clearShortcutMenu()
        }
        updateGestureFromLatestPoint()
        return selectedIndex
    }

    fun finishGesture() {
        val menu = shortcutMenuState
        if (menu != null) {
            val shortcut = menu.bounds.rowAt(latestX, latestY)?.let(menu.shortcuts::getOrNull)
            if (shortcut != null) {
                pendingShortcut = shortcut
                dismissAnimated()
            } else {
                val icon = layout.itemCenters.getOrNull(menu.index)
                if (icon != null && hypot(latestX - icon.x, latestY - icon.y) <=
                    (metrics?.radial?.selectionKeepRadius ?: 0f)) {
                    val entry = catalog.radialApps.getOrNull(menu.index)
                    if (entry != null) {
                        if (entry.target is PinnedTarget.App) commitImmediateAndFade(entry) else dismissAnimated(entry)
                    } else dismissAnimated()
                } else dismissAnimated()
            }
            return
        }
        val selection = selectedIndex
        when {
            selection == null -> dismissAnimated()
            selection < catalog.radialApps.size -> {
                val entry = catalog.radialApps[selection]
                if (entry.target is PinnedTarget.App) {
                    commitImmediateAndFade(entry)
                } else {
                    dismissAnimated(entry)
                }
            }
            else -> showMorePanel()
        }
    }

    fun cancelGesture() {
        pendingShortcut = null
        clearShortcutMenu()
        dismissAnimated()
    }

    fun dismissAnimated() = dismissAnimated(pendingCommit = null)

    fun showBuiltInMorePanel() {
        clearShortcutMenu()
        if (disposed || !isAttachedToWindow) return
        backdropOnly = false
        panelMode = true
        val panelMetrics = metrics?.panel
        if (panelMetrics != null && morePanelView == null) {
            val panel = MoreAppsPanelView(
                context = context,
                metrics = panelMetrics,
                colors = colors,
                anchorOnLeft = side == CornerSide.Left,
                onEntryClick = { entry ->
                    if (!disposed && !dismissNotified) {
                        dismissNotified = true
                        removeCallbacks(timeout)
                        listener.onEntryCommitted(entry, side)
                        if (entry.target is PinnedTarget.App) {
                            listener.onDismissRequested()
                        }
                    }
                },
                onTouchActivity = ::resetPanelTimeout,
            )
            panel.setItems(catalog.panelApps)
            morePanelView = panel
            addView(panel)
        } else {
            morePanelView?.setItems(catalog.panelApps)
        }
        handoffProgress = if (animationsEnabled) 0f else 1f
        panelProgress = if (animationsEnabled) 0f else 1f
        val now = SystemClock.uptimeMillis()
        handoffStartUptime = now
        panelStartUptime = now
        morePanelView?.updateAnimation(panelProgress, if (animationsEnabled) 0f else 1f)
        if (animationsEnabled) scheduleFrameLoop() else radialCanvas.invalidate()
        removeCallbacks(timeout)
        postDelayed(timeout, PANEL_TIMEOUT_MS)
        requestFocus()
    }

    fun retainBackdropForPanel() {
        backdropAlpha = 1f
        backdropOnly = true
        stopFrameLoop()
        radialCanvas.invalidate()
    }

    fun beginBackdropExit() {
        if (disposed || !backdropOnly) return
        backdropAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            backdropAlpha = 0f
            radialCanvas.invalidate()
            return
        }
        backdropAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 500L
            addUpdateListener {
                val alpha = AllAppsPanelMotion.exit(it.currentPlayTime / 1000f).alpha
                backdropAlpha = alpha
                radialCanvas.invalidate()
                if (alpha <= AllAppsPanelMotion.EXIT_ALPHA_THRESHOLD) {
                    backdropAlpha = 0f
                    radialCanvas.invalidate()
                    cancel()
                }
            }
            start()
        }
    }

    fun hideBackdropAfterFrame(onHidden: () -> Unit) {
        backdropAnimator?.cancel()
        backdropAnimator = null
        if (disposed || !isAttachedToWindow) {
            onHidden()
            return
        }
        // 必须等透明帧提交后才让截图等工具执行，不能只确认状态变量已经更新。
        if (isHardwareAccelerated) {
            viewTreeObserver.registerFrameCommitCallback { post { onHidden() } }
        } else {
            postOnAnimation { postOnAnimation { onHidden() } }
        }
        backdropAlpha = 0f
        radialCanvas.invalidate()
    }

    fun disposeOverlay(): Throwable? {
        clearShortcutMenu()
        pendingShortcut = null
        if (disposed) return null
        disposed = true
        stopFrameLoop()
        backdropAnimator?.cancel()
        backdropAnimator = null
        removeCallbacks(timeout)
        removeCallbacks(dismissFallback)
        morePanelView = null
        return null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!disposed && !panelMode && exitMode == ExitMode.None && !backdropOnly) {
            if (animationsEnabled) {
                entryProgress = 0f
                entryStartUptime = 0L
                scheduleFrameLoop()
            } else {
                entryProgress = 1f
                radialCanvas.invalidate()
            }
        }
        post {
            if (!disposed && isAttachedToWindow) {
                performHapticFeedback(HapticFeedbackConstants.GESTURE_START)
            }
        }
    }

    override fun onDetachedFromWindow() {
        clearShortcutMenu()
        pendingShortcut = null
        disposeOverlay()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (oldw != 0 && (oldw != w || oldh != h)) {
            requestDismiss()
            return
        }
        updateLayout()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        colors = RadialOverlayColors.resolve(newConfig)
        morePanelView?.updateColors(colors)
        updateLayout()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        appliedWindowInsets = insets
        val result = super.onApplyWindowInsets(insets)
        updateLayout()
        return result
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (panelMode && event.actionMasked == MotionEvent.ACTION_DOWN) {
            val panel = morePanelView
            if (panel == null ||
                event.x < panel.left || event.x > panel.right ||
                event.y < panel.top || event.y > panel.bottom
            ) {
                requestDismiss()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        if (handleBack(event)) return true
        return super.dispatchKeyEventPreIme(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (handleBack(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun handleBack(event: KeyEvent): Boolean {
        if (!panelMode || event.keyCode != KeyEvent.KEYCODE_BACK) return false
        if (event.action == KeyEvent.ACTION_UP) requestDismiss()
        return true
    }

    private fun resetSelectionRings(count: Int) {
        itemRingValues = FloatArray(count)
        itemRingStarts = FloatArray(count)
        itemRingTargetStates = BooleanArray(count)
        itemRingChangeUptimes = LongArray(count)
    }

    private fun updateLayout() {
        if (width <= 0 || height <= 0 || disposed) return
        updateLayout(
            requestedWidth = width,
            requestedHeight = height,
            safeInsets = currentSafeInsets(),
        )
    }

    private fun updateLayout(
        requestedWidth: Int,
        requestedHeight: Int,
        safeInsets: OverlaySafeInsets,
    ) {
        if (requestedWidth <= 0 || requestedHeight <= 0 || disposed) return
        clearShortcutMenu()
        if (!dismissing && catalog.radialApps.getOrNull(selectedIndex ?: -1)?.shortcutSource != null) {
            postDelayed(hoverTimeout, shortcutHoverDelayMs.toLong())
        }
        val radialInsets = currentRadialInsets()
        val safeWidth = (requestedWidth - radialInsets.left - radialInsets.right).coerceAtLeast(1f)
        val safeHeight = (requestedHeight - radialInsets.top - radialInsets.bottom).coerceAtLeast(1f)
        val nextMetrics =
            AdaptiveOverlayGeometry.calculate(
                width = requestedWidth.toFloat(),
                height = requestedHeight.toFloat(),
                safeInsets = safeInsets,
                systemIconSize = systemIconSize(),
                density = resources.displayMetrics.density,
                radialItemCount = catalog.radialApps.size + 1,
                radialInsets = radialInsets,
                radialSettings = catalog.settings.radialMenu,
                shortEdgeDp = catalog.shortEdgeDp,
                fontScale = resources.configuration.fontScale,
                panelItemCount = catalog.panelAppCount,
                anchorOnLeft = side == CornerSide.Left,
            )
        metrics = nextMetrics
        layout =
            RadialGeometry.layout(
                side = side,
                width = safeWidth,
                height = safeHeight,
                offsetX = radialInsets.left,
                offsetY = radialInsets.top,
                radius = nextMetrics.radial.radius,
                rings = nextMetrics.radial.rings,
                itemCount = catalog.radialApps.size + 1,
            )
        if (!panelMode && !dismissing) updateGestureFromLatestPoint()
        radialCanvas.invalidate()
    }

    private fun updateGestureFromLatestPoint() {
        val currentMetrics = metrics ?: return
        if (layout.itemCenters.isEmpty()) return
        val next = radialSelection(latestX, latestY)
        if (next == selectedIndex) return
        clearShortcutMenu()
        selectedIndex = next
        if (!dismissing && next != null && catalog.radialApps.getOrNull(next)?.shortcutSource != null) {
            postDelayed(hoverTimeout, shortcutHoverDelayMs.toLong())
        }
        val now = SystemClock.uptimeMillis()
        for (i in itemRingTargetStates.indices) {
            val shouldSelect = i == next
            if (itemRingTargetStates[i] != shouldSelect) {
                itemRingTargetStates[i] = shouldSelect
                if (!animationsEnabled) {
                    itemRingValues[i] = if (shouldSelect) 1f else 0f
                } else {
                    itemRingStarts[i] = itemRingValues[i]
                    itemRingChangeUptimes[i] = now
                }
            }
        }
        if (animationsEnabled) scheduleFrameLoop() else radialCanvas.invalidate()
        if (next != null && now - lastTickUptime >= TICK_INTERVAL_MS) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            lastTickUptime = now
        }
    }

    private fun clearShortcutMenu() {
        removeCallbacks(hoverTimeout)
        shortcutMenuState = null
        shortcutRow = null
        selectionRevision++
        radialCanvas.invalidate()
    }

    private fun radialSelection(x: Float, y: Float): Int? {
        val radial = metrics?.radial ?: return null
        return RadialGeometry.selection(layout, x, y, selectedIndex, radial.selectionEnterRadius, radial.selectionKeepRadius)
    }

    private fun showShortcutsForSelection() {
        val index = selectedIndex ?: return
        val entry = catalog.radialApps.getOrNull(index) ?: return
        val revision = selectionRevision
        if (disposed || dismissing || panelMode) return
        listener.onShortcutsRequested(entry) { shortcuts ->
            if (shortcuts.isEmpty() || disposed || dismissing || panelMode || selectedIndex != index || selectionRevision != revision ||
                catalog.radialApps.getOrNull(index)?.target != entry.target) return@onShortcutsRequested
            val radial = metrics?.radial ?: return@onShortcutsRequested
            val icon = layout.itemCenters.getOrNull(index) ?: return@onShortcutsRequested
            if (hypot(latestX - icon.x, latestY - icon.y) > radial.selectionKeepRadius) return@onShortcutsRequested
            shortcutMenuState = ShortcutMenu(
                index,
                ShortcutMenuGeometry.place(icon, side, width.toFloat(), height.toFloat(),
                    resources.displayMetrics.density, shortcuts.size, radial.iconDiameter, currentRadialInsets()),
                shortcuts,
            )
            shortcutRow = null
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            radialCanvas.invalidate()
        }
    }

    private fun showMorePanel() {
        clearShortcutMenu()
        if (dismissing || panelMode) return
        selectedIndex = null
        handoffEntryProgress = entryProgress
        handoffLayout = layout
        handoffMetrics = metrics?.radial
        removeCallbacks(timeout)
        listener.onMorePanelRequested()
    }

    private fun commitImmediateAndFade(entry: RadialEntry) {
        clearShortcutMenu()
        if (dismissing || disposed) return
        dismissing = true
        dismissNotified = true
        removeCallbacks(timeout)
        // 先立即按侧边栏自由窗协议发起启动，同时快速淡出扇形与遮罩。
        listener.onEntryCommitted(entry, side)
        if (!animationsEnabled) {
            listener.onDismissRequested()
            return
        }
        pendingCommitEntry = null
        handoffEntryProgress = entryProgress
        exitMode = ExitMode.CommitFade
        exitProgress = 0f
        exitStartUptime = 0L
        removeCallbacks(dismissFallback)
        val durationScale = ValueAnimator.getDurationScale().coerceAtLeast(1f)
        val fallbackDelay = (COMMIT_FADE_MILLIS * durationScale + DISMISS_FALLBACK_GRACE_MS).roundToInt().toLong()
        postDelayed(dismissFallback, fallbackDelay)
        scheduleFrameLoop()
    }

    private fun dismissAnimated(pendingCommit: RadialEntry?) {
        clearShortcutMenu()
        if (dismissing || disposed) return
        dismissing = true
        removeCallbacks(timeout)
        pendingCommitEntry = pendingCommit
        handoffEntryProgress = entryProgress
        if (!animationsEnabled) {
            completePendingExit()
            return
        }
        exitMode = ExitMode.CancelDismiss
        exitProgress = 0f
        exitStartUptime = 0L
        removeCallbacks(dismissFallback)
        val durationScale = ValueAnimator.getDurationScale().coerceAtLeast(1f)
        val fallbackDelay =
            (RadialDismissMotion.DURATION_MILLIS * durationScale + DISMISS_FALLBACK_GRACE_MS)
                .roundToInt()
                .toLong()
        postDelayed(dismissFallback, fallbackDelay)
        scheduleFrameLoop()
    }

    private fun completePendingExit() {
        removeCallbacks(dismissFallback)
        if (disposed) return
        val commit = pendingCommitEntry
        val shortcut = pendingShortcut
        pendingShortcut = null
        pendingCommitEntry = null
        exitMode = ExitMode.None
        if (shortcut != null && !dismissNotified) {
            dismissNotified = true
            listener.onShortcutCommitted(shortcut)
        } else if (commit == null) {
            requestDismiss()
        } else if (!dismissNotified) {
            dismissNotified = true
            removeCallbacks(timeout)
            listener.onEntryCommitted(commit, side)
        }
    }

    private fun resetPanelTimeout() {
        if (!panelMode || disposed) return
        removeCallbacks(timeout)
        postDelayed(timeout, PANEL_TIMEOUT_MS)
    }

    private fun requestDismiss() {
        clearShortcutMenu()
        if (dismissNotified || disposed) {
            if (!disposed && exitMode == ExitMode.CommitFade) {
                removeCallbacks(dismissFallback)
                listener.onDismissRequested()
            }
            return
        }
        dismissNotified = true
        removeCallbacks(timeout)
        removeCallbacks(dismissFallback)
        listener.onDismissRequested()
    }

    private fun scheduleFrameLoop() {
        if (frameLoopScheduled || disposed) return
        frameLoopScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopFrameLoop() {
        if (!frameLoopScheduled) return
        frameLoopScheduled = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    private fun onAnimationFrame(frameTimeNanos: Long) {
        frameLoopScheduled = false
        if (disposed || backdropOnly) return
        val now = frameTimeNanos / 1_000_000L
        val scale = ValueAnimator.getDurationScale().coerceAtLeast(0.01f)
        var keepRunning = false

        if (!panelMode && exitMode == ExitMode.None && entryProgress < 1f) {
            if (entryStartUptime == 0L) entryStartUptime = now
            val duration = RadialEntryMotion.DURATION_MILLIS * scale
            entryProgress = ((now - entryStartUptime) / duration).coerceIn(0f, 1f)
            if (entryProgress < 1f) keepRunning = true
        }

        val ringDuration = RadialEntryMotion.SELECTION_DURATION_MILLIS * scale
        for (i in itemRingValues.indices) {
            val target = if (itemRingTargetStates[i]) 1f else 0f
            val current = itemRingValues[i]
            if (current != target) {
                val startTime = itemRingChangeUptimes[i]
                val elapsed = (now - startTime).coerceAtLeast(0L)
                val fraction = (elapsed / ringDuration).coerceIn(0f, 1f)
                val eased = RadialEntryMotion.selectionProgress(fraction)
                itemRingValues[i] = itemRingStarts[i] + (target - itemRingStarts[i]) * eased
                if (fraction < 1f) keepRunning = true else itemRingValues[i] = target
            }
        }

        if (panelMode) {
            val handoffDuration = RadialHandoffMotion.DURATION_MILLIS * scale
            if (handoffProgress < 1f) {
                handoffProgress = ((now - handoffStartUptime) / handoffDuration).coerceIn(0f, 1f)
                if (handoffProgress < 1f) keepRunning = true
            }
            val panelDuration = PANEL_REVEAL_MILLIS * scale
            if (panelProgress < 1f) {
                val raw = ((now - panelStartUptime) / panelDuration).coerceIn(0f, 1f)
                panelProgress = PANEL_DECELERATE.getInterpolation(raw)
                val contentRaw = ((now - panelStartUptime - PANEL_CONTENT_DELAY_MILLIS * scale) /
                    (PANEL_CONTENT_FADE_MILLIS * scale)).coerceIn(0f, 1f)
                morePanelView?.updateAnimation(panelProgress, contentRaw)
                if (raw < 1f || contentRaw < 1f) keepRunning = true
            }
        }

        if (exitMode != ExitMode.None) {
            if (exitStartUptime == 0L) exitStartUptime = now
            val totalMillis =
                if (exitMode == ExitMode.CommitFade) COMMIT_FADE_MILLIS else RadialDismissMotion.DURATION_MILLIS
            val duration = totalMillis * scale
            exitProgress = ((now - exitStartUptime) / duration).coerceIn(0f, 1f)
            if (exitProgress >= 1f) {
                radialCanvas.invalidate()
                if (exitMode == ExitMode.CommitFade) {
                    exitMode = ExitMode.None
                    removeCallbacks(dismissFallback)
                    listener.onDismissRequested()
                } else {
                    completePendingExit()
                }
                return
            }
            keepRunning = true
        }

        radialCanvas.invalidate()
        if (keepRunning) scheduleFrameLoop()
    }

    private fun currentRadialInsets(): OverlaySafeInsets {
        val windowInsets = appliedWindowInsets ?: rootWindowInsets ?: return OverlaySafeInsets()
        val insets = windowInsets.getInsets(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
        )
        return OverlaySafeInsets(insets.left.toFloat(), insets.top.toFloat(), insets.right.toFloat(), insets.bottom.toFloat())
    }

    private fun currentSafeInsets(): OverlaySafeInsets {
        val windowInsets = appliedWindowInsets ?: rootWindowInsets ?: return OverlaySafeInsets()
        val drawingInsets =
            windowInsets.getInsets(
                WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or
                    WindowInsets.Type.ime(),
            )
        val gestureInsets =
            windowInsets.getInsets(
                WindowInsets.Type.systemGestures() or
                    WindowInsets.Type.mandatorySystemGestures(),
            )
        val topLeft = windowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
        val topRight = windowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)
        val bottomLeft = windowInsets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)
        val bottomRight = windowInsets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)
        return OverlaySafeInsets(
            left = maxOf(drawingInsets.left, gestureInsets.left).toFloat(),
            top =
                maxOf(
                    drawingInsets.top,
                    gestureInsets.top,
                    topLeft?.radius ?: 0,
                    topRight?.radius ?: 0,
                ).toFloat(),
            right = maxOf(drawingInsets.right, gestureInsets.right).toFloat(),
            bottom =
                maxOf(
                    drawingInsets.bottom,
                    gestureInsets.bottom,
                    bottomLeft?.radius ?: 0,
                    bottomRight?.radius ?: 0,
                ).toFloat(),
        )
    }

    private fun systemIconSize(): Float =
        try {
            context
                .getSystemService(ActivityManager::class.java)
                ?.launcherLargeIconSize
                ?.toFloat()
                ?: 0f
        } catch (_: RuntimeException) {
            0f
        }

    private inner class RadialCanvasView(context: Context) : View(context) {
        private val scrimPaint = Paint().apply { color = Color.BLACK }
        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        private val edgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = ICON_EDGE_WIDTH_PX
        }
        private val ringStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
        }
        private val moreShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val morePlatePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val moreRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val moreDotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shortcutPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        private val circlePath = Path()
        private val dstRect = RectF()
        private var cachedMoreDiameter = -1f
        private var cachedMoreDark = false

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            if (disposed) return
            if (backdropOnly) {
                scrimPaint.alpha = (OverlayBackdrop.MAX_ALPHA * backdropAlpha * 255f).roundToInt().coerceIn(0, 255)
                if (scrimPaint.alpha > 0) canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
                return
            }

            val currentMetrics =
                if (panelMode) handoffMetrics ?: metrics?.radial else metrics?.radial
            currentMetrics ?: return
            val currentLayout = if (panelMode) handoffLayout else layout

            val effectiveProgress =
                when {
                    !animationsEnabled -> 1f
                    exitMode != ExitMode.None -> handoffEntryProgress
                    panelMode -> handoffEntryProgress
                    else -> entryProgress
                }
            val entrySample = RadialEntryMotion.sample(effectiveProgress)
            val commitSample = if (exitMode == ExitMode.CommitFade) RadialExitMotion.sample(exitProgress) else null
            val cancelSample = if (exitMode == ExitMode.CancelDismiss) RadialDismissMotion.sample(exitProgress) else null
            val handoffVisuals =
                if (panelMode) {
                    RadialHandoffMotion.sample(
                        frozenRevealProgress = entrySample.contentAlpha,
                        handoffProgress = if (animationsEnabled) handoffProgress else 1f,
                        panelProgress = if (animationsEnabled) panelProgress else 1f,
                    )
                } else null

            val scrimFraction =
                when {
                    handoffVisuals != null -> handoffVisuals.scrimProgress
                    commitSample != null -> entrySample.contentAlpha * commitSample.scrimAlpha
                    cancelSample != null -> entrySample.contentAlpha * cancelSample.contentAlpha
                    else -> entrySample.contentAlpha
                }
            val scrimAlphaInt = (OverlayBackdrop.MAX_ALPHA * scrimFraction * 255f).roundToInt().coerceIn(0, 255)
            if (scrimAlphaInt > 0) {
                scrimPaint.alpha = scrimAlphaInt
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
            }

            val panelAlpha = handoffVisuals?.contentAlpha ?: (commitSample?.contentAlpha ?: 1f)
            val contentScale = handoffVisuals?.contentScale ?: (commitSample?.contentScale ?: 1f)
            if (panelAlpha <= 0f) return

            drawRadialItems(
                canvas = canvas,
                visualMetrics = currentMetrics,
                radialLayout = currentLayout,
                entryProgress = effectiveProgress,
                cancelSample = cancelSample,
                dismissalBlend = if (cancelSample != null) exitProgress.coerceIn(0f, 1f) else 0f,
                panelAlpha = panelAlpha,
                contentScale = contentScale,
            )
            if (!panelMode && !dismissing) shortcutMenuState?.let { drawShortcutMenu(canvas, it) }
        }

        private fun drawShortcutMenu(canvas: Canvas, menu: ShortcutMenu) {
            val bounds = menu.bounds
            val density = resources.displayMetrics.density
            val corner = 8f * density
            dstRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
            shortcutPaint.color = colors.panelSurface
            canvas.drawRoundRect(dstRect, corner, corner, shortcutPaint)
            val saved = canvas.save()
            canvas.clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom)
            menu.shortcuts.forEachIndexed { index, shortcut ->
                val top = bounds.top + bounds.rowHeight * index
                val centerY = top + bounds.rowHeight / 2f
                if (shortcutRow == index) {
                    dstRect.set(bounds.left, top, bounds.right, top + bounds.rowHeight)
                    shortcutPaint.color = if (colors.isDark) Color.argb(46, 255, 255, 255) else Color.argb(24, 0, 0, 0)
                    canvas.drawRoundRect(dstRect, corner, corner, shortcutPaint)
                }
                var textLeft = bounds.left + 14f * density
                val icon = shortcut.icon ?: catalog.radialApps.getOrNull(menu.index)?.icon
                if (icon != null && !icon.isRecycled) {
                    val iconSize = minOf(24f * density, bounds.rowHeight, (bounds.width - 28f * density).coerceAtLeast(0f))
                    dstRect.set(textLeft, centerY - iconSize / 2f, textLeft + iconSize, centerY + iconSize / 2f)
                    shortcutPaint.color = Color.WHITE
                    canvas.drawBitmap(icon, null, dstRect, shortcutPaint)
                    textLeft += iconSize + 10f * density
                }
                shortcutPaint.color = colors.panelLabel
                shortcutPaint.textSize = minOf(14f * resources.displayMetrics.scaledDensity, bounds.rowHeight * 0.7f)
                val available = (bounds.right - 14f * density - textLeft).coerceAtLeast(0f)
                val count = shortcutPaint.breakText(shortcut.label, true, available, null)
                val label = if (count < shortcut.label.length && count > 0) shortcut.label.take((count - 1).coerceAtLeast(0)) + "…"
                    else shortcut.label.take(count)
                val baseline = centerY - (shortcutPaint.ascent() + shortcutPaint.descent()) / 2f
                canvas.drawText(label, textLeft, baseline, shortcutPaint)
            }
            canvas.restoreToCount(saved)
        }

        private fun drawRadialItems(
            canvas: Canvas,
            visualMetrics: RadialVisualMetrics,
            radialLayout: RadialLayout,
            entryProgress: Float,
            cancelSample: RadialDismissVisuals?,
            dismissalBlend: Float,
            panelAlpha: Float,
            contentScale: Float,
        ) {
            val itemCount = radialLayout.itemCenters.size
            if (itemCount <= 0) return
            val direction = if (radialLayout.side == CornerSide.Left) 1f else -1f
            val overshootScale = direction * RadialEntryMotion.HORIZONTAL_OVERSHOOT_DP * visualMetrics.pixelsPerBaseDp
            val radialApps = catalog.radialApps

            for (index in 0 until itemCount) {
                val destination = radialLayout.itemCenters[index]
                val slot = (itemCount - index - 1).coerceAtLeast(0)
                val itemEntry = RadialEntryMotion.sampleItem(entryProgress, slot, itemCount)
                val motion =
                    if (cancelSample == null) {
                        itemEntry
                    } else {
                        RadialEntryVisuals(
                            contentAlpha = itemEntry.contentAlpha * cancelSample.contentAlpha,
                            radialProgress =
                                cancelSample.radialProgress +
                                    (itemEntry.radialProgress - 1f) * (1f - dismissalBlend),
                            horizontalOvershoot =
                                cancelSample.horizontalOvershoot +
                                    itemEntry.horizontalOvershoot * (1f - dismissalBlend),
                            rotationDegrees =
                                cancelSample.rotationDegrees +
                                    itemEntry.rotationDegrees * (1f - dismissalBlend),
                            iconScale =
                                cancelSample.iconScale +
                                    (itemEntry.iconScale - 1f) * (1f - dismissalBlend),
                            angularOffsetDegrees = itemEntry.angularOffsetDegrees * (1f - dismissalBlend),
                        )
                    }
                val itemAlpha = (motion.contentAlpha * panelAlpha).coerceIn(0f, 1f)
                if (itemAlpha <= 0f) continue

                val rawDx = destination.x - radialLayout.origin.x
                val rawDy = destination.y - radialLayout.origin.y
                val angleOffsetRad = Math.toRadians((direction * motion.angularOffsetDegrees).toDouble())
                val cosA = cos(angleOffsetRad).toFloat()
                val sinA = sin(angleOffsetRad).toFloat()
                val rotatedDx = rawDx * cosA - rawDy * sinA
                val rotatedDy = rawDx * sinA + rawDy * cosA
                val overshoot = overshootScale * motion.horizontalOvershoot
                val centerX = radialLayout.origin.x + rotatedDx * motion.radialProgress + overshoot
                val centerY = radialLayout.origin.y + rotatedDy * motion.radialProgress
                val scale = motion.iconScale * contentScale
                val diameter = visualMetrics.iconDiameter * scale
                if (diameter <= 0f) continue

                val ringProgress = itemRingValues.getOrNull(index) ?: 0f
                canvas.save()
                canvas.rotate(-direction * motion.rotationDegrees, centerX, centerY)

                if (index < radialApps.size) {
                    val entry = radialApps[index]
                    drawCircularIcon(canvas, entry.icon, centerX, centerY, diameter, itemAlpha)
                    drawIconFinish(canvas, centerX, centerY, diameter, itemAlpha)
                    drawSelectionRing(canvas, centerX, centerY, diameter, scale, visualMetrics.itemPadding, ringProgress, itemAlpha)
                    entry.badge?.let { badge ->
                        val offsetFraction =
                            if (radialLayout.side == CornerSide.Left) entry.badgeLeftOffsetFraction else 0f
                        drawBadge(canvas, badge, centerX, centerY, diameter, itemAlpha, offsetFraction)
                    }
                } else {
                    drawMoreItem(canvas, centerX, centerY, visualMetrics.iconDiameter, scale, itemAlpha)
                    drawSelectionRing(canvas, centerX, centerY, diameter, scale, visualMetrics.itemPadding, ringProgress, itemAlpha)
                }

                canvas.restore()
            }
        }

        private fun drawCircularIcon(
            canvas: Canvas,
            bitmap: android.graphics.Bitmap,
            centerX: Float,
            centerY: Float,
            diameter: Float,
            alpha: Float,
        ) {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
            val aspectRatio = bitmap.width.toFloat() / bitmap.height
            val drawWidth = if (aspectRatio >= 1f) diameter else diameter * aspectRatio
            val drawHeight = if (aspectRatio >= 1f) diameter / aspectRatio else diameter
            val halfW = drawWidth / 2f
            val halfH = drawHeight / 2f
            val radius = diameter / 2f

            circlePath.rewind()
            circlePath.addCircle(centerX, centerY, radius, Path.Direction.CW)
            dstRect.set(centerX - halfW, centerY - halfH, centerX + halfW, centerY + halfH)
            bitmapPaint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)

            canvas.save()
            canvas.clipPath(circlePath)
            canvas.drawBitmap(bitmap, null, dstRect, bitmapPaint)
            canvas.restore()
        }

        private fun drawIconFinish(
            canvas: Canvas,
            centerX: Float,
            centerY: Float,
            diameter: Float,
            alpha: Float,
        ) {
            if (diameter <= ICON_EDGE_WIDTH_PX * 2f) return
            val radius = diameter / 2f
            if (colors.iconShadeAlpha > 0f) {
                shadePaint.alpha = (colors.iconShadeAlpha * alpha * 255f).roundToInt().coerceIn(0, 255)
                if (shadePaint.alpha > 0) canvas.drawCircle(centerX, centerY, radius, shadePaint)
            }
            edgeStrokePaint.alpha = (ICON_EDGE_ALPHA * alpha * 255f).roundToInt().coerceIn(0, 255)
            if (edgeStrokePaint.alpha > 0) {
                canvas.drawCircle(centerX, centerY, radius - ICON_EDGE_WIDTH_PX / 2f, edgeStrokePaint)
            }
        }

        private fun drawSelectionRing(
            canvas: Canvas,
            centerX: Float,
            centerY: Float,
            diameter: Float,
            scale: Float,
            itemPadding: Float,
            ringProgress: Float,
            alpha: Float,
        ) {
            val strokeWidth = itemPadding * scale * ringProgress
            if (strokeWidth <= 0f) return
            ringStrokePaint.strokeWidth = strokeWidth
            ringStrokePaint.alpha = (RadialEntryMotion.SELECTION_RING_ALPHA * alpha * 255f).roundToInt().coerceIn(0, 255)
            if (ringStrokePaint.alpha > 0) {
                canvas.drawCircle(centerX, centerY, diameter / 2f + strokeWidth / 2f, ringStrokePaint)
            }
        }

        private fun drawBadge(
            canvas: Canvas,
            badge: android.graphics.Bitmap,
            centerX: Float,
            centerY: Float,
            size: Float,
            alpha: Float,
            horizontalOffsetFraction: Float,
        ) {
            if (badge.isRecycled || size <= 0f) return
            val half = size / 2f
            val dx = size * horizontalOffsetFraction
            dstRect.set(centerX - half + dx, centerY - half, centerX + half + dx, centerY + half)
            bitmapPaint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawBitmap(badge, null, dstRect, bitmapPaint)
        }

        private fun ensureMoreShaders(baseDiameter: Float) {
            if (cachedMoreDiameter == baseDiameter && cachedMoreDark == colors.isDark) return
            cachedMoreDiameter = baseDiameter
            cachedMoreDark = colors.isDark
            val radius = baseDiameter / 2f
            if (radius <= 0f) return

            val shadowCenterY = baseDiameter * colors.moreShadowOffsetFraction
            val shadowRadius = radius + baseDiameter * colors.moreShadowSpreadFraction
            val transparentShadow = colors.moreShadow and 0x00FFFFFF
            moreShadowPaint.shader = RadialGradient(
                0f,
                shadowCenterY,
                shadowRadius,
                intArrayOf(colors.moreShadow, colors.moreShadow, transparentShadow),
                floatArrayOf(0f, (radius / shadowRadius).coerceIn(0f, 1f), 1f),
                Shader.TileMode.CLAMP,
            )
            morePlatePaint.shader = LinearGradient(
                0f,
                -radius,
                0f,
                radius,
                colors.morePlateTop,
                colors.morePlateBottom,
                Shader.TileMode.CLAMP,
            )
            val rimWidth = baseDiameter * MORE_RIM_WIDTH_FRACTION
            val transparentRim = colors.moreRim and 0x00FFFFFF
            moreRimPaint.strokeWidth = rimWidth
            moreRimPaint.shader = LinearGradient(
                0f,
                -radius,
                0f,
                radius,
                intArrayOf(colors.moreRim, transparentRim, colors.moreRim),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            moreDotPaint.color = colors.moreDot
        }

        private fun drawMoreItem(
            canvas: Canvas,
            centerX: Float,
            centerY: Float,
            baseDiameter: Float,
            scale: Float,
            alpha: Float,
        ) {
            val radius = baseDiameter / 2f
            if (radius <= 0f || scale <= 0f) return
            ensureMoreShaders(baseDiameter)
            val alphaInt = (alpha * 255f).roundToInt().coerceIn(0, 255)
            if (alphaInt <= 0) return

            canvas.save()
            canvas.translate(centerX, centerY)
            canvas.scale(scale, scale)

            val shadowCenterY = baseDiameter * colors.moreShadowOffsetFraction
            val shadowRadius = radius + baseDiameter * colors.moreShadowSpreadFraction
            moreShadowPaint.alpha = alphaInt
            canvas.drawCircle(0f, shadowCenterY, shadowRadius, moreShadowPaint)

            morePlatePaint.alpha = alphaInt
            canvas.drawCircle(0f, 0f, radius, morePlatePaint)

            val rimWidth = baseDiameter * MORE_RIM_WIDTH_FRACTION
            moreRimPaint.alpha = alphaInt
            canvas.drawCircle(0f, 0f, radius - rimWidth / 2f, moreRimPaint)

            moreDotPaint.alpha = alphaInt
            val dotRadius = baseDiameter * MORE_DOT_RADIUS_FRACTION
            val dotSpacing = baseDiameter * MORE_DOT_SPACING_FRACTION
            for (offset in -1..1) {
                canvas.drawCircle(offset * dotSpacing, 0f, dotRadius, moreDotPaint)
            }

            canvas.restore()
        }
    }

    /** 仅在原生智能侧边栏不可用时懒创建的轻量原生回退面板。 */
    private class MoreAppsPanelView(
        context: Context,
        private val metrics: PanelVisualMetrics,
        private var colors: RadialOverlayColors,
        private val anchorOnLeft: Boolean,
        private val onEntryClick: (RadialEntry) -> Unit,
        private val onTouchActivity: () -> Unit,
    ) : FrameLayout(context) {
        private val cardDrawable = GradientDrawable().apply {
            cornerRadius = metrics.cornerRadius
            setColor(this@MoreAppsPanelView.colors.panelSurface)
        }
        private val clipPath = Path()
        private val clipRect = RectF()
        private var revealProgress = 0f
        private var items: List<RadialEntry> = emptyList()
        private val gridView: GridView
        private val adapter: PanelGridAdapter

        init {
            val bounds = metrics.bounds
            val lp = LayoutParams(bounds.width.roundToInt().coerceAtLeast(1), bounds.height.roundToInt().coerceAtLeast(1))
            lp.leftMargin = bounds.left.roundToInt()
            lp.topMargin = bounds.top.roundToInt()
            layoutParams = lp
            background = cardDrawable
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, metrics.cornerRadius)
                }
            }
            clipToOutline = true

            adapter = PanelGridAdapter()
            gridView = GridView(context).apply {
                numColumns = metrics.columns
                stretchMode = GridView.STRETCH_COLUMN_WIDTH
                isVerticalScrollBarEnabled = false
                setPadding(
                    metrics.contentHorizontalPadding.roundToInt(),
                    metrics.topPadding.roundToInt(),
                    metrics.contentHorizontalPadding.roundToInt(),
                    metrics.topPadding.roundToInt(),
                )
                clipToPadding = false
                adapter = this@MoreAppsPanelView.adapter
                setOnItemClickListener { _, _, position, _ ->
                    items.getOrNull(position)?.let(onEntryClick)
                }
                setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) onTouchActivity()
                    false
                }
            }
            addView(gridView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        fun setItems(next: List<RadialEntry>) {
            items = next
            adapter.notifyDataSetChanged()
        }

        fun updateColors(next: RadialOverlayColors) {
            colors = next
            cardDrawable.setColor(next.panelSurface)
            adapter.notifyDataSetChanged()
        }

        fun updateAnimation(reveal: Float, content: Float) {
            revealProgress = reveal
            gridView.alpha = content.coerceIn(0f, 1f)
            gridView.translationY =
                (1f - content.coerceIn(0f, 1f)) * metrics.iconDiameter * PANEL_CONTENT_TRANSLATION_FRACTION
            invalidate()
        }

        override fun dispatchDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val revealWidth = PanelRevealMotion.extent(w, metrics.iconDiameter, revealProgress)
            val revealHeight = PanelRevealMotion.extent(h, metrics.iconDiameter, revealProgress)
            val left = PanelRevealMotion.horizontalOffset(w, revealWidth, anchorOnLeft)
            val top = PanelRevealMotion.verticalOffset(h, revealHeight)
            clipRect.set(left, top, left + revealWidth, top + revealHeight)
            clipPath.rewind()
            clipPath.addRoundRect(clipRect, metrics.cornerRadius, metrics.cornerRadius, Path.Direction.CW)
            val save = canvas.save()
            canvas.clipPath(clipPath)
            super.dispatchDraw(canvas)
            canvas.restoreToCount(save)
        }

        private inner class PanelGridAdapter : BaseAdapter() {
            override fun getCount(): Int = items.size
            override fun getItem(position: Int): RadialEntry = items[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val container: LinearLayout
                val iconView: ImageView
                val labelView: TextView
                if (convertView is LinearLayout) {
                    container = convertView
                    iconView = container.getChildAt(0) as ImageView
                    labelView = container.getChildAt(1) as TextView
                } else {
                    val iconDiameter = metrics.iconDiameter.roundToInt().coerceAtLeast(1)
                    val labelGap = (metrics.labelTopOffset - metrics.iconDiameter / 2f).roundToInt().coerceAtLeast(0)
                    container = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            metrics.cellHeight.roundToInt().coerceAtLeast(1),
                        )
                    }
                    iconView = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        layoutParams = LinearLayout.LayoutParams(iconDiameter, iconDiameter)
                    }
                    labelView = TextView(context).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, metrics.labelTextSize)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = labelGap }
                    }
                    container.addView(iconView)
                    container.addView(labelView)
                }
                val entry = items[position]
                iconView.setImageBitmap(entry.icon)
                labelView.text = entry.label
                labelView.setTextColor(colors.panelLabel)
                return container
            }
        }
    }

    private companion object {
        val EMPTY_LAYOUT =
            RadialLayout(
                side = CornerSide.Right,
                origin = io.github.mangi.flyna.gesture.GesturePoint(0f, 0f),
                radius = 0f,
                itemCenters = emptyList(),
            )
        const val ICON_EDGE_ALPHA = 0x24 / 255f
        // 描边固定为物理 1px 发丝线，不随密度和扇形缩放加粗。
        const val ICON_EDGE_WIDTH_PX = 1f
        // 24dp 图标在 40dp 圆盘内：点径 3.5、点距 7.125（图标视口单位）。
        const val MORE_DOT_RADIUS_FRACTION = 1.75f / 24f * 0.6f
        const val MORE_DOT_SPACING_FRACTION = 7.125f / 24f * 0.6f
        const val MORE_RIM_WIDTH_FRACTION = 0.02f
        const val COMMIT_FADE_MILLIS = 90L
        const val PANEL_REVEAL_MILLIS = 260L
        const val PANEL_CONTENT_DELAY_MILLIS = 45L
        const val PANEL_CONTENT_FADE_MILLIS = 180L
        const val PANEL_CONTENT_TRANSLATION_FRACTION = 0.12f
        val PANEL_DECELERATE = DecelerateInterpolator(2.0f)
        const val TICK_INTERVAL_MS = 80L
        const val GESTURE_TIMEOUT_MS = 5_000L
        const val PANEL_TIMEOUT_MS = 15_000L
        const val DISMISS_FALLBACK_GRACE_MS = 260L
    }
}

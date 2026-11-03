package io.github.mangi.flyna.platform.coloros

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import io.github.mangi.flyna.BuildConfig
import io.github.mangi.flyna.apps.AppSelectionPolicy
import io.github.mangi.flyna.apps.AppShortcutSource
import io.github.mangi.flyna.apps.SelectableEntry
import io.github.mangi.flyna.config.ModuleSettingsSnapshot
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.config.screenShortEdgeDp
import io.github.mangi.flyna.gesture.RadialMenuGeometry
import java.text.Collator
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

internal data class RadialEntry(
    val target: PinnedTarget,
    val label: String,
    val icon: Bitmap,
    val badge: Bitmap? = null,
    val badgeLeftOffsetFraction: Float = 0f,
    val shortcutSource: AppShortcutSource? = null,
)

internal data class AppCatalogSnapshot(
    val radialApps: List<RadialEntry> = emptyList(),
    val panelApps: List<RadialEntry> = emptyList(),
    val settings: ModuleSettingsSnapshot = ModuleSettingsSnapshot(),
    val panelAppCount: Int = panelApps.size,
    val shortEdgeDp: Int = 400,
) {
    fun matches(settings: ModuleSettingsSnapshot, shortEdgeDp: Int): Boolean =
        this.shortEdgeDp == shortEdgeDp && this.settings.radialMenu == settings.radialMenu &&
        this.settings.pinsSaved == settings.pinsSaved &&
            this.settings.pinnedTargets == settings.pinnedTargets
}

/** 目录查询只在后台执行；发布后的 Bitmap 与列表供手势热路径只读。 */
internal class ColorOsAppCatalog(
    private val context: Context,
    private val executor: Executor,
    logger: (Int, String, Throwable?) -> Unit,
    private val publish: (AppCatalogSnapshot) -> Unit,
) {
    private val iconRenderer = ColorOsRadialIconRenderer(context.resources, logger)

    private val contentRevision = AtomicLong()
    private var cachedContent: CatalogContent? = null // 仅目录工作线程访问。
    private var cachedPanelEntries: List<RadialEntry> = emptyList() // 仅目录工作线程访问。

    @Volatile private var sidebarEntries: List<SelectableEntry> = emptyList()

    fun updateSidebarEntries(entries: List<SelectableEntry>, settings: ModuleSettingsSnapshot) {
        sidebarEntries = entries.toList()
        refresh(settings)
    }

    fun refresh(settings: ModuleSettingsSnapshot, reloadApps: Boolean = true) {
        if (reloadApps) contentRevision.incrementAndGet()
        executor.execute {
            val revision = contentRevision.get()
            val shortEdgeDp = screenShortEdgeDp(context)
            val cached = cachedContent
            val content =
                if (cached != null && cached.revision == revision &&
                    cached.settings.pinsSaved == settings.pinsSaved &&
                    cached.settings.pinnedTargets == settings.pinnedTargets &&
                    cached.settings.radialMenu == settings.radialMenu && cached.shortEdgeDp == shortEdgeDp
                ) {
                    cached
                } else {
                    loadContent(settings, revision) ?: return@execute
                }
            cachedContent = content
            val shapedRadial = content.radialCandidates.mapNotNull { candidate ->
                buildRadialEntry(candidate)
            }
            shapedRadial.forEach { entry ->
                entry.icon.prepareToDraw()
                entry.badge?.prepareToDraw()
            }
            val panelTargets = content.panelCandidates.map { it.target }
            val panelCached = cachedPanelEntries.map { it.target } == panelTargets
            val initialPanel = if (panelCached) cachedPanelEntries else emptyList()
            if (revision != contentRevision.get()) return@execute
            publish(
                AppCatalogSnapshot(
                    radialApps = shapedRadial,
                    panelApps = initialPanel,
                    settings = settings,
                    panelAppCount = panelTargets.size,
                    shortEdgeDp = content.shortEdgeDp,
                ),
            )
        }
    }

    /** 仅在原生智能侧边栏不可用且降级到内置全部面板时按需渲染其余应用图标。 */
    fun ensurePanelApps(settings: ModuleSettingsSnapshot, onReady: (AppCatalogSnapshot) -> Unit) {
        executor.execute {
            val revision = contentRevision.get()
            val content = cachedContent?.takeIf {
                it.revision == revision && it.settings.pinsSaved == settings.pinsSaved &&
                    it.settings.pinnedTargets == settings.pinnedTargets &&
                    it.settings.radialMenu == settings.radialMenu && it.shortEdgeDp == screenShortEdgeDp(context)
            } ?: loadContent(settings, revision) ?: return@execute
            cachedContent = content
            val panelTargets = content.panelCandidates.map { it.target }
            val panelEntries =
                if (cachedPanelEntries.map { it.target } == panelTargets) {
                    cachedPanelEntries
                } else {
                    content.panelCandidates.mapNotNull { candidate ->
                        if (revision != contentRevision.get()) return@execute
                        buildPanelEntry(candidate)
                    }.also { loaded ->
                        if (revision != contentRevision.get()) return@execute
                        loaded.forEach { it.icon.prepareToDraw() }
                        cachedPanelEntries = loaded
                    }
                }
            val shapedRadial = content.radialCandidates.mapNotNull { buildRadialEntry(it) }
            if (revision == contentRevision.get()) {
                onReady(
                    AppCatalogSnapshot(
                        radialApps = shapedRadial,
                        panelApps = panelEntries,
                        settings = settings,
                        panelAppCount = panelEntries.size,
                        shortEdgeDp = content.shortEdgeDp,
                    ),
                )
            }
        }
    }

    private fun loadContent(settings: ModuleSettingsSnapshot, revision: Long): CatalogContent? {
        val shortEdgeDp = screenShortEdgeDp(context)
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return null
        val user = Process.myUserHandle()
        val activities = launcherApps.getActivityList(null, user)
        // 启动和目录筛选阶段只读取轻量元数据，避免一次性光栅化全机上百个应用图标。
        val appCandidates =
            activities
                .asSequence()
                .filterNot { info -> info.componentName.packageName == MODULE_PACKAGE }
                .mapNotNull(::toAppCandidate)
                .distinctBy(CandidateItem::target)
                .toList()
        val sidebar = sidebarEntries
        val sidebarCandidates = sidebar.map { entry ->
            CandidateItem(
                target = entry.target,
                label = entry.label,
                activityInfo = null,
                sidebarEntry = entry,
            )
        }
        val byTarget = (appCandidates + sidebarCandidates).associateBy(CandidateItem::target)
        val collator = Collator.getInstance(Locale.getDefault())
        val alphabetical =
            appCandidates.sortedWith { first, second ->
                collator.compare(first.label, second.label)
            }
        val radialCandidates =
            AppSelectionPolicy.radialItems(
                availablePins = settings.pinnedTargets.mapNotNull(byTarget::get),
                identity = CandidateItem::target,
                limit = RadialMenuGeometry.calculate(settings.radialMenu, shortEdgeDp).pinnedCapacity,
            )
        val excluded = radialCandidates.mapTo(HashSet(), CandidateItem::target)
        val panelCandidates =
            AppSelectionPolicy.panelItems(
                all = alphabetical,
                excluded = excluded,
                identity = CandidateItem::target,
            )
        val activityByComponent: Map<PinnedTarget, LauncherActivityInfo> =
            activities.associateBy { it.componentName.toTarget() }
        // 分身与主应用共用图标资源；包内只有一个入口时复用主用户的自适应图标，与普通应用同样原生塑形。
        val cloneActivities = sidebar
            .filter { (it.target as? PinnedTarget.Sidebar)?.kind == PinnedTarget.Kind.CloneApp }
            .mapNotNull { entry ->
                activities.filter { it.componentName.packageName == entry.packageName }
                    .singleOrNull()?.let { entry.target to it }
            }.toMap()
        return CatalogContent(
            revision = revision,
            settings = settings,
            shortEdgeDp = shortEdgeDp,
            radialCandidates = radialCandidates,
            panelCandidates = panelCandidates,
            activityByComponent = activityByComponent,
            cloneActivities = cloneActivities,
        )
    }

    private fun buildRadialEntry(candidate: CandidateItem): RadialEntry? {
        val sidebar = candidate.sidebarEntry
        val cloneActivity = cachedContent?.cloneActivities?.get(candidate.target)
        val activity = candidate.activityInfo ?: cachedContent?.activityByComponent?.get(candidate.target) ?: cloneActivity
        val sourceDrawable = if (activity != null) {
            try {
                activity.getIcon(context.resources.displayMetrics.densityDpi)
            } catch (_: RuntimeException) {
                sidebar?.icon?.toDrawable(context.resources)
            }
        } else {
            sidebar?.icon?.toDrawable(context.resources)
        } ?: return null
        val iconBitmap = try {
            iconRenderer.shapedIcon(sourceDrawable).toBitmap()
        } catch (_: RuntimeException) {
            sidebar?.icon ?: sourceDrawable.toBitmap()
        }
        return RadialEntry(
            target = candidate.target,
            label = candidate.label,
            icon = iconBitmap,
            badge = sidebar?.badge,
            shortcutSource = sidebar?.shortcutSource ?: candidate.activityInfo?.let { info ->
                AppShortcutSource(info.componentName.packageName, info.componentName.className, info.applicationInfo.uid / 100_000)
            },
            badgeLeftOffsetFraction = sidebar?.badge?.leftOffsetFraction() ?: 0f,
        )
    }

    private fun buildPanelEntry(candidate: CandidateItem): RadialEntry? {
        val sidebar = candidate.sidebarEntry
        if (sidebar != null) {
            return RadialEntry(
                target = candidate.target,
                label = candidate.label,
                icon = sidebar.icon,
                badge = sidebar.badge,
                shortcutSource = sidebar.shortcutSource,
                badgeLeftOffsetFraction = sidebar.badge?.leftOffsetFraction() ?: 0f,
            )
        }
        val info = candidate.activityInfo ?: return null
        return try {
            RadialEntry(
                target = candidate.target,
                label = candidate.label,
                icon = info.getIcon(context.resources.displayMetrics.densityDpi).toBitmap(),
            )
        } catch (_: RuntimeException) {
            null
        }
    }

    private data class CandidateItem(
        val target: PinnedTarget,
        val label: String,
        val activityInfo: LauncherActivityInfo?,
        val sidebarEntry: SelectableEntry?,
    )

    private data class CatalogContent(
        val revision: Long,
        val settings: ModuleSettingsSnapshot,
        val shortEdgeDp: Int,
        val radialCandidates: List<CandidateItem>,
        val panelCandidates: List<CandidateItem>,
        val activityByComponent: Map<PinnedTarget, LauncherActivityInfo>,
        val cloneActivities: Map<PinnedTarget, LauncherActivityInfo>,
    )

    /** 在目录工作线程测量可见范围；左侧只平移角标，避免翻转其中的数字。 */
    private fun Bitmap.leftOffsetFraction(): Float {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        var left = width
        var right = 0
        pixels.forEachIndexed { index, pixel ->
            if (pixel ushr 24 != 0) {
                val x = index % width
                left = minOf(left, x)
                right = maxOf(right, x + 1)
            }
        }
        return if (left < right) (width - left - right).toFloat() / width else 0f
    }

    private fun ComponentName.toTarget() = PinnedTarget.App(packageName, className)

    private fun toAppCandidate(info: LauncherActivityInfo): CandidateItem? =
        try {
            val target = info.componentName.toTarget()
            CandidateItem(
                target = target,
                label = info.label?.toString()?.trim().orEmpty().ifEmpty { info.componentName.packageName },
                activityInfo = info,
                sidebarEntry = null,
            )
        } catch (_: RuntimeException) {
            null
        }

    private fun Drawable.toBitmap(): Bitmap {
        val systemIconSize =
            context.getSystemService(ActivityManager::class.java)?.launcherLargeIconSize ?: 0
        val targetSize =
            (systemIconSize.takeIf { it > 0 }
                ?: maxOf(intrinsicWidth, intrinsicHeight, 1)).coerceAtLeast(1)
        if (this is BitmapDrawable && bitmap != null) {
            if (bitmap.width == targetSize && bitmap.height == targetSize) return bitmap
            return Bitmap.createScaledBitmap(bitmap, targetSize, targetSize, true)
        }
        return createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            setBounds(0, 0, canvas.width, canvas.height)
            draw(canvas)
        }
    }

    private companion object {
        const val MODULE_PACKAGE = BuildConfig.APPLICATION_ID
    }
}

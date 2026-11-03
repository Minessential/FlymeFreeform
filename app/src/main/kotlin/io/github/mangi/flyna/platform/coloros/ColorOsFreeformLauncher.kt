package io.github.mangi.flyna.platform.coloros

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Bundle
import android.view.Display
import io.github.mangi.flyna.gesture.CornerSide
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/** 每次提交都重新校验组件，并按 ColorOS 侧边栏自由窗协议启动，不退化为普通全屏启动。 */
@SuppressLint("BlockedPrivateApi", "PrivateApi")
internal class ColorOsFreeformLauncher(
    private val context: Context,
) {
    private val zoomAccess: ZoomWindowAccess? by lazy { resolveZoomWindowAccess() }
    private val setOplusFlagsMethod: Method? by lazy {
        try {
            Intent::class.java.getMethod("setOplusFlags", Int::class.javaPrimitiveType)
        } catch (_: NoSuchMethodException) {
            null
        }
    }
    private val getCurrentUserMethod: Method? by lazy {
        try {
            ActivityManager::class.java.getMethod("getCurrentUser")
        } catch (_: NoSuchMethodException) {
            null
        }
    }

    fun launch(component: ComponentName, side: CornerSide): FreeformLaunchResult {
        if (!isLaunchable(component)) return FreeformLaunchResult.TargetUnavailable

        val intent =
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            setOplusFlagsMethod?.invoke(intent, OPLUS_FLAG_MULTI_APP_SKIP_CHOOSER)
        } catch (_: ReflectiveOperationException) {
        } catch (_: RuntimeException) {
        }

        val zoomSide = if (side == CornerSide.Left) ZOOM_AT_LEFT_SIDE else ZOOM_AT_RIGHT_SIDE
        val options = createSidebarZoomOptions(zoomSide)
        val userId = currentUserId()

        val access = zoomAccess
        if (access != null) {
            return try {
                val manager = access.getInstance.invoke(null)
                    ?: return FreeformLaunchResult.Failed("FREEFORM_ZOOM_MANAGER_UNAVAILABLE", null)
                val result = access.startZoomWindow.invoke(
                    manager,
                    intent,
                    options,
                    userId,
                    context.packageName,
                ) as? Int ?: -1
                if (result >= 0) {
                    FreeformLaunchResult.Started
                } else {
                    FreeformLaunchResult.Failed("FREEFORM_ZOOM_START_REJECTED_$result", null)
                }
            } catch (exception: InvocationTargetException) {
                val cause = exception.cause
                if (cause is Error) throw cause
                if (cause is SecurityException) {
                    FreeformLaunchResult.Failed("FREEFORM_LAUNCH_SECURITY_REJECTED", cause)
                } else {
                    FreeformLaunchResult.Failed("FREEFORM_LAUNCH_START_FAILED", cause)
                }
            } catch (exception: ReflectiveOperationException) {
                FreeformLaunchResult.Failed("FREEFORM_ZOOM_INVOKE_FAILED", exception)
            } catch (exception: RuntimeException) {
                FreeformLaunchResult.Failed("FREEFORM_LAUNCH_START_FAILED", exception)
            }
        }

        val fallbackOptions = createPlatformFallbackOptions(zoomSide)
        return try {
            context.startActivity(intent, fallbackOptions)
            FreeformLaunchResult.Started
        } catch (exception: SecurityException) {
            FreeformLaunchResult.Failed("FREEFORM_LAUNCH_SECURITY_REJECTED", exception)
        } catch (exception: RuntimeException) {
            FreeformLaunchResult.Failed("FREEFORM_LAUNCH_START_FAILED", exception)
        }
    }

    fun launch(shortcut: AppShortcut): FreeformLaunchResult {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
            ?: return FreeformLaunchResult.TargetUnavailable
        return try {
            launcherApps.startShortcut(shortcut.packageName, shortcut.id, null, createShortcutLaunchOptions(), shortcut.user)
            FreeformLaunchResult.Started
        } catch (exception: SecurityException) {
            FreeformLaunchResult.Failed("FREEFORM_SHORTCUT_SECURITY_REJECTED", exception)
        } catch (exception: RuntimeException) {
            FreeformLaunchResult.Failed("FREEFORM_SHORTCUT_START_FAILED", exception)
        }
    }

    private fun createLaunchOptions(options: ActivityOptions = ActivityOptions.makeBasic()): Bundle {
        applyWindowingMode(options)
        // 厂商字段最后写入，避免 ActivityOptions 的默认值覆盖小窗参数。
        return options.toBundle().apply {
            putInt(ZOOM_FLAGS_KEY, ZOOM_LAUNCH_FLAG)
            putInt(WINDOWING_MODE_KEY, FLEXIBLE_WINDOWING_MODE)
        }
    }

    /** 仅用于已通过环境检查的用户手势提交，不为普通后台调用授予启动能力。 */
    @Suppress("DEPRECATION")
    private fun createShortcutLaunchOptions(): Bundle {
        // startShortcut 以发布者身份启动，system_server 是 realCaller。
        // Android 16 的旧 ALLOWED 模式不包含 realCaller 的系统 UID/BAL 权限豁免；
        // 目标进程不存在时必须显式 ALLOW_ALWAYS，否则会返回 BAL_BLOCK。
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
        } else {
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        }
        return createLaunchOptions(
            ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode),
        )
    }

    /** 隐藏 setter 只是补强；ColorOS 的两个 Bundle 参数才是不可缺少的启动协议。 */
    @SuppressLint("BlockedPrivateApi")
    private fun applyWindowingMode(options: ActivityOptions) {
        try {
            ActivityOptions::class.java
                .getDeclaredMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .also { it.isAccessible = true }
                .invoke(options, FLEXIBLE_WINDOWING_MODE)
        } catch (_: ReflectiveOperationException) {
            // 保留同一个 options 上的公开 BAL 设置，继续使用 ColorOS Bundle 协议。
        } catch (_: RuntimeException) {
            // 隐藏 API 不可用时不丢弃公开参数。
        }
    }

    private fun isLaunchable(component: ComponentName): Boolean =
        try {
            context.packageManager
                .getActivityInfo(component, PackageManager.ComponentInfoFlags.of(0))
                .let { info -> info.enabled && info.applicationInfo.enabled && info.exported }
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }

    private fun currentUserId(): Int =
        try {
            (getCurrentUserMethod?.invoke(null) as? Int) ?: 0
        } catch (_: ReflectiveOperationException) {
            0
        } catch (_: RuntimeException) {
            0
        }

    private fun createSidebarZoomOptions(zoomSide: Int): Bundle =
        ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle().apply {
            putInt(EXTRA_WINDOW_MODE, FLEXIBLE_WINDOWING_MODE)
            putInt(KEY_SPLASH_SCREEN_STYLE, SPLASH_SCREEN_STYLE_SOLID_COLOR)
            putInt(KEY_START_ZOOM_AT_OTHER_SIDE, zoomSide)
        }

    private fun createPlatformFallbackOptions(zoomSide: Int): Bundle =
        createLaunchOptions(ActivityOptions.makeBasic()).apply {
            // 普通入口保留上游的左右侧启动标记，不改为快捷操作的通用标记。
            putInt(ZOOM_FLAGS_KEY, zoomSide)
            putInt(KEY_SPLASH_SCREEN_STYLE, SPLASH_SCREEN_STYLE_SOLID_COLOR)
        }

    private fun resolveZoomWindowAccess(): ZoomWindowAccess? =
        try {
            val managerClass = Class.forName(ZOOM_MANAGER_CLASS)
            val getInstance = managerClass.getMethod("getInstance")
            val startZoomWindow = managerClass.getMethod(
                "startZoomWindow",
                Intent::class.java,
                Bundle::class.java,
                Int::class.javaPrimitiveType,
                String::class.java,
            )
            ZoomWindowAccess(getInstance, startZoomWindow)
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: LinkageError) {
            null
        }

    private class ZoomWindowAccess(
        val getInstance: Method,
        val startZoomWindow: Method,
    )

    private companion object {
        const val ZOOM_MANAGER_CLASS = "com.oplus.zoomwindow.OplusZoomWindowManager"
        const val FLEXIBLE_WINDOWING_MODE = 100
        const val ZOOM_LAUNCH_FLAG = 4
        const val ZOOM_AT_LEFT_SIDE = 13
        const val ZOOM_AT_RIGHT_SIDE = 14
        const val SPLASH_SCREEN_STYLE_SOLID_COLOR = 1
        const val OPLUS_FLAG_MULTI_APP_SKIP_CHOOSER = 2048
        const val EXTRA_WINDOW_MODE = "extra_window_mode"
        const val KEY_SPLASH_SCREEN_STYLE = "android.activity.splashScreenStyle"
        const val KEY_START_ZOOM_AT_OTHER_SIDE = "start_zoom_at_other_side"
        const val WINDOWING_MODE_KEY = "android.activity.windowingMode"
        const val ZOOM_FLAGS_KEY = "android:activity.mZoomLaunchFlags"
    }
}

internal sealed interface FreeformLaunchResult {
    data object Started : FreeformLaunchResult

    data object TargetUnavailable : FreeformLaunchResult

    data class Failed(
        val diagnosticCode: String,
        val cause: Throwable?,
    ) : FreeformLaunchResult
}
